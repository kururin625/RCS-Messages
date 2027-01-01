// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.SmsManager;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.LinkedHashSet;
import java.util.Set;

/** Carrier MMS request builder and SmsManager dispatcher. */
final class MmsOut {
    private static final SecureRandom RNG = new SecureRandom();

    /**
     * Not instantiable.
     */
    private MmsOut() {}

    /**
     * Builds and queues one carrier MMS for the supplied recipients.
     * @param cx         app context used for files, provider access and telephony services
     * @param db         store used to map the service thread to a Telephony thread
     * @param th         service thread id, or an existing Telephony thread id
     * @param line       selected subscription identity
     * @param recipients every recipient address
     * @param text       message text, or empty when just a file goes out
     * @param attachment readable content URI, or null
     * @return an MMS queued receipt after SmsManager accepts the request, or a raw error
     */
    static String send(Context cx, Db db, long th, Tel line, String[] recipients,
            String text, String attachment) {
        String tk = token();
        File pf = MmsPduProvider.file(cx, tk);
        Uri pu = MmsPduProvider.uri(tk);
        long mid = 0L;
        boolean gr = false;
        try {
            Set<String> pe = peers(recipients);
            long tid = db.proxy(th, recipients);
            if (tid <= 0L) throw new IOException("Telephony thread id is invalid: " + tid);
            if (line.sid < 0) throw new IOException("No MMS service for the chosen line.");
            SmsManager sm = Tel.smgr(cx, line.sid);
            android.os.Bundle cfg = sm.getCarrierConfigValues();
            int lim = cfg == null ? 0 : cfg.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE,0);
            if (lim <= 0) throw new IOException("The carrier did not supply its MMS size limit.");
            Mms.Pdu pdu = pdu(recipients, text, cx, attachment, lim, cfg);
            // Messages (fork): the carrier gets clean numbers in the To header (see toAddresses). A group chat
            // stored under its RCS group id is texted to its members' numbers; the message still shows in this chat.
            pdu.to.clear();
            pdu.to.addAll(toAddresses(cx, line, GroupChat.withMemberNumbers(cx, db, th, recipients)));
            addSmil(pdu);
            String sj = db.gv("subj:" + th);
            if (!sj.isEmpty()) pdu.sub = sj;
            pdu.sbi = line.sid;
            byte[] raw = Mms.enc(pdu);
            if (raw.length > lim) throw new IOException("MMS exceeds the carrier limit of " + lim + " bytes.");
            File parent = pf.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("cannot create MMS cache directory: " + parent);
            }
            try (FileOutputStream os = new FileOutputStream(pf)) {
                os.write(raw);
                os.getFD().sync();
            }
            mid = Mms.wr(cx, pdu, Telephony.Mms.MESSAGE_BOX_OUTBOX, 1, pe);
            checkThread(cx.getContentResolver(), mid, tid);
            cx.grantUriPermission("com.android.phone", pu, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            gr = true;
            Intent ri = new Intent(cx, MmsPduProvider.Rx.class)
                    .setAction(MmsPduProvider.ACT)
                    .setData(MmsPduProvider.resultUri(tk))
                    .putExtra(MmsPduProvider.MID, mid)
                    .putExtra(MmsPduProvider.THR, th);
            PendingIntent pi = PendingIntent.getBroadcast(cx, tk.hashCode(), ri,
                    PendingIntent.FLAG_UPDATE_CURRENT
                    | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            sm.sendMultimediaMessage(cx, pu, null, null, pi);
            db.sv("subj:" + th, "");
            return "MMS queued: " + mid;
        } catch (IOException | RuntimeException ex) {
            if (gr) cx.revokeUriPermission(pu, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            MmsPduProvider.drop(pf);
            if (mid > 0L) {
                cx.getContentResolver().delete(Uri.withAppendedPath(Telephony.Mms.CONTENT_URI,
                        Long.toString(mid)), null, null);
            }
            String msg = ex.getMessage();
            RcsClient.p("mms: thread " + th + " not queued: " + ex); // Messages (fork): so bug reports show why
            return "MMS not queued: " + (msg == null ? ex.getClass().getName() : msg);
        }
    }

    /**
     * Builds a PDU from a readable attachment URI.
     * @param cx  app context used to open the attachment
     * @param ur  attachment URI
     * @param lim the largest allowed size in bytes
     * @param bud the image budget in bytes
     * @param cfg the carrier MMS config
     * @return a file part with the URI media type, name and bytes
     * @throws IOException when the resolver has no stream, a read fails, the file is too big / the image doesn't fit
     */
    private static Mms.Pt part(Context cx, Uri ur, int lim, int bud, android.os.Bundle cfg) throws IOException {
        ContentResolver rc = cx.getContentResolver();
        String mt = rc.getType(ur);
        if (mt == null || mt.isEmpty()) mt = "application/octet-stream";
        String nm = ur.getLastPathSegment();
        if (nm == null || nm.isEmpty()) nm = "attachment";
        if (mt.startsWith("image/") && !mt.equals("image/gif")) return imgp(cx, ur, mt, nm, bud, cfg);
        byte[] b4 = rdup(rc, ur, lim);
        if (b4 == null) throw new IOException("File exceeds the carrier limit of " + lim + " bytes.");
        return Mms.fil(mt, nm, LocationData.forSending(cx, b4), 1); // Messages (fork): w/o the place it was taken
    }

    /**
     * Reads a URI into memory up to a cap.
     * @param rc  content resolver
     * @param ur  the URI
     * @param cap the largest size in bytes
     * @return the bytes, or null when the stream runs past {@code cap}
     * @throws IOException when the resolver has no stream or a read fails
     */
    private static byte[] rdup(ContentResolver rc, Uri ur, int cap) throws IOException {
        try (InputStream is = rc.openInputStream(ur);
                ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            if (is == null) throw new IOException("no input stream for " + ur);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                if (n > cap - os.size()) return null;
                os.write(buf, 0, n);
            }
            return os.toByteArray();
        }
    }

    /**
     * Re-encodes an image so it fits the MMS budget.
     * @param cx  app context
     * @param ur  the image URI
     * @param mt  the image media type
     * @param nm  the file name
     * @param bud the image budget in bytes
     * @param cfg the carrier MMS config
     * @return a file part w/ the image bytes
     * @throws IOException when the image doesn't decode / encode, or no size fits the budget
     */
    private static Mms.Pt imgp(Context cx, Uri ur, String mt, String nm, int bud, android.os.Bundle cfg)
            throws IOException {
        boolean png = mt.equals("image/png");
        byte[] raw = rdup(cx.getContentResolver(), ur, bud);
        int ib = raw == null ? bud : Math.min(bud, Math.max(4096, raw.length));
        if (png && raw != null) {
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, op);
            int wl = cfg.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH, 640);
            int hl = cfg.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT, 480);
            boolean sw = (op.outHeight > op.outWidth) != (hl > wl);
            if (op.outWidth > 0 && op.outWidth <= (sw ? hl : wl) && op.outHeight <= (sw ? wl : hl)) {
                RcsClient.p("mms image " + nm + " already sized, " + op.outWidth + "x" + op.outHeight + ", "
                        + raw.length + " bytes");
                return Mms.fil(mt, nm, LocationData.forSending(cx, raw), 1); // Messages (fork)
            }
        }
        boolean big = ib > 10000000;
        int[] dm = new int[2];
        Bitmap.CompressFormat fm = png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
        int q4 = big ? 100 : 90;
        Bitmap bm;
        byte[] out;
        try {
            bm = bdec(cx, ur, big ? 8192 : 2048, dm);
            out = benc(bm, fm, q4);
        } catch (OutOfMemoryError er) {
            throw new IOException("error resizing image " + nm + ": " + er, er);
        }
        RcsClient.p("mms image " + nm + " " + mt + " " + dm[0] + "x" + dm[1] + " scaled to " + bm.getWidth() + "x"
                + bm.getHeight() + ", " + fm + " q" + q4 + ", " + out.length + " bytes, budget " + ib);
        if (out.length > ib) {
            fm = Bitmap.CompressFormat.JPEG;
            q4 = 69;
            int lg = Math.max(bm.getWidth(), bm.getHeight()), sh = Math.min(bm.getWidth(), bm.getHeight());
            while (true) {
                try {
                    bm = bdec(cx, ur, lg, dm);
                    out = benc(bm, fm, q4);
                    RcsClient.p("mms image " + nm + " scaled to " + bm.getWidth() + "x" + bm.getHeight() + ", q" + q4
                            + ", " + out.length + " bytes");
                } catch (OutOfMemoryError er) {
                    RcsClient.err("mms image " + nm + " ran out of memory at a long side of " + lg + " px", er);
                }
                if (out.length <= ib) break;
                lg = (int) (lg * 0.7071067811865476);
                sh = (int) (sh * 0.7071067811865476);
                if (sh < 32) throw new IOException("error resizing image " + nm + ": no size fits " + ib + " bytes");
            }
            int lo = 69, hi = 101;
            try {
                while (hi - lo > 1) {
                    int md = (lo + hi) >> 1;
                    byte[] b4 = benc(bm, fm, md);
                    RcsClient.p("mms image " + nm + " q" + md + ", " + b4.length + " bytes");
                    if (b4.length > ib) {
                        hi = md;
                    } else {
                        lo = md;
                        q4 = md;
                        out = b4;
                        if (b4.length >= 0.95 * ib) break;
                    }
                }
            } catch (OutOfMemoryError er) {
                RcsClient.err("mms image " + nm + " ran out of memory in the quality search, q" + q4 + " stays", er);
            }
        }
        boolean jp = fm == Bitmap.CompressFormat.JPEG;
        int dt = nm.lastIndexOf('.');
        String n2 = jp ? (dt > 0 ? nm.substring(0, dt) : nm) + ".jpg" : nm;
        RcsClient.p("mms image " + n2 + " out, " + bm.getWidth() + "x" + bm.getHeight() + ", " + fm + " q" + q4 + ", "
                + out.length + " bytes, budget " + ib);
        return Mms.fil(jp ? "image/jpeg" : "image/png", n2, out, 1);
    }

    /**
     * Decodes an image to a software bitmap w/ its long side at most {@code max} px (EXIF orientation applied).
     * @param cx  app context
     * @param ur  the image URI
     * @param max the longest side, in px
     * @param dm  gets the full image width and height
     * @return the bitmap
     * @throws IOException when the image doesn't decode
     */
    private static Bitmap bdec(Context cx, Uri ur, int max, int[] dm) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(cx.getContentResolver(), ur), (dc, inf, src) -> {
            dm[0] = inf.getSize().getWidth();
            dm[1] = inf.getSize().getHeight();
            dc.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int lg = Math.max(dm[0], dm[1]);
            if (lg > max) dc.setTargetSize(Math.max(1, dm[0] * max / lg), Math.max(1, dm[1] * max / lg));
        });
    }

    /**
     * Compresses a bitmap.
     * @param bm the bitmap
     * @param fm the format
     * @param q  the quality, 0 to 100
     * @return the encoded bytes
     * @throws IOException when the encoder fails
     */
    private static byte[] benc(Bitmap bm, Bitmap.CompressFormat fm, int q) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        if (!bm.compress(fm, q, os)) throw new IOException("error encoding image as " + fm);
        return os.toByteArray();
    }

    /**
     * Builds the message headers and text part.
     * @param recipients every recipient address
     * @param text       text body, or empty for no text part
     * @return a send request with every recipient
     * @throws IOException when the recipient list or content is invalid
     */
    private static Mms.Pdu base(String[] recipients, String text) throws IOException {
        Set<String> pe = peers(recipients);
        if (pe.isEmpty()) throw new IOException("MMS needs a recipient");
        Mms.Pdu pdu = new Mms.Pdu();
        pdu.ty = Mms.SEND;
        pdu.tid = token();
        pdu.dt = System.currentTimeMillis() / 1000L;
        pdu.to.addAll(pe);
        if (text != null && !text.isEmpty()) pdu.ps.add(Mms.txt(text, 0));
        return pdu;
    }

    /**
     * Builds the PDU and reads an optional attachment without using external storage.
     * @param recipients every recipient address
     * @param text       text body, or empty for no text part
     * @param cx         app context used to open the attachment URI
     * @param attachment readable content URI string, or null
     * @param lim        the largest allowed size in bytes
     * @param cfg        the carrier MMS config
     * @return the send request
     * @throws IOException when the message has no content or a file cannot be read
     */
    private static Mms.Pdu pdu(String[] recipients, String text, Context cx, String attachment, int lim,
            android.os.Bundle cfg) throws IOException {
        Mms.Pdu pdu = base(recipients, text);
        if (attachment != null) {
            int bud = lim - 2048;
            for (Mms.Pt pt : pdu.ps) bud -= pt.d.length;
            pdu.ps.add(part(cx, Uri.parse(attachment), lim, bud, cfg));
        }
        if (pdu.ps.isEmpty()) throw new IOException("MMS needs text or an attachment");
        return pdu;
    }

    /**
     * Messages (fork): turns the chat's recipients into addresses the carrier's MMS server accepts.
     * Numbers saved with spaces, dashes or brackets ("(650) 555-0100") become plain numbers in E.164 when the
     * country is known ("+16505550100"), an RCS group id (32 hex characters) is dropped, and this phone's own
     * number is left out of a group (it's the sender). T-Mobile answers "service denied" (0xE1) otherwise.
     * @param cx         any context
     * @param line       the sending line
     * @param recipients the chat's recipients
     * @return the To addresses, in order, without repeats
     * @throws IOException when no address is left
     */
    static Set<String> toAddresses(Context cx, Tel line, String[] recipients) throws IOException {
        String country = "";
        try {
            android.telephony.TelephonyManager tm = cx.getSystemService(android.telephony.TelephonyManager.class)
                    .createForSubscriptionId(line.sid);
            String iso = tm.getSimCountryIso();
            if (iso != null) country = iso.toUpperCase(java.util.Locale.ROOT);
        } catch (RuntimeException ex) {
            RcsClient.p("mms: no SIM country for the To numbers: " + ex);
        }
        Set<String> out = new LinkedHashSet<>();
        for (String recipient : peers(recipients)) {
            if (recipient.indexOf('@') > 0) {
                out.add(recipient);
                continue;
            }
            if (recipient.matches("[0-9a-f]{32}")) continue;
            String digits = android.telephony.PhoneNumberUtils.normalizeNumber(recipient);
            if (digits.isEmpty()) continue;
            String e164 = country.isEmpty() ? null : android.telephony.PhoneNumberUtils.formatNumberToE164(digits, country);
            out.add(e164 != null ? e164 : digits);
        }
        if (out.size() > 1 && line.msis != null && !line.msis.isEmpty()) out.remove(line.msis);
        if (out.isEmpty()) throw new IOException("MMS needs a phone number or e-mail address to send to");
        return out;
    }

    /**
     * Messages (fork): adds a SMIL layout as the first part, like the stock Android messaging apps do. Some
     * carriers turn down a multipart MMS that has none.
     * @param pdu the message, with its text and file parts
     */
    static void addSmil(Mms.Pdu pdu) {
        StringBuilder body = new StringBuilder();
        for (Mms.Pt part : pdu.ps) {
            String kind = part.ct.startsWith("image/") ? "img" : part.ct.startsWith("video/") ? "video"
                    : part.ct.startsWith("audio/") ? "audio" : part.ct.equals("text/plain") ? "text" : "ref";
            String region = kind.equals("text") ? " region=\"Text\"" : kind.equals("img") || kind.equals("video") ? " region=\"Image\"" : "";
            body.append("<par dur=\"5000ms\"><").append(kind).append(" src=\"").append(part.cl).append("\"")
                    .append(region).append("/></par>");
        }
        String smil = "<smil><head><layout><root-layout/>"
                + "<region id=\"Image\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\" fit=\"meet\"/>"
                + "<region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\" fit=\"scroll\"/>"
                + "</layout></head><body>" + body + "</body></smil>";
        Mms.Pt part = new Mms.Pt();
        part.ct = "application/smil";
        part.nm = "smil.xml";
        part.cid = "<smil>";
        part.cl = "smil.xml";
        part.cs = 106;
        part.d = smil.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        pdu.ps.add(0, part);
    }

    /**
     * Validates and de-duplicates recipients while retaining their order.
     * @param recipients input addresses
     * @return unique nonblank addresses
     * @throws IOException when an address is null or blank
     */
    private static Set<String> peers(String[] recipients) throws IOException {
        if (recipients == null) throw new IOException("MMS recipients are absent");
        Set<String> out = new LinkedHashSet<>();
        for (String recipient : recipients) {
            if (recipient == null || recipient.trim().isEmpty()) {
                throw new IOException("MMS recipient is blank");
            }
            out.add(recipient.trim());
        }
        if (out.isEmpty()) throw new IOException("MMS needs a recipient");
        return out;
    }

    /**
     * Checks that the MMS provider row uses the proxy thread id.
     * @param cr  provider resolver
     * @param mid MMS row id
     * @param tid expected Telephony thread id
     * @throws IOException when the row is missing or has another thread id
     */
    private static void checkThread(ContentResolver cr, long mid, long tid) throws IOException {
        Uri mu = Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, Long.toString(mid));
        try (Cursor c = cr.query(mu, new String[]{"thread_id"}, null, null, null)) {
            if (c == null || !c.moveToFirst()) throw new IOException("MMS row is missing: " + mid);
            if (c.getLong(0) != tid) throw new IOException("MMS row thread does not match: " + mid);
        }
    }

    /**
     * Creates a cryptographically random 256-bit URI token.
     * @return lowercase hexadecimal token
     */
    private static String token() {
        byte[] b = new byte[32];
        RNG.nextBytes(b);
        char[] hx = "0123456789abcdef".toCharArray();
        char[] out = new char[b.length * 2];
        for (int n = 0; n < b.length; n++) {
            int v = b[n] & 255;
            out[n * 2] = hx[v >>> 4];
            out[n * 2 + 1] = hx[v & 15];
        }
        return new String(out);
    }
}
