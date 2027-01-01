// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Collections;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal blocking HTTP/1.1 client over raw sockets (tls / plain) w/ a cookie jar.
 */
final class Http {
    final Map<String, String> jar = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Messages (fork): the host each cookie came from; a cookie only goes back to that host. */
    private final Map<String, String> cookieHost = Collections.synchronizedMap(new LinkedHashMap<>());
    int tmo = 120000;
    /** Messages (fork): the largest response body this client reads, or 0 for no limit. */
    long maxBody = 32L * 1024 * 1024; // Messages (fork): no answer is read past 32 MB unless a caller asks for more
    /** Messages (fork): how long one whole response may take to arrive, in ms, or 0 for no limit. */
    long maxTime;
    /** Messages (fork): true to refuse hosts on this phone or the local network (for links other people send). */
    boolean publicOnly;
    android.net.Network net;

    /**
     * Creates a client w/ an empty cookie jar.
     */
    Http() {
    }

    /**
     * A parsed HTTP response.
     */
    static final class Rsp {
        int code;
        String why = "";
        final LinkedHashMap<String, List<String>> h = new LinkedHashMap<>();
        byte[] body = new byte[0];

        /**
         * Creates an empty response.
         */
        Rsp() {
        }

        /**
         * Gets the first value of a response header.
         * @param str the header name, any case
         * @return the value, or null when the header is absent
         */
        String hd(String str) {
            List<String> list = this.h.get(str.toLowerCase(Locale.US));
            if (list == null || list.isEmpty()) {
                return null;
            }
            return list.get(0);
        }

        /**
         * Gets every value of a response header.
         * @param str the header name, any case
         * @return the values, or an empty list when the header is absent
         */
        List<String> hds(String str) {
            List<String> list = this.h.get(str.toLowerCase(Locale.US));
            return list == null ? new ArrayList() : list;
        }

        /**
         * Decodes the body as UTF-8.
         * @return the body text
         */
        String text() {
            return new String(this.body, StandardCharsets.UTF_8);
        }

        /**
         * Formats the status line and headers.
         * @return the status line followed by a {@code name: value} line per header
         */
        String head() {
            StringBuilder sb = new StringBuilder();
            sb.append(this.code).append(' ').append(this.why).append('\n');
            for (Map.Entry<String, List<String>> entry : this.h.entrySet()) {
                Iterator<String> it = entry.getValue().iterator();
                while (it.hasNext()) {
                    sb.append(entry.getKey()).append(": ").append(it.next()).append('\n');
                }
            }
            return sb.toString();
        }
    }

    /**
     * A parsed http / https url.
     */
    static final class Url {
        String host;
        String path;
        int port;
        boolean tls;

        /**
         * Creates an empty url.
         */
        Url() {
        }
    }

    /**
     * Splits a url into scheme, host, port, and path.
     * @param str the url, http or https
     * @return the parsed url
     * @throws IOException when the scheme isn't http / https
     */
    static Url url(String str) throws IOException {
        String strSubstring;
        Url url = new Url();
        if (str.startsWith("https://")) {
            url.tls = true;
            strSubstring = str.substring(8);
        } else if (str.startsWith("http://")) {
            url.tls = false;
            strSubstring = str.substring(7);
        } else {
            throw new IOException("bad scheme: " + str);
        }
        int iIndexOf = strSubstring.indexOf(47);
        String strSubstring2 = iIndexOf < 0 ? strSubstring : strSubstring.substring(0, iIndexOf);
        url.path = iIndexOf < 0 ? "/" : strSubstring.substring(iIndexOf);
        int iIndexOf2 = strSubstring2.indexOf(58);
        if (iIndexOf2 < 0) {
            url.host = strSubstring2;
            url.port = url.tls ? 443 : 80;
        } else {
            url.host = strSubstring2.substring(0, iIndexOf2);
            url.port = Integer.parseInt(strSubstring2.substring(iIndexOf2 + 1));
        }
        return url;
    }

    /**
     * Url-encodes a string as UTF-8.
     * @param str the string, or null for an empty one
     * @return the encoded string
     */
    static String enc(String str) {
        if (str == null) {
            str = "";
        }
        try {
            return URLEncoder.encode(str, "UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Builds a form-urlencoded query string.
     * @param linkedHashMap the fields
     * @return the {@code key=value} pairs joined with {@code &}
     */
    static String qs(LinkedHashMap<String, String> linkedHashMap) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : linkedHashMap.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(enc(entry.getKey())).append('=').append(enc(entry.getValue()));
        }
        return sb.toString();
    }

    /**
     * Builds the headers for a protobuf call that identifies the app.
     * @param key  the API key, or null / empty for none
     * @param pkg  the package name
     * @param cert the signing cert sha1
     * @return the headers
     */
    static LinkedHashMap<String, String> gh(String key, String pkg, String cert) {
        LinkedHashMap<String, String> h4 = new LinkedHashMap<>();
        h4.put("Accept", "application/x-protobuf");
        if (key != null && !key.isEmpty()) {
            h4.put("X-Goog-Api-Key", key);
        }
        h4.put("X-Android-Package", pkg);
        h4.put("X-Android-Cert", cert);
        return h4;
    }

    /**
     * Sends a GET request.
     * @param str           the url
     * @param linkedHashMap the extra headers, or null
     * @return the response
     * @throws IOException when the connection / the read fails
     */
    Rsp get(String str, LinkedHashMap<String, String> linkedHashMap) throws IOException {
        return go("GET", str, linkedHashMap, null, null);
    }

    /**
     * Sends a POST request.
     * @param str           the url
     * @param linkedHashMap the extra headers, or null
     * @param bArr          the body
     * @param str2          the content type, or null
     * @return the response
     * @throws IOException when the connection / the read fails
     */
    Rsp post(String str, LinkedHashMap<String, String> linkedHashMap, byte[] bArr, String str2) throws IOException {
        return go("POST", str, linkedHashMap, bArr, str2);
    }

    private static final LinkedHashMap<String, InetAddress> DNS = new LinkedHashMap<>();

    /**
     * Resolves a host name, reusing the last known address when the lookup fails.
     * @param str the host name
     * @return the address
     * @throws IOException when the lookup fails and no earlier address exists
     */
    static InetAddress addr(String str) throws IOException {
        try {
            InetAddress inetAddress = InetAddress.getByName(str);
            synchronized (DNS) {
                DNS.put(str, inetAddress);
            }
            return inetAddress;
        } catch (UnknownHostException e) {
            InetAddress inetAddress2;
            synchronized (DNS) {
                inetAddress2 = DNS.get(str);
            }
            if (inetAddress2 == null) {
                throw e;
            }
            RcsClient.p("dns: " + str + " did not resolve, reusing the address from earlier");
            return inetAddress2;
        }
    }

    /**
     * Checks that a host did not resolve to a loopback address.
     * @param hs the host name from the url
     * @param ia the address the resolver gave
     * @throws IOException when a remote host resolves to loopback, which a DNS blocker does
     */
    static void lbk(String hs, InetAddress ia) throws IOException {
        if (!ia.isLoopbackAddress() || hs.equals("localhost") || hs.startsWith("127.") || hs.equals("::1")) {
            return;
        }
        throw new IOException("a DNS blocker is blocking registration: " + hs + " resolves to " + ia.getHostAddress());
    }

    /**
     * Messages (fork): refuses an address on this phone or a private network (loopback, link-local, private
     * ranges, carrier-grade NAT, IPv6 unique-local, multicast, unspecified). Checked on the address actually
     * connected to, so a host name can't switch to a local address after a check.
     * @param host the host name, for the error
     * @param ia   the address it resolved to
     * @throws IOException when the address isn't public
     */
    static void pub(String host, InetAddress ia) throws IOException {
        byte[] a = ia.getAddress();
        boolean local = ia.isLoopbackAddress() || ia.isLinkLocalAddress() || ia.isSiteLocalAddress()
                || ia.isAnyLocalAddress() || ia.isMulticastAddress();
        if (a.length == 4) local |= (a[0] & 0xff) == 100 && (a[1] & 0xc0) == 64 || (a[0] & 0xff) == 0;
        if (a.length == 16) local |= (a[0] & 0xfe) == 0xfc;
        if (local) throw new IOException(host + " is on this phone or a local network, not fetched");
    }

    /**
     * Messages (fork): a header name or value w/ its line breaks and other control characters turned into spaces.
     * @param s the text, or null
     * @return the text on one line, null for null (the request then says "null" as it always did)
     */
    static String oneLine(String s) {
        if (s == null) return null;
        StringBuilder out = null;
        for (int k = 0; k < s.length(); k++) {
            char ch = s.charAt(k);
            boolean bad = ch < ' ' && ch != '\t' || ch == 0x7f;
            if (bad && out == null) out = new StringBuilder(s.length()).append(s, 0, k);
            if (out != null) out.append(bad ? ' ' : ch);
        }
        return out == null ? s : out.toString();
    }

    /**
     * Sends a request and reads the response, storing any cookies it sets.
     * @param str           the method
     * @param str2          the url
     * @param linkedHashMap the extra headers, or null
     * @param bArr          the body, or null
     * @param str3          the content type, or null
     * @return the response
     * @throws IOException when the connection / the read fails
     */
    Rsp go(String str, String str2, LinkedHashMap<String, String> linkedHashMap, byte[] bArr, String str3) throws IOException {
        Url url = url(str2);
        // Messages (fork): the path goes into the request line as is, so it may not carry line breaks, spaces or
        // other control characters that could add lines to the request
        for (int k = 0; k < url.path.length(); k++) {
            char ch = url.path.charAt(k);
            if (ch <= ' ' || ch == 0x7f) throw new IOException("the url has a character that can't go in a request: " + str2);
        }
        if (!url.host.matches("[A-Za-z0-9.:\\[\\]-]+")) throw new IOException("the url has an invalid host: " + str2);
        Socket socket = null;
        try {
            if (this.net != null) {
                Socket raw = new Socket();
                this.net.bindSocket(raw);
                InetAddress ia = this.net.getByName(url.host);
                RcsClient.p("http: " + url.host + " over " + this.net + " at " + ia.getHostAddress());
                lbk(url.host, ia);
                if (this.publicOnly) pub(url.host, ia);
                raw.connect(new InetSocketAddress(ia, url.port), this.tmo);
                raw.setSoTimeout(this.tmo);
                socket = raw;
                if (url.tls) {
                    SSLSocket ss = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, url.host, url.port, true);
                    SSLParameters sp = ss.getSSLParameters();
                    sp.setServerNames(Collections.singletonList(new SNIHostName(url.host)));
                    sp.setEndpointIdentificationAlgorithm("HTTPS");
                    ss.setSSLParameters(sp);
                    ss.startHandshake();
                    socket = ss;
                }
            } else if (url.tls) {
                SSLSocket sSLSocket = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
                InetAddress ia = addr(url.host);
                lbk(url.host, ia);
                if (this.publicOnly) pub(url.host, ia);
                sSLSocket.connect(new InetSocketAddress(ia, url.port), this.tmo);
                sSLSocket.setSoTimeout(this.tmo);
                SSLParameters sp = sSLSocket.getSSLParameters();
                sp.setServerNames(Collections.singletonList(new SNIHostName(url.host)));
                sp.setEndpointIdentificationAlgorithm("HTTPS");
                sSLSocket.setSSLParameters(sp);
                sSLSocket.startHandshake();
                socket = sSLSocket;
            } else {
                socket = new Socket();
                InetAddress ia = addr(url.host);
                lbk(url.host, ia);
                if (this.publicOnly) pub(url.host, ia);
                socket.connect(new InetSocketAddress(ia, url.port), this.tmo);
                socket.setSoTimeout(this.tmo);
            }
            StringBuilder sb = new StringBuilder();
            sb.append(str).append(' ').append(url.path).append(" HTTP/1.1\r\n");
            sb.append("Host: ").append(url.host).append("\r\n");
            sb.append("Connection: close\r\n");
            if (linkedHashMap != null) {
                for (Map.Entry<String, String> entry : linkedHashMap.entrySet()) {
                    // Messages (fork): a line break in a header (e.g. from a shared file's name) could add lines to
                    // the request, so each header stays on its own line
                    sb.append(oneLine(entry.getKey())).append(": ").append(oneLine(entry.getValue())).append("\r\n");
                }
            }
            if (!this.jar.isEmpty() && (linkedHashMap == null || !linkedHashMap.containsKey("Cookie"))) {
                String cookies = ckh(url.host);
                if (!cookies.isEmpty()) sb.append("Cookie: ").append(cookies).append("\r\n");
            }
            if (bArr != null) {
                if (str3 != null) {
                    sb.append("Content-Type: ").append(str3).append("\r\n");
                }
                sb.append("Content-Length: ").append(bArr.length).append("\r\n");
            }
            sb.append("\r\n");
            OutputStream outputStream = socket.getOutputStream();
            outputStream.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            if (bArr != null) {
                outputStream.write(bArr);
            }
            outputStream.flush();
            InputStream in = socket.getInputStream();
            if (this.maxTime > 0) in = deadline(in, System.currentTimeMillis() + this.maxTime);
            Rsp rsp = read(in, this.maxBody);
            for (String strCookie : rsp.hds("set-cookie")) {
                int iSemi = strCookie.indexOf(59);
                if (iSemi >= 0) {
                    strCookie = strCookie.substring(0, iSemi);
                }
                int iEq = strCookie.indexOf(61);
                if (iEq > 0) {
                    this.jar.put(strCookie.substring(0, iEq).trim(), strCookie.substring(iEq + 1).trim());
                    this.cookieHost.put(strCookie.substring(0, iEq).trim(), url.host);
                }
            }
            return rsp;
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException e) {
                    RcsClient.p("socket close: " + String.valueOf(e));
                }
            }
        }
    }

    /**
     * Messages (fork): wraps a stream so reading from it fails once a deadline passes (a server that trickles a
     * response byte by byte can't hold the download open forever).
     * @param in  the stream
     * @param end the deadline, in ms since 1970
     * @return the wrapped stream
     */
    static InputStream deadline(InputStream in, long end) {
        return new java.io.FilterInputStream(in) {
            private void check() throws IOException {
                if (System.currentTimeMillis() > end) throw new IOException("the response took too long");
            }

            @Override
            public int read() throws IOException {
                check();
                return super.read();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                check();
                return super.read(b, off, len);
            }
        };
    }

    /**
     * Messages (fork): builds the {@code Cookie} header for one host: the cookies that host set, plus cookies put
     * in the jar by the app itself (no host).
     * @param host the request host
     * @return the cookies joined with {@code ; }, or empty
     */
    String ckh(String host) {
        StringBuilder sb = new StringBuilder();
        synchronized (this.jar) {
            for (Map.Entry<String, String> entry : this.jar.entrySet()) {
                String from = this.cookieHost.get(entry.getKey());
                if (from != null && !from.equalsIgnoreCase(host)) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(entry.getKey()).append('=').append(entry.getValue());
            }
        }
        return sb.toString();
    }

    /**
     * Builds the {@code Cookie} header value from the jar.
     * @return the cookies joined with {@code ; }
     */
    String ckh() {
        StringBuilder sb = new StringBuilder();
        synchronized (this.jar) {
            for (Map.Entry<String, String> entry : this.jar.entrySet()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(entry.getKey()).append('=').append(entry.getValue());
            }
        }
        return sb.toString();
    }

    /**
     * Reads an HTTP response.
     * @param inputStream the stream
     * @return the response
     * @throws IOException when the status line is missing / invalid / the body can't be read
     */
    static Rsp read(InputStream inputStream) throws IOException {
        return read(inputStream, 0);
    }

    /**
     * Messages (fork): reads an HTTP response, refusing a body (or a header line) over a size limit before it's
     * held in memory.
     * @param inputStream the stream
     * @param max         the largest body in bytes, or 0 for no limit
     * @return the response
     * @throws IOException when the response is invalid or too big
     */
    static Rsp read(InputStream inputStream, long max) throws IOException {
        Rsp rsp = new Rsp();
        String strLine = line(inputStream, max);
        if (strLine == null) {
            throw new IOException("no response line");
        }
        int iIndexOf = strLine.indexOf(32);
        int iIndexOf2 = iIndexOf < 0 ? -1 : strLine.indexOf(32, iIndexOf + 1);
        if (iIndexOf < 0) {
            throw new IOException("bad response line: " + strLine);
        }
        rsp.code = Integer.parseInt(strLine.substring(iIndexOf + 1, iIndexOf2 < 0 ? strLine.length() : iIndexOf2).trim());
        rsp.why = iIndexOf2 < 0 ? "" : strLine.substring(iIndexOf2 + 1).trim();
        int headers = 0;
        while (true) {
            String strLine2 = line(inputStream, max);
            if (max > 0 && ++headers > 200) throw new IOException("response has too many header lines");
            if (strLine2 == null || strLine2.isEmpty()) {
                break;
            }
            int iIndexOf3 = strLine2.indexOf(58);
            if (iIndexOf3 >= 0) {
                String lowerCase = strLine2.substring(0, iIndexOf3).trim().toLowerCase(Locale.US);
                String strTrim = strLine2.substring(iIndexOf3 + 1).trim();
                List<String> arrayList = rsp.h.get(lowerCase);
                if (arrayList == null) {
                    arrayList = new ArrayList<>();
                    rsp.h.put(lowerCase, arrayList);
                }
                arrayList.add(strTrim);
            }
        }
        String strHd = rsp.hd("transfer-encoding");
        if (strHd != null && strHd.toLowerCase(Locale.US).contains("chunked")) {
            rsp.body = chunk(inputStream, max);
            return rsp;
        }
        String strHd2 = rsp.hd("content-length");
        if (strHd2 != null) {
            long length;
            try {
                length = Long.parseLong(strHd2.trim());
            } catch (NumberFormatException ex) {
                throw new IOException("bad content-length: " + strHd2, ex);
            }
            if (length < 0 || length > Integer.MAX_VALUE - 8 || max > 0 && length > max) {
                throw new IOException("response is " + length + " bytes, over the limit");
            }
            rsp.body = exact(inputStream, (int) length);
            return rsp;
        }
        rsp.body = rest(inputStream, max);
        return rsp;
    }

    /**
     * Reads a line, w/o the line end.
     * @param inputStream the stream
     * @return the line, or null at the end of the stream
     * @throws IOException when the read fails
     */
    static String line(InputStream inputStream) throws IOException {
        return line(inputStream, 0);
    }

    /**
     * Messages (fork): reads a line, w/o the line end, refusing one over 16 KB when a size limit is on.
     * @param inputStream the stream
     * @param max         the body limit (any value over 0 turns the line limit on), or 0
     * @return the line, or null at the end of the stream
     * @throws IOException when the read fails or the line is too long
     */
    static String line(InputStream inputStream, long max) throws IOException {
        int i;
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        while (true) {
            i = inputStream.read();
            if (i == -1 || i == 10) {
                break;
            }
            if (i != 13) {
                byteArrayOutputStream.write(i);
                if (max > 0 && byteArrayOutputStream.size() > 16384) throw new IOException("response header line is too long");
            }
        }
        if (i == -1 && byteArrayOutputStream.size() == 0) {
            return null;
        }
        return new String(byteArrayOutputStream.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Reads an exact number of bytes.
     * @param inputStream the stream
     * @param i           the byte count
     * @return the bytes
     * @throws IOException when the stream ends early
     */
    static byte[] exact(InputStream inputStream, int i) throws IOException {
        byte[] bArr = new byte[i];
        int i2 = 0;
        while (i2 < i) {
            int i3 = inputStream.read(bArr, i2, i - i2);
            if (i3 < 0) {
                throw new IOException("short body, wanted " + i + " got " + i2);
            }
            i2 += i3;
        }
        return bArr;
    }

    /**
     * Reads a stream to its end.
     * @param inputStream the stream
     * @return the bytes
     * @throws IOException when the read fails
     */
    static byte[] rest(InputStream inputStream) throws IOException {
        return rest(inputStream, 0);
    }

    /**
     * Messages (fork): reads a stream to its end, stopping once it passes a size limit.
     * @param inputStream the stream
     * @param max         the largest body in bytes, or 0 for no limit
     * @return the bytes
     * @throws IOException when the read fails or the body is too big
     */
    static byte[] rest(InputStream inputStream, long max) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[8192];
        while (true) {
            int i = inputStream.read(bArr);
            if (i <= 0) {
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, i);
            if (max > 0 && byteArrayOutputStream.size() > max) throw new IOException("response is over the " + max + " byte limit");
        }
    }

    /**
     * Reads a chunked body.
     * @param inputStream the stream
     * @return the joined chunks
     * @throws IOException when the read fails / a chunk size is invalid
     */
    static byte[] chunk(InputStream inputStream) throws IOException {
        return chunk(inputStream, 0);
    }

    /**
     * Messages (fork): reads a chunked body, refusing a chunk that would take it over a size limit.
     * @param inputStream the stream
     * @param max         the largest body in bytes, or 0 for no limit
     * @return the joined chunks
     * @throws IOException when the read fails, a chunk size is invalid, or the body is too big
     */
    static byte[] chunk(InputStream inputStream, long max) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        while (true) {
            String strLine = line(inputStream, max);
            if (strLine == null) {
                break;
            }
            int iIndexOf = strLine.indexOf(59);
            if (iIndexOf >= 0) {
                strLine = strLine.substring(0, iIndexOf);
            }
            String strTrim = strLine.trim();
            if (!strTrim.isEmpty()) {
                long size;
                try {
                    size = Long.parseLong(strTrim, 16);
                } catch (NumberFormatException ex) {
                    throw new IOException("bad chunk size: " + strTrim, ex);
                }
                if (size == 0) {
                    break;
                }
                // Messages (fork): check the size before taking memory for it
                if (size < 0 || size > Integer.MAX_VALUE - 8 || max > 0 && byteArrayOutputStream.size() + size > max) {
                    throw new IOException("response chunk of " + size + " bytes is over the limit");
                }
                byteArrayOutputStream.write(exact(inputStream, (int) size));
                line(inputStream, max);
            }
        }
        return byteArrayOutputStream.toByteArray();
    }

    /**
     * A multipart/form-data body builder.
     */
    static final class Mp {
        final String bnd = "----" + String.valueOf(UUID.randomUUID());
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        /**
         * Creates a builder w/ a random boundary.
         */
        Mp() {
        }

        /**
         * Adds a text field.
         * @param str  the field name
         * @param str2 the value
         */
        void add(String str, String str2) {
            try {
                this.out.write(("--" + this.bnd + "\r\nContent-Disposition: form-data; name=\"" + str + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                this.out.write(str2.getBytes(StandardCharsets.UTF_8));
                this.out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        /**
         * Closes the body w/ the end boundary.
         * @return the body
         */
        byte[] fin() {
            try {
                this.out.write(("--" + this.bnd + "--\r\n").getBytes(StandardCharsets.UTF_8));
                return this.out.toByteArray();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        /**
         * Gets the content type w/ the boundary.
         * @return the content type
         */
        String ct() {
            return "multipart/form-data; boundary=" + this.bnd;
        }
    }
}
