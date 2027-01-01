// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.Telephony;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * MMS PDU codec per OMA-WAP-MMS-ENC-v1.3 and writer for the Telephony MMS provider.
 * Encodes M-Send.req and M-NotifyResp.ind, decodes M-Send.req and M-Retrieve.conf, and inserts messages into content://mms.
 * Provider writes need the default SMS role. No method here opens a network connection.
 */
final class Mms {
    static final int SEND = 0x80;
    static final int NTF = 0x82;
    static final int NRI = 0x83;
    static final int RETR = 0x84;
    static final int DLV = 0x86;
    static final int RRC = 0x87;
    static final int ROR = 0x88;
    static final int V12 = 0x12;
    static final int TQ = 0x7F;
    static final int SQ = 0x22;
    static final String IAT = "insert-address-token";
    static final String[] MT = {
        "*/*",
        "text/*",
        "text/html",
        "text/plain",
        "text/x-hdml",
        "text/x-ttml",
        "text/x-vCalendar",
        "text/x-vCard",
        "text/vnd.wap.wml",
        "text/vnd.wap.wmlscript",
        "text/vnd.wap.wta-event",
        "multipart/*",
        "multipart/mixed",
        "multipart/form-data",
        "multipart/byteranges",
        "multipart/alternative",
        "application/*",
        "application/java-vm",
        "application/x-www-form-urlencoded",
        "application/x-hdmlc",
        "application/vnd.wap.wmlc",
        "application/vnd.wap.wmlscriptc",
        "application/vnd.wap.wta-eventc",
        "application/vnd.wap.uaprof",
        "application/vnd.wap.wtls-ca-certificate",
        "application/vnd.wap.wtls-user-certificate",
        "application/x-x509-ca-cert",
        "application/x-x509-user-cert",
        "image/*",
        "image/gif",
        "image/jpeg",
        "image/tiff",
        "image/png",
        "image/vnd.wap.wbmp",
        "application/vnd.wap.multipart.*",
        "application/vnd.wap.multipart.mixed",
        "application/vnd.wap.multipart.form-data",
        "application/vnd.wap.multipart.byteranges",
        "application/vnd.wap.multipart.alternative",
        "application/xml",
        "text/xml",
        "application/vnd.wap.wbxml",
        "application/x-x968-cross-cert",
        "application/x-x968-ca-cert",
        "application/x-x968-user-cert",
        "text/vnd.wap.si",
        "application/vnd.wap.sic",
        "text/vnd.wap.sl",
        "application/vnd.wap.slc",
        "text/vnd.wap.co",
        "application/vnd.wap.coc",
        "application/vnd.wap.multipart.related",
        "application/vnd.wap.sia",
        "text/vnd.wap.connectivity-xml",
        "application/vnd.wap.connectivity-wbxml",
        "application/pkcs7-mime",
        "application/vnd.wap.hashed-certificate",
        "application/vnd.wap.signed-certificate",
        "application/vnd.wap.cert-response",
        "application/xhtml+xml",
        "application/wml+xml",
        "text/css",
        "application/vnd.wap.mms-message",
        "application/vnd.wap.rollover-certificate",
        "application/vnd.wap.locc+wbxml",
        "application/vnd.wap.loc+xml",
        "application/vnd.syncml.dm+wbxml",
        "application/vnd.syncml.dm+xml",
        "application/vnd.syncml.notification",
        "application/vnd.wap.xhtml+xml",
        "application/vnd.wv.csp.cir",
        "application/vnd.oma.dd+xml",
        "application/vnd.oma.drm.message",
        "application/vnd.oma.drm.content",
        "application/vnd.oma.drm.rights+xml",
        "application/vnd.oma.drm.rights+wbxml",
        "application/vnd.wv.csp+xml",
        "application/vnd.wv.csp+wbxml",
        "application/vnd.syncml.ds.notification",
        "audio/*",
        "video/*",
        "application/vnd.oma.dd2+xml",
        "application/mikey"
    };

    /**
     * One MMS part. Unset fields stay null or zero.
     */
    static final class Pt {
        String ct;
        String nm;
        String cid;
        String cl;
        int cs;
        String te;
        byte[] d;
    }

    /**
     * Header fields and parts of one PDU. Token fields hold the raw octet, and zero means absent.
     */
    static final class Pdu {
        int ty;
        String tid;
        int ver = V12;
        String mid;
        long dt;
        String fr;
        final List<String> to = new ArrayList<>();
        final List<String> cc = new ArrayList<>();
        String sub;
        int cls;
        long exp;
        boolean exa;
        int dr;
        int rr;
        int pri;
        int rs;
        String ct;
        String sta;
        String cl;
        long sz;
        int ss;
        int sbi = -1;
        final List<Pt> ps = new ArrayList<>();
    }

    /**
     * A parsed Content-Type value: media type plus the parameters this codec reads.
     */
    static final class Ct {
        String mt;
        String nm;
        int cs;
        String ty;
        String sta;
    }

    /**
     * A read cursor over a byte range. Every read moves p and fails at the end of the range.
     */
    static final class Rd {
        final byte[] b;
        final int e;
        int p;

        /**
         * Creates a cursor over b from index p up to but not including index e.
         *
         * @param b source bytes
         * @param p first index to read
         * @param e end index, exclusive
         */
        Rd(byte[] b, int p, int e) {
            this.b = b;
            this.p = p;
            this.e = e;
        }

        /**
         * Tells whether unread bytes remain.
         *
         * @return true when p is below the end index
         */
        boolean more() {
            return p < e;
        }

        /**
         * Reads the next byte without moving.
         *
         * @return the byte as 0 to 255
         * @throws IOException when no byte remains, the cursor stays put
         */
        int pk() throws IOException {
            if (p >= e) {
                throw new IOException("PDU ends at " + p);
            }
            return b[p] & 0xFF;
        }

        /**
         * Reads and consumes the next byte.
         *
         * @return the byte as 0 to 255
         * @throws IOException when no byte remains, the cursor stays put
         */
        int u() throws IOException {
            int x4 = pk();
            p++;
            return x4;
        }

        /**
         * Consumes c bytes and returns a cursor over them.
         *
         * @param c byte count
         * @return a cursor over the consumed range
         * @throws IOException when c is negative or passes the end, the cursor stays put
         */
        Rd sub(long c) throws IOException {
            if (c < 0 || c > e - p) {
                throw new IOException("length " + c + " passes the end at " + p);
            }
            Rd s4 = new Rd(b, p, p + (int) c);
            p += (int) c;
            return s4;
        }

        /**
         * Consumes c bytes and copies them.
         *
         * @param c byte count
         * @return the copied bytes
         * @throws IOException when c is negative or passes the end, the cursor stays put
         */
        byte[] n(long c) throws IOException {
            Rd s4 = sub(c);
            return Arrays.copyOfRange(s4.b, s4.p, s4.e);
        }
    }

    /**
     * Writes a uintvar: 7 bits per byte, high bit set on every byte but the last.
     *
     * @param ou output stream
     * @param v value from 0 to 34359738367
     * @throws IOException when v is out of range, the method writes nothing
     */
    static void uvw(ByteArrayOutputStream ou, long v) throws IOException {
        if (v < 0 || v >= 1L << 35) {
            throw new IOException("uintvar " + v + " is out of range");
        }
        int n4 = 1;
        while (n4 < 5 && (v >>> (7 * n4)) != 0) {
            n4++;
        }
        for (int k4 = n4 - 1; k4 >= 0; k4--) {
            int b4 = (int) (v >>> (7 * k4)) & 0x7F;
            ou.write(k4 > 0 ? b4 | 0x80 : b4);
        }
    }

    /**
     * Reads a uintvar of up to 5 bytes.
     *
     * @param r cursor
     * @return the value
     * @throws IOException when the PDU ends or the uintvar passes 5 bytes
     */
    static long uvr(Rd r) throws IOException {
        long v4 = 0;
        for (int k4 = 0; k4 < 5; k4++) {
            int b4 = r.u();
            v4 = (v4 << 7) | (b4 & 0x7F);
            if ((b4 & 0x80) == 0) {
                return v4;
            }
        }
        throw new IOException("uintvar passes 5 bytes at " + r.p);
    }

    /**
     * Writes a long-integer: one length byte, then big-endian bytes with no leading zero.
     * Zero writes as 01 00.
     *
     * @param ou output stream
     * @param v value, 0 or more
     * @throws IOException when v is negative, the method writes nothing
     */
    static void lnw(ByteArrayOutputStream ou, long v) throws IOException {
        if (v < 0) {
            throw new IOException("long-integer " + v + " is negative");
        }
        int n4 = 1;
        while (n4 < 8 && (v >>> (8 * n4)) != 0) {
            n4++;
        }
        ou.write(n4);
        for (int k4 = n4 - 1; k4 >= 0; k4--) {
            ou.write((int) (v >>> (8 * k4)) & 0xFF);
        }
    }

    /**
     * Reads a long-integer. A length byte of 0 reads as the value 0.
     *
     * @param r cursor
     * @return the value
     * @throws IOException when the PDU ends or the length byte passes 8
     */
    static long lnr(Rd r) throws IOException {
        int n4 = r.u();
        if (n4 > 8) {
            throw new IOException("long-integer length " + n4 + " at " + (r.p - 1));
        }
        long v4 = 0;
        for (int k4 = 0; k4 < n4; k4++) {
            v4 = (v4 << 8) | r.u();
        }
        return v4;
    }

    /**
     * Writes a short-integer: one byte with the high bit set.
     *
     * @param ou output stream
     * @param v value from 0 to 127
     * @throws IOException when v is out of range, the method writes nothing
     */
    static void shw(ByteArrayOutputStream ou, int v) throws IOException {
        if (v < 0 || v > 127) {
            throw new IOException("short-integer " + v + " is out of range");
        }
        ou.write(v | 0x80);
    }

    /**
     * Reads a short-integer.
     *
     * @param r cursor
     * @return the value from 0 to 127
     * @throws IOException when the PDU ends or the byte has no high bit, the byte stays consumed
     */
    static int shr(Rd r) throws IOException {
        int b4 = r.u();
        if (b4 < 0x80) {
            throw new IOException("short-integer expected at " + (r.p - 1) + ", got 0x" + Integer.toHexString(b4));
        }
        return b4 & 0x7F;
    }

    /**
     * Writes an integer-value: a short-integer below 128, else a long-integer.
     *
     * @param ou output stream
     * @param v value, 0 or more
     * @throws IOException when v is negative, the method writes nothing
     */
    static void inw(ByteArrayOutputStream ou, long v) throws IOException {
        if (v < 128) {
            shw(ou, (int) v);
        } else {
            lnw(ou, v);
        }
    }

    /**
     * Reads an integer-value, either a short-integer or a long-integer.
     *
     * @param r cursor
     * @return the value
     * @throws IOException when the PDU ends or the long-integer length passes 8
     */
    static long inr(Rd r) throws IOException {
        return r.pk() >= 0x80 ? shr(r) : lnr(r);
    }

    /**
     * Writes bytes followed by a NUL end byte.
     *
     * @param ou output stream
     * @param b4 the bytes
     * @throws IOException when b4 holds a NUL byte, the method writes nothing
     */
    static void zw(ByteArrayOutputStream ou, byte[] b4) throws IOException {
        for (byte x4 : b4) {
            if (x4 == 0) {
                throw new IOException("string holds a NUL byte");
            }
        }
        ou.write(b4, 0, b4.length);
        ou.write(0);
    }

    /**
     * Writes a text-string in UTF-8. A 0x7F quote byte leads when the first byte is 128 or more.
     *
     * @param ou output stream
     * @param s the text
     * @throws IOException when s holds a NUL character, the method writes nothing
     */
    static void tsw(ByteArrayOutputStream ou, String s) throws IOException {
        byte[] b4 = s.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream t4 = new ByteArrayOutputStream();
        if (b4.length > 0 && (b4[0] & 0x80) != 0) {
            t4.write(TQ);
        }
        zw(t4, b4);
        byte[] o4 = t4.toByteArray();
        ou.write(o4, 0, o4.length);
    }

    /**
     * Writes a quoted-string: 0x22, the UTF-8 bytes, then a NUL end byte.
     *
     * @param ou output stream
     * @param s the text
     * @throws IOException when s holds a NUL character, the method writes nothing
     */
    static void qsw(ByteArrayOutputStream ou, String s) throws IOException {
        ByteArrayOutputStream t4 = new ByteArrayOutputStream();
        t4.write(SQ);
        zw(t4, s.getBytes(StandardCharsets.UTF_8));
        byte[] o4 = t4.toByteArray();
        ou.write(o4, 0, o4.length);
    }

    /**
     * Reads the raw bytes of a text-string or quoted-string and drops the NUL end byte.
     *
     * @param r cursor
     * @param q one leading quote byte to skip, 0x7F for a text-string or 0x22 for a quoted-string
     * @return the bytes
     * @throws IOException when the PDU ends before the NUL byte
     */
    static byte[] zb(Rd r, int q) throws IOException {
        if (r.pk() == q) {
            r.p++;
        }
        int s4 = r.p;
        int c4;
        do {
            c4 = r.u();
        } while (c4 != 0);
        return Arrays.copyOfRange(r.b, s4, r.p - 1);
    }

    /**
     * Reads a text-string or quoted-string as UTF-8.
     *
     * @param r cursor
     * @param q one leading quote byte to skip, 0x7F or 0x22
     * @return the text
     * @throws IOException when the PDU ends before the NUL byte
     */
    static String tsr(Rd r, int q) throws IOException {
        return new String(zb(r, q), StandardCharsets.UTF_8);
    }

    /**
     * Writes a value-length: one byte below 31, else 0x1F and a uintvar.
     *
     * @param ou output stream
     * @param n length, 0 or more
     * @throws IOException when n is negative or too large, the method writes nothing
     */
    static void vlw(ByteArrayOutputStream ou, long n) throws IOException {
        if (n < 0) {
            throw new IOException("value-length " + n + " is negative");
        }
        if (n < 31) {
            ou.write((int) n);
        } else {
            ByteArrayOutputStream t4 = new ByteArrayOutputStream();
            uvw(t4, n);
            ou.write(31);
            byte[] o4 = t4.toByteArray();
            ou.write(o4, 0, o4.length);
        }
    }

    /**
     * Reads a value-length.
     *
     * @param r cursor
     * @return the length
     * @throws IOException when the PDU ends or the first byte is above 31
     */
    static long vle(Rd r) throws IOException {
        int b4 = r.u();
        if (b4 < 31) {
            return b4;
        }
        if (b4 == 31) {
            return uvr(r);
        }
        throw new IOException("value-length expected at " + (r.p - 1) + ", got 0x" + Integer.toHexString(b4));
    }

    /**
     * Writes the bytes of v behind a value-length.
     *
     * @param ou output stream
     * @param v the value bytes
     * @throws IOException when the length is out of range, the method writes nothing
     */
    static void vbw(ByteArrayOutputStream ou, ByteArrayOutputStream v) throws IOException {
        byte[] b4 = v.toByteArray();
        vlw(ou, b4.length);
        ou.write(b4, 0, b4.length);
    }

    /**
     * Writes an encoded-string-value. The method writes ASCII text as a text-string.
     * It writes other text as value-length, UTF-8 charset (106), then a text-string.
     *
     * @param ou output stream
     * @param s the text
     * @throws IOException when s holds a NUL character, the method writes nothing
     */
    static void esw(ByteArrayOutputStream ou, String s) throws IOException {
        boolean hi = false;
        for (char c4 : s.toCharArray()) {
            if (c4 > 127) {
                hi = true;
            }
        }
        if (!hi) {
            tsw(ou, s);
            return;
        }
        ByteArrayOutputStream v4 = new ByteArrayOutputStream();
        shw(v4, 106);
        tsw(v4, s);
        vbw(ou, v4);
    }

    /**
     * Maps an IANA MIBenum charset number to a Java charset.
     * Supports 0 (any, read as UTF-8), 3, 4, 106, 1000, 1013, 1014 and 1015, plus (Messages fork) the other common
     * MMS charsets by name; any other number reads as UTF-8.
     *
     * @param n4 MIBenum number
     * @return the charset
     * @throws IOException never since the fork's fallback; kept so the callers stay unchanged
     */
    static Charset chs(int n4) throws IOException {
        switch (n4) {
            case 0:
            case 106:
                return StandardCharsets.UTF_8;
            case 3:
                return StandardCharsets.US_ASCII;
            case 4:
                return StandardCharsets.ISO_8859_1;
            case 1000:
            case 1013:
                return StandardCharsets.UTF_16BE;
            case 1014:
                return StandardCharsets.UTF_16LE;
            case 1015:
                return StandardCharsets.UTF_16;
            default:
                // Messages (fork): the other common MIBenum numbers by name, and UTF-8 for anything else, so an
                // MMS in an unusual encoding still saves (with odd characters at worst) instead of getting lost
                String name = MIB_NAMES.get(n4);
                if (name != null) {
                    try {
                        return Charset.forName(name);
                    } catch (IllegalArgumentException ex) {
                        // this phone doesn't have that charset, fall through to UTF-8
                    }
                }
                RcsClient.p("mms: charset " + n4 + " has no mapping, reading it as UTF-8");
                return StandardCharsets.UTF_8;
        }
    }

    /** Messages (fork): IANA MIBenum numbers of the charsets MMS often uses, beyond the ones {@link #chs} knows. */
    private static final java.util.Map<Integer, String> MIB_NAMES = java.util.Map.ofEntries(
            java.util.Map.entry(5, "ISO-8859-2"), java.util.Map.entry(6, "ISO-8859-3"), java.util.Map.entry(7, "ISO-8859-4"),
            java.util.Map.entry(8, "ISO-8859-5"), java.util.Map.entry(9, "ISO-8859-6"), java.util.Map.entry(10, "ISO-8859-7"),
            java.util.Map.entry(11, "ISO-8859-8"), java.util.Map.entry(12, "ISO-8859-9"), java.util.Map.entry(17, "Shift_JIS"),
            java.util.Map.entry(18, "EUC-JP"), java.util.Map.entry(38, "EUC-KR"), java.util.Map.entry(39, "ISO-2022-JP"),
            java.util.Map.entry(109, "ISO-8859-13"), java.util.Map.entry(111, "ISO-8859-15"), java.util.Map.entry(113, "GBK"),
            java.util.Map.entry(114, "GB18030"), java.util.Map.entry(2025, "GB2312"), java.util.Map.entry(2026, "Big5"),
            java.util.Map.entry(2084, "KOI8-R"), java.util.Map.entry(2250, "windows-1250"), java.util.Map.entry(2251, "windows-1251"),
            java.util.Map.entry(2252, "windows-1252"), java.util.Map.entry(2253, "windows-1253"), java.util.Map.entry(2254, "windows-1254"),
            java.util.Map.entry(2255, "windows-1255"), java.util.Map.entry(2256, "windows-1256"), java.util.Map.entry(2257, "windows-1257"),
            java.util.Map.entry(2258, "windows-1258"));

    /**
     * Reads an encoded-string-value: blank, a plain text-string, or value-length with charset and text.
     *
     * @param r cursor
     * @return the text, empty for a blank value
     * @throws IOException when the PDU ends or the charset has no mapping
     */
    static String esr(Rd r) throws IOException {
        int b4 = r.pk();
        if (b4 == 0) {
            r.p++;
            return "";
        }
        if (b4 >= 32) {
            return tsr(r, TQ);
        }
        Rd s4 = r.sub(vle(r));
        int c4 = (int) inr(s4);
        return new String(zb(s4, TQ), chs(c4));
    }

    /**
     * Reads a media type: a text-string, or a well-known short-integer index into the WSP table.
     *
     * @param r cursor
     * @return the media type
     * @throws IOException when the PDU ends, the index is unknown, or the first byte is below 32
     */
    static String mtr(Rd r) throws IOException {
        int b4 = r.pk();
        if (b4 >= 0x80) {
            int x4 = r.u() & 0x7F;
            if (x4 >= MT.length) {
                throw new IOException("media type index " + x4 + " is unknown");
            }
            return MT[x4];
        }
        if (b4 < 32) {
            throw new IOException("media type expected at " + r.p + ", got 0x" + Integer.toHexString(b4));
        }
        return tsr(r, TQ);
    }

    /**
     * Skips one header or parameter value of unknown shape.
     *
     * @param r cursor
     * @throws IOException when the PDU ends inside the value
     */
    static void skv(Rd r) throws IOException {
        int b4 = r.u();
        if (b4 >= 128) {
            return;
        }
        if (b4 < 31) {
            r.sub(b4);
        } else if (b4 == 31) {
            r.sub(uvr(r));
        } else {
            r.p--;
            zb(r, TQ);
        }
    }

    /**
     * Reads a token octet such as a message class, priority or yes/no value.
     * A text form skips and returns 0.
     *
     * @param r cursor
     * @return the raw octet, or 0 for a text form
     * @throws IOException when the PDU ends inside the value
     */
    static int tok(Rd r) throws IOException {
        if (r.pk() >= 0x80) {
            return r.u();
        }
        skv(r);
        return 0;
    }

    /**
     * Strips the type suffix from an address, such as /TYPE=PLMN.
     *
     * @param a the address
     * @return the address up to the first slash
     */
    static String adr(String a) {
        int x4 = a.indexOf('/');
        return x4 < 0 ? a : a.substring(0, x4);
    }

    /**
     * Adds /TYPE=PLMN to a phone number. Email addresses and tagged addresses stay as given.
     *
     * @param a the address
     * @return the address ready for a To or Cc header
     */
    static String tag(String a) {
        return a.indexOf('@') >= 0 || a.contains("/TYPE=") ? a : a + "/TYPE=PLMN";
    }

    /**
     * Reads one Content-Type parameter into c. The method skips unknown parameters.
     *
     * @param s cursor over the parameter bytes
     * @param c result, updated in place
     * @throws IOException when the PDU ends inside the parameter or the charset has no mapping
     */
    static void prm(Rd s, Ct c) throws IOException {
        int t4 = s.pk();
        if (t4 < 32) {
            throw new IOException("parameter octet 0x" + Integer.toHexString(t4) + " at " + s.p);
        }
        if (t4 < 0x80) {
            tsr(s, TQ);
            skv(s);
            return;
        }
        s.p++;
        switch (t4) {
            case 0x83:
            case 0x89:
                c.ty = mtr(s);
                break;
            case 0x8A:
            case 0x99:
                c.sta = tsr(s, TQ);
                break;
            case 0x81:
                c.cs = (int) inr(s);
                break;
            case 0x85:
            case 0x97:
                c.nm = tsr(s, TQ);
                break;
            default:
                skv(s);
        }
    }

    /**
     * Reads a Content-Type value: a bare media type, or value-length, media type and parameters.
     *
     * @param r cursor
     * @return the parsed value
     * @throws IOException when the PDU ends or a field breaks the format
     */
    static Ct cty(Rd r) throws IOException {
        Ct c4 = new Ct();
        if (r.pk() < 32) {
            Rd s4 = r.sub(vle(r));
            c4.mt = mtr(s4);
            while (s4.more()) {
                prm(s4, c4);
            }
        } else {
            c4.mt = mtr(r);
        }
        return c4;
    }

    /**
     * Reads one part header into q. The method skips unknown headers.
     *
     * @param h cursor over the header bytes after the content type
     * @param q result, updated in place
     * @throws IOException when the PDU ends inside the header
     */
    static void phd(Rd h, Pt q) throws IOException {
        int t4 = h.u();
        switch (t4) {
            case 0x8E:
                q.cl = tsr(h, TQ);
                break;
            case 0xC0:
                q.cid = tsr(h, SQ);
                break;
            case 0xC8:
                q.te = tsr(h, TQ);
                break;
            default:
                if (t4 < 32) {
                    throw new IOException("part header octet 0x" + Integer.toHexString(t4) + " at " + (h.p - 1));
                }
                if (t4 < 0x80) {
                    h.p--;
                    String k4 = tsr(h, TQ);
                    String v4 = tsr(h, TQ);
                    if (k4.equalsIgnoreCase("Content-Transfer-Encoding")) {
                        q.te = v4;
                    } else if (k4.equalsIgnoreCase("Content-ID")) {
                        q.cid = v4;
                    } else if (k4.equalsIgnoreCase("Content-Location")) {
                        q.cl = v4;
                    }
                } else {
                    skv(h);
                }
        }
    }

    /**
     * Undoes a part Content-Transfer-Encoding.
     * Supports base64 and quoted-printable. The plain encodings return the bytes as given.
     *
     * @param te encoding name, or null for none
     * @param d the encoded bytes
     * @return the decoded bytes
     * @throws IOException when the encoding is unknown or the encoded text breaks the format
     */
    static byte[] ted(String te, byte[] d) throws IOException {
        if (te == null || te.equalsIgnoreCase("7bit") || te.equalsIgnoreCase("8bit") || te.equalsIgnoreCase("binary")) {
            return d;
        }
        if (te.equalsIgnoreCase("base64")) {
            try {
                return Base64.getMimeDecoder().decode(d);
            } catch (IllegalArgumentException e4) {
                throw new IOException("base64 part breaks the format: " + e4.getMessage(), e4);
            }
        }
        if (!te.equalsIgnoreCase("quoted-printable")) {
            throw new IOException("transfer encoding " + te + " is unknown");
        }
        ByteArrayOutputStream ou = new ByteArrayOutputStream();
        int k4 = 0;
        while (k4 < d.length) {
            int b4 = d[k4++] & 0xFF;
            if (b4 != '=') {
                ou.write(b4);
                continue;
            }
            int x4 = k4 < d.length ? d[k4] : -1;
            if (x4 == '\n') {
                k4++;
                continue;
            }
            if (x4 == '\r' && k4 + 1 < d.length && d[k4 + 1] == '\n') {
                k4 += 2;
                continue;
            }
            if (k4 + 1 >= d.length) {
                throw new IOException("quoted-printable escape cut at " + k4);
            }
            int h4 = Character.digit((char) (d[k4] & 0xFF), 16);
            int l4 = Character.digit((char) (d[k4 + 1] & 0xFF), 16);
            if (h4 < 0 || l4 < 0) {
                throw new IOException("quoted-printable escape bad at " + k4);
            }
            ou.write(h4 * 16 + l4);
            k4 += 2;
        }
        return ou.toByteArray();
    }

    /**
     * Writes the multipart body: a part count, then for each part the header length, data length, headers and data.
     * Part headers hold the content type with name and charset parameters, Content-Location (0x8E) and Content-ID (0xC0).
     *
     * @param ou output stream
     * @param ps the parts
     * @throws IOException when a part holds a NUL character or a length is out of range
     */
    static void bdw(ByteArrayOutputStream ou, List<Pt> ps) throws IOException {
        uvw(ou, ps.size());
        for (Pt q4 : ps) {
            ByteArrayOutputStream c4 = new ByteArrayOutputStream();
            tsw(c4, q4.ct);
            if (q4.nm != null) {
                c4.write(0x85);
                tsw(c4, q4.nm);
            }
            if (q4.cs != 0) {
                c4.write(0x81);
                inw(c4, q4.cs);
            }
            ByteArrayOutputStream h4 = new ByteArrayOutputStream();
            vbw(h4, c4);
            if (q4.cl != null) {
                h4.write(0x8E);
                tsw(h4, q4.cl);
            }
            if (q4.cid != null) {
                h4.write(0xC0);
                qsw(h4, q4.cid);
            }
            byte[] hb = h4.toByteArray();
            uvw(ou, hb.length);
            uvw(ou, q4.d.length);
            ou.write(hb, 0, hb.length);
            ou.write(q4.d, 0, q4.d.length);
        }
    }

    /**
     * Reads the multipart body and applies each part transfer encoding.
     *
     * @param r cursor at the part count
     * @param ps list that receives the parts
     * @throws IOException when the body ends early, a length passes the end, or a part field breaks the format
     */
    static void bdr(Rd r, List<Pt> ps) throws IOException {
        long cnt = uvr(r);
        for (long k4 = 0; k4 < cnt; k4++) {
            long hl = uvr(r);
            long dl = uvr(r);
            Rd h4 = r.sub(hl);
            Pt q4 = new Pt();
            Ct c4 = cty(h4);
            q4.ct = c4.mt;
            q4.nm = c4.nm;
            q4.cs = c4.cs;
            while (h4.more()) {
                phd(h4, q4);
            }
            q4.d = ted(q4.te, r.n(dl));
            q4.te = null;
            ps.add(q4);
        }
    }

    /**
     * Encodes an M-Send.req PDU. From is always the insert-address token.
     * Content-Type is multipart.related. Type and Start come from part 0.
     * The method omits zero fields (date, class, priority, expiry, delivery report, read report).
     *
     * @param m4 the message, with a transaction id, a To or Cc address and at least one part
     * @return the PDU bytes
     * @throws IOException when a required field is missing or a string holds a NUL character, nothing returns
     */
    static byte[] enc(Pdu m4) throws IOException {
        if (m4.tid == null) {
            throw new IOException("M-Send.req needs a transaction id");
        }
        if (m4.to.isEmpty() && m4.cc.isEmpty()) {
            throw new IOException("M-Send.req needs a To or Cc address");
        }
        if (m4.ps.isEmpty()) {
            throw new IOException("M-Send.req needs at least one part");
        }
        for (int k4 = 0; k4 < m4.ps.size(); k4++) {
            Pt q4 = m4.ps.get(k4);
            if (q4.ct == null || q4.d == null) {
                throw new IOException("part " + k4 + " needs a content type and data");
            }
        }
        ByteArrayOutputStream ou = new ByteArrayOutputStream();
        ou.write(0x8C);
        ou.write(SEND);
        ou.write(0x98);
        tsw(ou, m4.tid);
        ou.write(0x8D);
        shw(ou, m4.ver);
        if (m4.dt != 0) {
            ou.write(0x85);
            lnw(ou, m4.dt);
        }
        ou.write(0x89);
        ou.write(1);
        ou.write(0x81);
        for (String a4 : m4.to) {
            ou.write(0x97);
            esw(ou, tag(a4));
        }
        for (String a4 : m4.cc) {
            ou.write(0x82);
            esw(ou, tag(a4));
        }
        if (m4.sub != null) {
            ou.write(0x96);
            esw(ou, m4.sub);
        }
        if (m4.cls != 0) {
            ou.write(0x8A);
            ou.write(m4.cls);
        }
        if (m4.pri != 0) {
            ou.write(0x8F);
            ou.write(m4.pri);
        }
        if (m4.exp != 0) {
            ByteArrayOutputStream e4 = new ByteArrayOutputStream();
            e4.write(m4.exa ? 0x80 : 0x81);
            lnw(e4, m4.exp);
            ou.write(0x88);
            vbw(ou, e4);
        }
        if (m4.dr != 0) {
            ou.write(0x86);
            ou.write(m4.dr);
        }
        if (m4.rr != 0) {
            ou.write(0x90);
            ou.write(m4.rr);
        }
        Pt p0 = m4.ps.get(0);
        ByteArrayOutputStream c4 = new ByteArrayOutputStream();
        c4.write(0xB3);
        c4.write(0x89);
        tsw(c4, p0.ct);
        if (p0.cid != null) {
            c4.write(0x8A);
            tsw(c4, p0.cid);
        }
        ou.write(0x84);
        vbw(ou, c4);
        bdw(ou, m4.ps);
        RcsClient.p("  mms enc " + ou.size() + " bytes, parts=" + m4.ps.size());
        return ou.toByteArray();
    }

    /**
     * Decodes an M-Send.req or M-Retrieve.conf PDU. Use ind for a WAP push PDU.
     * The method reads headers up to Content-Type, then the multipart body, and skips unknown headers.
     * From loses its address type suffix. The insert-address token leaves fr null.
     * A failed M-Retrieve.conf comes back w/o parts.
     *
     * @param pdu the PDU bytes
     * @return the header fields and the decoded parts
     * @throws IOException when the PDU ends early, a field breaks the format, or the message type or body is wrong
     */
    static Pdu dec(byte[] pdu) throws IOException {
        Rd r = new Rd(pdu, 0, pdu.length);
        Pdu m4 = new Pdu();
        boolean go = true;
        while (go && r.more()) {
            int f4 = r.u();
            switch (f4) {
                case 0x8C:
                    m4.ty = r.u();
                    break;
                case 0x98:
                    m4.tid = tsr(r, TQ);
                    break;
                case 0x8D:
                    m4.ver = shr(r);
                    break;
                case 0x85:
                    m4.dt = lnr(r);
                    break;
                case 0x89:
                    m4.fr = frr(r);
                    break;
                case 0x97:
                    m4.to.add(adr(esr(r)));
                    break;
                case 0x82:
                    m4.cc.add(adr(esr(r)));
                    break;
                case 0x96:
                    m4.sub = esr(r);
                    break;
                case 0x8B:
                    m4.mid = tsr(r, TQ);
                    break;
                case 0x8A:
                    m4.cls = tok(r);
                    break;
                case 0x8F:
                    m4.pri = tok(r);
                    break;
                case 0x86:
                    m4.dr = tok(r);
                    break;
                case 0x90:
                    m4.rr = tok(r);
                    break;
                case 0x99:
                    m4.rs = tok(r);
                    break;
                case 0x88:
                    exr(r, m4);
                    break;
                case 0x84: {
                    Ct c4 = cty(r);
                    m4.ct = c4.mt;
                    m4.sta = c4.sta;
                    go = false;
                    break;
                }
                default:
                    skh(r, f4);
            }
        }
        if (m4.ty != SEND && m4.ty != RETR) {
            throw new IOException("message type 0x" + Integer.toHexString(m4.ty) + " is not M-Send.req or M-Retrieve.conf");
        }
        if (m4.ty == RETR && m4.rs != 0 && m4.rs != 0x80) {
            RcsClient.p("  mms dec M-Retrieve.conf retr_st=0x" + Integer.toHexString(m4.rs) + ", body skipped");
            return m4;
        }
        if (m4.ct == null) {
            throw new IOException("PDU has an invalid Content-Type: none");
        }
        if (!m4.ct.startsWith("multipart/") && !m4.ct.startsWith("application/vnd.wap.multipart.")) {
            throw new IOException("Content-Type " + m4.ct + " is not multipart");
        }
        bdr(r, m4.ps);
        RcsClient.p("  mms dec type=0x" + Integer.toHexString(m4.ty) + " parts=" + m4.ps.size() + " of " + pdu.length + " bytes");
        return m4;
    }

    /**
     * Reads a From value: value-length, then the address-present token with an address,
     * or the insert-address token alone.
     *
     * @param r cursor at the value-length
     * @return the address without its type suffix, or null for the insert-address token
     * @throws IOException when the PDU ends early or the token is unknown
     */
    static String frr(Rd r) throws IOException {
        Rd s4 = r.sub(vle(r));
        int t4 = s4.u();
        if (t4 == 0x80) {
            return adr(esr(s4));
        }
        if (t4 != 0x81) {
            throw new IOException("From token 0x" + Integer.toHexString(t4) + " is unknown");
        }
        return null;
    }

    /**
     * Reads an Expiry value into m: value-length, the absolute (0x80) or relative token,
     * then the time.
     *
     * @param r cursor at the value-length
     * @param m result, updated in place
     * @throws IOException when the PDU ends early or the length passes the end
     */
    static void exr(Rd r, Pdu m) throws IOException {
        Rd s4 = r.sub(vle(r));
        m.exa = s4.u() == 0x80;
        m.exp = inr(s4);
    }

    /**
     * Logs and skips one header that the caller does not read.
     *
     * @param r cursor just after the header octet
     * @param f the header octet, or the first byte of a text header name
     * @throws IOException when the octet is below 32 or the PDU ends inside the value
     */
    static void skh(Rd r, int f) throws IOException {
        if (f < 32) {
            throw new IOException("header octet 0x" + Integer.toHexString(f) + " at " + (r.p - 1));
        }
        if (f < 0x80) {
            r.p--;
            RcsClient.p("  mms skip header " + tsr(r, TQ));
        } else {
            RcsClient.p("  mms skip header 0x" + Integer.toHexString(f));
        }
        skv(r);
    }

    /**
     * Decodes the headers of a PDU that a WAP push carries, such as M-Notification.ind,
     * M-Delivery.ind or M-Read-Orig.ind. The method reads every header to the end of the PDU,
     * skips unknown headers and reads no body. Content-Type, when present, gets skipped too.
     * Status (0x95) and Read-Status (0x9B) land in ss.
     *
     * @param pdu the PDU bytes, the data extra of the push
     * @return the header fields: type, transaction id, From, Content-Location, size, expiry and others
     * @throws IOException when the PDU ends early, a field breaks the format, the type is absent,
     *         or an M-Notification.ind holds no Content-Location
     */
    static Pdu ind(byte[] pdu) throws IOException {
        Rd r = new Rd(pdu, 0, pdu.length);
        Pdu m4 = new Pdu();
        while (r.more()) {
            int f4 = r.u();
            switch (f4) {
                case 0x8C:
                    m4.ty = r.u();
                    break;
                case 0x98:
                    m4.tid = tsr(r, TQ);
                    break;
                case 0x8D:
                    m4.ver = shr(r);
                    break;
                case 0x85:
                    m4.dt = lnr(r);
                    break;
                case 0x89:
                    m4.fr = frr(r);
                    break;
                case 0x97:
                    m4.to.add(adr(esr(r)));
                    break;
                case 0x82:
                    m4.cc.add(adr(esr(r)));
                    break;
                case 0x96:
                    m4.sub = esr(r);
                    break;
                case 0x8B:
                    m4.mid = tsr(r, TQ);
                    break;
                case 0x8A:
                    m4.cls = tok(r);
                    break;
                case 0x83:
                    m4.cl = tsr(r, TQ);
                    break;
                case 0x8E:
                    m4.sz = lnr(r);
                    break;
                case 0x88:
                    exr(r, m4);
                    break;
                case 0x95:
                case 0x9B:
                    m4.ss = tok(r);
                    break;
                case 0x92:
                    m4.rs = tok(r);
                    break;
                default:
                    skh(r, f4);
            }
        }
        if (m4.ty == 0) {
            throw new IOException("push PDU holds no message type");
        }
        if (m4.ty == NTF && m4.cl == null) {
            throw new IOException("M-Notification.ind holds no Content-Location");
        }
        RcsClient.p("  mms ind type=0x" + Integer.toHexString(m4.ty) + " tid=" + m4.tid + " size=" + m4.sz
                + " of " + pdu.length + " bytes");
        return m4;
    }

    /**
     * Encodes an M-NotifyResp.ind PDU.
     *
     * @param tid the transaction id from the M-Notification.ind
     * @param ss  the X-Mms-Status octet, for example 0x81 (retrieved) / 0x83 (deferred)
     * @return the PDU bytes
     * @throws IOException when {@code tid} holds a NUL character
     */
    static byte[] nri(String tid, int ss) throws IOException {
        ByteArrayOutputStream ou = new ByteArrayOutputStream();
        ou.write(0x8C);
        ou.write(NRI);
        ou.write(0x98);
        tsw(ou, tid);
        ou.write(0x8D);
        shw(ou, V12);
        ou.write(0x95);
        ou.write(ss);
        RcsClient.p("  mms enc M-NotifyResp.ind tid=" + tid + " status=0x" + Integer.toHexString(ss) + ", " + ou.size() + " bytes");
        return ou.toByteArray();
    }

    /**
     * Builds a text/plain part named text_k.txt with Content-ID text_k in angle brackets and UTF-8 charset.
     *
     * @param s the text
     * @param k part index used in the names
     * @return the part
     */
    static Pt txt(String s, int k) {
        Pt q4 = new Pt();
        q4.ct = "text/plain";
        q4.nm = "text_" + k + ".txt";
        q4.cid = "<text_" + k + ">";
        q4.cl = q4.nm;
        q4.cs = 106;
        q4.d = s.getBytes(StandardCharsets.UTF_8);
        return q4;
    }

    /**
     * Builds a file part with Content-ID file_k in angle brackets.
     *
     * @param ct the real mime type, such as image/png
     * @param nm the file name
     * @param d the file bytes
     * @param k part index used in the Content-ID
     * @return the part
     */
    static Pt fil(String ct, String nm, byte[] d, int k) {
        Pt q4 = new Pt();
        q4.ct = ct;
        q4.nm = nm;
        q4.cid = "<file_" + k + ">";
        q4.cl = nm;
        q4.d = d;
        return q4;
    }

    /** Messages (fork): true once this phone turned out to have no sub_id in its address and part tables. */
    private static volatile boolean noSub;

    /**
     * Messages (fork): inserts an address or part row. Older Androids have no sub_id column in those two tables and
     * refuse the whole row over it, so no MMS or RCS message could be stored there; the row then goes in w/o it (the
     * message row itself still names the SIM).
     * @param cr resolver
     * @param to the table's uri
     * @param v4 the row
     * @return the new row's uri, or null when the provider refuses it
     */
    private static Uri insert(ContentResolver cr, Uri to, ContentValues v4) {
        if (noSub) v4.remove("sub_id");
        Uri row = cr.insert(to, v4);
        if (row != null || !v4.containsKey("sub_id")) return row;
        v4.remove("sub_id");
        row = cr.insert(to, v4);
        if (row != null) {
            noSub = true;
            RcsClient.p("mms: this phone's address and part tables have no sub_id, leaving it out");
        }
        return row;
    }

    /**
     * Inserts one address row for a message.
     *
     * @param cr resolver
     * @param au the content://mms/ID/addr URI
     * @param a the address
     * @param t type: 137 from, 151 to, 130 cc
     * @param sb the subscription of the row, or -1 to leave the column to the provider
     * @throws IOException when the provider returns null, so wr removes the message
     */
    static void adw(ContentResolver cr, Uri au, String a, int t, int sb) throws IOException {
        ContentValues v4 = new ContentValues();
        v4.put("address", a);
        v4.put("type", t);
        v4.put("charset", 106);
        if (sb >= 0) {
            v4.put("sub_id", sb);
        }
        if (insert(cr, au, v4) == null) {
            throw new IOException("addr insert returned null for " + a);
        }
    }

    /**
     * Inserts one part row. The provider rejects _data from this app, so the row holds no _data.
     * Text/plain and application/smil parts keep their text in the text column.
     * Other parts receive their bytes through openOutputStream on the returned part URI.
     *
     * @param cr resolver
     * @param pu the content://mms/ID/part URI
     * @param q the part
     * @param sb the subscription of the row, or -1 to leave the column to the provider
     * @throws IOException when the provider returns null, no stream opens, or the charset has no mapping
     */
    static void ptw(ContentResolver cr, Uri pu, Pt q, int sb) throws IOException {
        boolean tx = "text/plain".equals(q.ct) || "application/smil".equals(q.ct);
        ContentValues v4 = new ContentValues();
        v4.put("ct", q.ct);
        if (sb >= 0) {
            v4.put("sub_id", sb);
        }
        if (q.nm != null) {
            v4.put("name", q.nm);
        }
        if (q.cid != null) {
            v4.put("cid", q.cid);
        }
        if (q.cl != null) {
            v4.put("cl", q.cl);
        }
        if (q.cs != 0 || tx) {
            v4.put("chset", q.cs != 0 ? q.cs : 106);
        }
        if (tx) {
            v4.put("text", new String(q.d, chs(q.cs)));
        }
        Uri u4 = insert(cr, pu, v4);
        if (u4 == null) {
            throw new IOException("part insert returned null for " + q.ct);
        }
        if (tx) {
            return;
        }
        try (OutputStream os = cr.openOutputStream(u4)) {
            if (os == null) {
                throw new IOException("no output stream for " + u4);
            }
            os.write(q.d);
        }
    }

    /**
     * Writes a message into the Telephony MMS provider: one pdu row, address rows and part rows.
     * Needs the default SMS role. A failure after the pdu insert removes the new message and rethrows.
     * The call sends nothing.
     *
     * @param cx app context
     * @param m4 the message
     * @param box 1 for inbox, 2 for sent
     * @param rd 1 when read, else 0
     * @param pe addresses of the other people in the thread
     * @return the new message row id
     * @throws IOException when the provider refuses a row, an inbox message has no From, or a part fails to write
     */
    static long wr(Context cx, Pdu m4, int box, int rd, Set<String> pe) throws IOException {
        if (box == 1 && m4.fr == null) {
            throw new IOException("inbox message needs a From address");
        }
        boolean txo = true;
        for (Pt q4 : m4.ps) {
            if (!"text/plain".equals(q4.ct)) {
                txo = false;
            }
        }
        ContentResolver cr = cx.getContentResolver();
        ContentValues v4 = new ContentValues();
        v4.put("thread_id", Telephony.Threads.getOrCreateThreadId(cx, pe));
        if (m4.dt != 0) {
            v4.put("date", m4.dt);
        }
        v4.put("msg_box", box);
        v4.put("read", rd);
        v4.put("m_type", m4.ty);
        v4.put("v", m4.ver);
        if (m4.ty != NTF) {
            v4.put("ct_t", m4.ct != null ? m4.ct : "application/vnd.wap.multipart.related");
        }
        v4.put("sub_cs", m4.sub != null ? 106 : 0);
        if (m4.sbi >= 0) {
            v4.put("sub_id", m4.sbi);
        }
        if (m4.ty != NTF) {
            v4.put("text_only", txo ? 1 : 0);
        }
        if (m4.mid != null) {
            v4.put("m_id", m4.mid);
        }
        if (m4.tid != null) {
            v4.put("tr_id", m4.tid);
        }
        if (m4.sub != null) {
            v4.put("sub", m4.sub);
        }
        if (m4.cl != null) {
            v4.put("ct_l", m4.cl);
        }
        if (m4.sz != 0) {
            v4.put("m_size", m4.sz);
        }
        if (m4.exp != 0) {
            v4.put("exp", m4.exa ? m4.exp : System.currentTimeMillis() / 1000L + m4.exp);
        }
        Uri mu = cr.insert(Telephony.Mms.CONTENT_URI, v4);
        if (mu == null) {
            throw new IOException("mms insert returned null, box " + box);
        }
        long id = ContentUris.parseId(mu);
        boolean ok = false;
        try {
            Uri au = Telephony.Mms.Addr.getAddrUriForMessage(String.valueOf(id));
            adw(cr, au, m4.fr != null ? m4.fr : IAT, 137, m4.sbi);
            for (String a4 : m4.to) {
                adw(cr, au, a4, 151, m4.sbi);
            }
            for (String a4 : m4.cc) {
                adw(cr, au, a4, 130, m4.sbi);
            }
            Uri pu = Telephony.Mms.Part.getPartUriForMessage(String.valueOf(id));
            for (Pt q4 : m4.ps) {
                ptw(cr, pu, q4, m4.sbi);
            }
            ok = true;
        } finally {
            if (!ok) {
                cr.delete(mu, null, null);
            }
        }
        RcsClient.p("  mms row " + id + " box=" + box + " parts=" + m4.ps.size());
        return id;
    }

    /**
     * Writes an RCS message into the Telephony provider as an MMS row.
     * RCS history then exports through the same provider as MMS.
     * This method performs no send and opens no network connection. It just inserts rows.
     * The method sets the row to read. Needs the default SMS role.
     *
     * @param cx app context
     * @param in true for an incoming message (inbox), false for an outgoing one (sent)
     * @param fr sender address, used when in is true
     * @param pe addresses of the other people in the thread, with the sender for incoming messages
     * @param ms message time in milliseconds
     * @param mid RCS message id, stored as the MMS message id
     * @param tx message text, or null for none
     * @param fs file parts built with fil, empty for none
     * @param sb the subscription that carries the message, or -1 to leave the column unset
     * @param tag the tr_id value (the RCS tag), or null for none
     * @return the new message row id
     * @throws IOException when the provider refuses a row, an incoming message has no sender, or a part fails to write
     */
    static long rcsw(Context cx, boolean in, String fr, Set<String> pe, long ms, String mid, String tx, List<Pt> fs, int sb, String tag) throws IOException {
        Pdu m4 = new Pdu();
        m4.sbi = sb;
        m4.tid = tag;
        m4.ty = in ? RETR : SEND;
        m4.mid = mid;
        m4.dt = ms / 1000;
        if (in) {
            m4.fr = fr;
        }
        for (String a4 : pe) {
            if (!in || !a4.equals(fr)) {
                m4.to.add(a4);
            }
        }
        if (tx != null) {
            m4.ps.add(txt(tx, 0));
        }
        m4.ps.addAll(fs);
        return wr(cx, m4, in ? 1 : 2, in ? 0 : 1, pe);
    }
}
