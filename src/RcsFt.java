// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Messages (fork): receives RCS file transfers (pictures, videos, voice messages, files). An incoming
 * message whose part is application/vnd.gsma.rcs-ft-http+xml (GSMA RCC.07 FT over HTTP) carries a
 * small XML document that names the file and a download link on the RCS content server; this reads it,
 * downloads the file into files/shared/rcs and hands back its uri, so the row lands like an MMS picture.
 */
final class RcsFt {
    /** The largest file downloaded right away. */
    static final long MAX = 50L * 1024 * 1024;

    private static final Pattern INFO = Pattern.compile("<(?:[A-Za-z0-9_.-]+:)?file-info\\b([^<>]*)>");
    private static final Pattern INFO_END = Pattern.compile("</(?:[A-Za-z0-9_.-]+:)?file-info>");
    private static final Pattern DATA = Pattern.compile("<(?:[A-Za-z0-9_.-]+:)?data\\b([^<>]*)/?>");

    private RcsFt() {}

    /** One file of a transfer document. */
    static final class Info {
        String name = "";
        String type = "";
        long size = -1;
        String url = "";
        String until = "";
    }

    /** A downloaded file. */
    static final class Got {
        final String uri;
        final String type;
        final String name;

        Got(String uri, String type, String name) {
            this.uri = uri;
            this.type = type;
            this.name = name;
        }
    }

    /**
     * Reads the file entry (not the thumbnail) of a FT-HTTP document.
     * @param xml the document
     * @return the entry, or null when the document names no file link
     */
    static Info parse(String xml) {
        Matcher m = INFO.matcher(xml), close = INFO_END.matcher(xml);
        Info fb = null;
        for (int from = 0; m.find(from) && close.find(m.end()); from = close.end()) {
            String at = m.group(1), in = xml.substring(m.end(), close.start());
            String ty = attr(at, "type");
            Info f = new Info();
            f.name = un(nz(Tgm.xtag(in, "file-name")));
            f.type = un(nz(Tgm.xtag(in, "content-type")));
            try {
                f.size = Long.parseLong(nz(Tgm.xtag(in, "file-size")).trim());
            } catch (NumberFormatException ex) {
                f.size = -1;
            }
            Matcher d = DATA.matcher(in);
            if (d.find()) {
                f.url = un(attr(d.group(1), "url"));
                f.until = un(attr(d.group(1), "until"));
            }
            if (f.url.isEmpty()) continue;
            if ("file".equalsIgnoreCase(ty)) return f;
            if (!"thumbnail".equalsIgnoreCase(ty) && fb == null) fb = f;
        }
        return fb;
    }

    /**
     * Downloads the file of a transfer into files/shared/rcs. Tries w/ the RCS token first (like the
     * upload), then w/o it when the server refuses that, and follows up to 3 redirects.
     * @param cx any context
     * @param f  the file entry
     * @param tk the RCS token, or null
     * @return the stored file
     * @throws IOException when the link expired, the file is too big, or the download fails
     */
    static Got fetch(Context cx, Info f, byte[] tk) throws IOException {
        Object[] r = fetch0(cx, f, tk);
        File out = (File) r[0];
        return new Got(Shared.uri(cx, out).toString(), (String) r[1], f.name);
    }

    /** Downloads like {@link #fetch} and hands back the file and its type (Messages fork: also for decrypting). */
    private static Object[] fetch0(Context cx, Info f, byte[] tk) throws IOException {
        if (f.size > MAX) throw new IOException("file is " + f.size + " bytes, over the " + MAX + " byte limit");
        if (!f.until.isEmpty()) {
            try {
                if (java.time.OffsetDateTime.parse(f.until).toInstant().isBefore(java.time.Instant.now()))
                    throw new IOException("the download link expired at " + f.until);
            } catch (java.time.format.DateTimeParseException ex) {
                RcsClient.p("ft: unreadable until " + f.until + ", downloading anyway");
            }
        }
        Http h = new Http();
        // Messages (fork): never read more than the file limit into memory (a hostile server could otherwise
        // run the app out of memory, and the redelivered message would crash it again)
        h.maxBody = MAX;
        h.tmo = 30000; // a response may go quiet for at most 30 s
        h.publicOnly = true; // a sender's link may not point at this phone or the local network
        long end = System.currentTimeMillis() + 3L * 60 * 1000; // the whole download, redirects included, gets 3 minutes
        String url = f.url;
        Http.Rsp r = null;
        // Messages (fork): the link comes from the sender, so only https is fetched, and the RCS token only goes to
        // the carrier's own file server (the ftHTTPCSURI host from autoconfiguration), never to other hosts
        boolean auth = tk != null && tokenHost(cx, url);
        if (tk != null && !auth) RcsClient.p("ft: link isn't on the RCS file server, downloading without the token");
        for (int hop = 0; hop < 6; hop++) {
            if (!url.regionMatches(true, 0, "https://", 0, 8)) throw new IOException("the download link isn't https");
            h.maxTime = end - System.currentTimeMillis();
            if (h.maxTime <= 0) throw new IOException("the download took too long");
            LinkedHashMap<String, String> hd = new LinkedHashMap<>();
            hd.put("user-agent", Tgm.UAG);
            if (auth) hd.put("authorization", "Bearer " + Base64.encodeToString(tk, 2));
            r = h.get(url, hd);
            RcsClient.p("ft: download " + (auth ? "w/ token" : "w/o token") + " answered " + r.code);
            if ((r.code == 401 || r.code == 403) && auth) {
                auth = false;
                continue;
            }
            if (r.code >= 300 && r.code < 400 && r.hd("location") != null && hop < 5) {
                url = r.hd("location");
                // a redirect to another host never gets the token
                if (auth && !tokenHost(cx, url)) auth = false;
                continue;
            }
            break;
        }
        if (r == null || r.code != 200) throw new IOException("download answered " + (r == null ? "nothing" : r.code + " " + r.why));
        if (r.body.length == 0) throw new IOException("download answered 200 with no data");
        if (r.body.length > MAX) throw new IOException("downloaded file is over the size limit");
        String ty = !f.type.isEmpty() ? f.type : nz(r.hd("content-type"));
        if (ty.isEmpty()) ty = "application/octet-stream";
        ty = ty.split(";")[0].trim().toLowerCase(Locale.ROOT);
        File out = Shared.make(cx, "rcs", ext(f.name, ty));
        try (FileOutputStream os = new FileOutputStream(out)) {
            os.write(r.body);
        }
        RcsClient.p("ft: stored " + r.body.length + " byte " + ty);
        return new Object[]{out, ty};
    }

    /**
     * Messages (fork): tells if a download link is on an RCS file server of this phone (the host of the
     * ftHTTPCSURI that autoconfiguration gave a line), the only place the RCS token may go.
     * @param cx  any context
     * @param url the link
     * @return true for an https link on one of those exact hosts
     */
    static boolean tokenHost(Context cx, String url) {
        String host;
        try {
            java.net.URI uri = new java.net.URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
            host = uri.getHost().toLowerCase(Locale.ROOT);
        } catch (java.net.URISyntaxException ex) {
            return false;
        }
        for (java.util.Map.Entry<String, ?> en : cx.getSharedPreferences(Cid.PRF, 0).getAll().entrySet()) {
            if (!en.getKey().startsWith("acs_fts_") || !(en.getValue() instanceof String)) continue;
            try {
                java.net.URI server = new java.net.URI((String) en.getValue());
                if (server.getHost() != null && host.equals(server.getHost().toLowerCase(Locale.ROOT))) return true;
            } catch (java.net.URISyntaxException ex) {
                // a stored server url that doesn't parse can't vouch for any host
            }
        }
        return false;
    }

    /**
     * Names a received file for the notification and the chat list.
     * @param ty the media type
     * @return Photo, Video, Voice message, or File
     */
    static String label(String ty) {
        String t = ty == null ? "" : ty.toLowerCase(Locale.ROOT);
        return t.startsWith("image/") ? "Photo" : t.startsWith("video/") ? "Video"
                : t.startsWith("audio/") ? "Voice message" : "File";
    }

    private static String ext(String name, String ty) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String e = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (e.matches("[a-z0-9]{1,8}")) return e;
        }
        String e = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(ty);
        return e == null || e.isEmpty() ? "bin" : e;
    }

    private static String attr(String at, String nm) {
        Matcher m = Pattern.compile("(?:^|\\s)" + nm + "\\s*=\\s*\"([^\"]*)\"").matcher(at);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?:^|\\s)" + nm + "\\s*=\\s*'([^']*)'").matcher(at);
        return m.find() ? m.group(1) : "";
    }

    private static String un(String s) {
        return s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** True for a file that comes end-to-end encrypted (Google Messages / iPhones send message/mls-ft). */
    static boolean encrypted(String ty) {
        return ty != null && ty.toLowerCase(Locale.ROOT).startsWith("message/mls");
    }

    // ---------------------------------------------------------------- encrypted file receive

    /**
     * Reads the file keys out of the opened {@code <mls-file>} payload: SecretPayload (version u16, type u16,
     * generation u32, body vector), the body either an inner CPIM w/ the FileInfo protobuf or the protobuf itself.
     * @param sec the opened SecretPayload
     * @return the FileInfo
     * @throws IOException when the framing / the FileInfo doesn't parse
     */
    static MlsMedia.FileInfo info(byte[] sec) throws IOException {
        if (sec.length < 9) throw new IOException("the file key payload is too short");
        int p = 8, f = sec[p] & 255, pre = f >>> 6;
        if (pre == 3) throw new IOException("the file key payload has a reserved length prefix");
        long n = f & 63;
        p++;
        for (int k = 1; k < 1 << pre; k++) n = n << 8 | (sec[p++] & 255);
        if (n > sec.length - p) throw new IOException("the file key payload body runs past its end");
        byte[] body = java.util.Arrays.copyOfRange(sec, p, p + (int) n);
        byte[] data = body;
        String bs = new String(body, StandardCharsets.ISO_8859_1);
        int h1 = bs.indexOf("\r\n\r\n");
        if (h1 >= 0) {
            int h2 = bs.indexOf("\r\n\r\n", h1 + 4);
            int cut = h2 >= 0 ? h2 + 4 : h1 + 4;
            data = java.util.Arrays.copyOfRange(body, cut, body.length);
        }
        return MlsMedia.decodeFileInfo(data);
    }

    /**
     * Downloads one encrypted file and decrypts it (RCC.16 Annex C) into files/shared/rcs.
     * @param cx any context
     * @param f  the file entry of the FT-HTTP document
     * @param md the metadata w/ the keys from {@link #info}
     * @param tk the RCS token, or null
     * @return the stored plaintext file
     * @throws IOException when the download / a check fails
     * @throws java.security.GeneralSecurityException when the HMAC check / the cipher fails
     */
    static Got open(Context cx, Info f, MlsMedia.FileMetadata md, byte[] tk) throws IOException, java.security.GeneralSecurityException {
        if (md == null || md.encryptionInfo == null) throw new IOException("the file key payload has no keys for the file");
        File ef = (File) fetch0(cx, f, tk)[0];
        String ty = md.contentType == null || md.contentType.isEmpty() ? "application/octet-stream"
                : md.contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        String nm = md.fileName == null ? "" : md.fileName;
        File out = Shared.make(cx, "rcs", ext(nm, ty));
        if (!out.delete() && out.exists()) throw new IOException("can't reuse " + out);
        try {
            MlsMedia.decrypt(nm, md.encryptionInfo, ef.toPath(), out.toPath());
        } finally {
            if (!ef.delete()) RcsClient.p("ft: can't drop the encrypted download " + ef.getName());
        }
        RcsClient.p("ft: decrypted " + out.length() + " byte " + ty);
        return new Got(Shared.uri(cx, out).toString(), ty, nm);
    }

    /**
     * Reads the FT-HTTP part of a message body.
     * @param pb the message body
     * @return the document, or an empty string when the message has none
     * @throws IOException when the body does not decode
     */
    static String doc(byte[] pb) throws IOException {
        byte[] b = RcsClient.pbl(pb, Tgm.FTT);
        return b.length == 0 ? "" : new String(b, StandardCharsets.UTF_8);
    }
}
