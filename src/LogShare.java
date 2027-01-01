// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
package dev.oddbyte.jivingjibe;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Messages (fork): "Share RCS log". Writes the app's own RCS log and the Advanced info text with private
 * data removed, so it can be posted for debugging. Best effort: the user should still read it first.
 * Removed: message text and SIP/MSRP/SMS bodies, auth/cookie/security headers, tokens and other long
 * random strings, phone numbers, IMSI/IMEI/ICCID, user parts of SIP/tel/mail addresses, IP addresses,
 * and the values of key=value pairs with a sensitive name.
 */
final class LogShare {
    /** The newest part of the log that goes in, in bytes, so a share stays small. */
    static final int KEEP = 3 << 20;

    private LogShare() {
    }

    private static final Pattern HDR = Pattern.compile(
            "^(\\s*)((?:proxy-)?authorization|www-authenticate|proxy-authenticate|authentication-info|cookie|set-cookie"
                    + "|security-(?:client|server|verify)|p-associated-uri|p-asserted-identity|p-preferred-identity"
                    + "|x-goog-[a-z-]*|x-[a-z-]*token[a-z-]*|x-[a-z-]*key|feature-caps)\\s*:.*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern KV = Pattern.compile(
            "(?i)\\b([a-z0-9_.-]*(?:token|passw(?:or)?d|pwd|secret|nonce|cnonce|response|opaque|apikey|api_key|key"
                    + "|imsi|imei|iccid|msisdn|otp|cookie|auth|sid|session|signature|challenge|seed|private_user_identity"
                    + "|public_user_identity|username|user_name|realm_user|identity)[a-z0-9_.-]*)"
                    + "(\\s*[=:]\\s*)(\"[^\"]*\"|'[^']*'|[^\\s,;&<>\"]+)");
    private static final Pattern PARM = Pattern.compile(
            "(?i)(<parm\\s+name=\"([^\"]*)\"\\s+value=\")([^\"]*)(\")");
    private static final Pattern TEL = Pattern.compile(
            "\\+?\\d{1,3}[ .-]?\\(?\\d{3}\\)?[ .-]?\\d{3}[ .-]?\\d{4}\\b|\\+?\\d{7,}");
    private static final Pattern USER = Pattern.compile("(?i)\\b(sip:|sips:|tel:|mailto:)?([a-z0-9._%+-]+)@([a-z0-9.-]+)");
    private static final Pattern TELURI = Pattern.compile("(?i)\\btel:([^;>\\s]+)");
    private static final Pattern LONG = Pattern.compile("[A-Za-z0-9+/_=-]{20,}|[A-Za-z0-9+/_-]{16,}={1,2}");
    private static final Pattern IP4 = Pattern.compile("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b");
    private static final Pattern IP6 = Pattern.compile("(?i)\\b(?:[0-9a-f]{1,4}:){3,7}[0-9a-f]{0,4}(?::[0-9a-f]{0,4})*\\b");
    private static final Pattern TEXT = Pattern.compile("(?i)^(\\s*(?:\\S+\\s+)?)(text|body|preview|draft|subject|caption)"
            + "(\\s*[:=]\\s*)(.+)$");
    /** Messages (fork): any body / text style word anywhere in a line, w/ a value after it. */
    private static final Pattern CONT = Pattern.compile("(?i)\\b(sms_deliver body|body|text|preview|draft|subject|caption"
            + "|snippet|message text|msg text)\"?(\\s*[:=]\\s*\"?|\\s+)(\\S.*)$");
    private static final String[] SAFE_PARM = {"version", "validity", "enabled", "max", "timer", "interval", "type",
            "mode", "transport", "port", "capabilit", "policy", "size", "rcs_state", "provisioning", "auth_method"};

    /**
     * Writes the redacted log into a document the user picked, off the main thread.
     * @param m the activity, for the result notice
     * @param u the picked document
     */
    static void save(Main m, android.net.Uri u) {
        Context ap = m.getApplicationContext();
        new Thread(() -> {
            String msg;
            try (OutputStream os = ap.getContentResolver().openOutputStream(u)) {
                if (os == null) throw new IOException("no stream for " + u);
                write(ap, os);
                msg = "RCS log saved. Open it and check it before you share it.";
            } catch (IOException | RuntimeException ex) {
                msg = "error writing the RCS log: " + ex;
            }
            String fm = msg;
            m.runOnUiThread(() -> {
                if (!m.isDestroyed()) m.notice(fm);
            });
        }, "logshare").start();
    }

    /** The picker intent for {@link #save}. */
    static android.content.Intent pick() {
        return new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TITLE, "messages-rcs-log-" + System.currentTimeMillis() / 1000L + ".txt");
    }

    /**
     * Writes the redacted Advanced info and log.
     * @param cx any context
     * @param os the target, which this closes
     * @throws IOException when the log can't be read / the write fails
     */
    static void write(Context cx, OutputStream os) throws IOException {
        Context ap = cx.getApplicationContext();
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        Info.LOG.copy(raw);
        byte[] b = raw.toByteArray();
        int n = 0;
        for (byte x : b) if (x != 0) b[n++] = x;
        int from = Math.max(0, n - KEEP);
        while (from > 0 && from < n && b[from - 1] != '\n') from++;
        String log = new String(b, from, n - from, StandardCharsets.UTF_8);
        String inf;
        try {
            inf = Info.text(ap);
        } catch (RuntimeException ex) {
            inf = "advanced info failed: " + ex;
        }
        try (OutputStream o = os) {
            StringBuilder sb = new StringBuilder();
            sb.append("Messages RCS log, private data removed (best effort, read it before sharing)\n");
            sb.append("version ").append(Info.ver(ap)).append(", ").append(android.os.Build.VERSION.RELEASE)
                    .append(" sdk ").append(android.os.Build.VERSION.SDK_INT).append('\n');
            if (from > 0) sb.append("(only the newest ").append(KEEP >> 20).append(" MB of the log)\n");
            sb.append("\n=== advanced info ===\n").append(redact(inf)).append("\n=== log ===\n").append(redact(log));
            o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Messages (fork): reads a ring log as text, w/o the zero fill, newest {@link #KEEP} bytes.
     * @param lg the log
     * @return the text
     * @throws IOException when the log can't be read
     */
    static String text(Info.Ring lg) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        lg.copy(raw);
        byte[] b = raw.toByteArray();
        int n = 0;
        for (byte x : b) if (x != 0) b[n++] = x;
        int from = Math.max(0, n - KEEP);
        while (from > 0 && from < n && b[from - 1] != '\n') from++;
        return new String(b, from, n - from, StandardCharsets.UTF_8);
    }


    /**
     * Messages (fork): Matcher.replaceAll(Function) without it (that method is Android 14+, so sharing the log or a
     * bug report crashed on Android 11 to 13). Same result: each match is replaced by what the function gives,
     * read as a replacement string.
     * @param m the matcher over the text
     * @param f the replacement for one match
     * @return the text w/ every match replaced
     */
    private static String replaceEach(Matcher m, java.util.function.Function<java.util.regex.MatchResult, String> f) {
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, f.apply(m));
        m.appendTail(out);
        return out.toString();
    }
    /**
     * Removes private data from log text.
     * @param s the text
     * @return the redacted text
     */
    static String redact(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean blk = false, body = false, quiet = false, cont = false;
        int skipped = 0;
        for (String ln : s.split("\n", -1)) {
            String t = strip(ln);
            if (t.startsWith("--- ") && t.endsWith(" ---")) {
                if (skipped > 0) out.append("  [").append(skipped).append(" body lines removed]\n");
                skipped = 0;
                String h = t.toLowerCase(java.util.Locale.ROOT);
                blk = true;
                body = false;
                quiet = h.contains("sms body") || h.contains("otp") || h.contains("verified number")
                        || h.contains("token") || h.contains("auth") || h.contains("hex");
                out.append(ln).append('\n');
                continue;
            }
            boolean ind = t.startsWith("  ") || t.trim().isEmpty();
            if (blk && !ind) {
                if (skipped > 0) out.append("  [").append(skipped).append(" body lines removed]\n");
                skipped = 0;
                blk = false;
                body = false;
                quiet = false;
            }
            if (blk && quiet) {
                skipped++;
                continue;
            }
            if (blk && !body && t.trim().isEmpty()) {
                body = true;
                out.append(ln).append('\n');
                continue;
            }
            if (blk && body) {
                String tr = t.trim();
                boolean mime = tr.regionMatches(true, 0, "content-type:", 0, 13) || tr.startsWith("--")
                        || tr.regionMatches(true, 0, "content-", 0, 8) || tr.startsWith("<?xml")
                        || tr.startsWith("<") && !tr.startsWith("<parm") || tr.isEmpty();
                if (!mime && !tr.startsWith("<parm")) {
                    skipped++;
                    continue;
                }
            }
            // Messages (fork): a multi-line message text runs on in lines w/o a time prefix; drop those too
            boolean pre = !t.equals(ln);
            if (cont && !pre) {
                skipped++;
                continue;
            }
            if (pre) {
                if (skipped > 0 && !blk) out.append("  [").append(skipped).append(" body lines removed]\n");
                if (!blk) skipped = 0;
                cont = false;
            }
            String rl = line(ln);
            if (!rl.equals(ln) && CONT.matcher(ln).find()) cont = true;
            out.append(rl).append('\n');
        }
        if (skipped > 0) out.append("  [").append(skipped).append(" body lines removed]\n");
        return out.toString();
    }

    private static final Pattern PREF = Pattern.compile(
            "(?i)^(\\s*[A-Za-z0-9_.]*(?:serial|imei|imsi|iccid|meid|msisdn|tok|token|cookie|_ck|prv|pub|chain|inst|secret|key|nonce|android_id|gsf|aid|iid)[A-Za-z0-9_.]*(?::\\S+)?)(\\s+)(\\S.*)$");

    /** Drops the time and pid prefix so the block markers can be found; the full line is still written. */
    private static String strip(String ln) {
        int a = ln.indexOf(' ');
        if (a < 0 || a < 10 || !Character.isDigit(ln.charAt(0))) return ln;
        int b = ln.indexOf(' ', a + 1);
        return b < 0 ? "" : ln.substring(b + 1);
    }

    /** Redacts one line. */
    private static String line(String ln) {
        Matcher pf = PREF.matcher(ln);
        if (pf.matches()) return tel(pf.group(1)) + pf.group(2) + "[removed]";
        Matcher h = HDR.matcher(strip(ln));
        if (h.matches()) {
            int c = ln.indexOf(':', ln.length() - strip(ln).length());
            return ln.substring(0, c + 1) + " [removed]";
        }
        Matcher ct = CONT.matcher(ln);
        if (ct.find() && !ln.contains("grpc-status") && !ct.group(3).matches("\\d+ (chars|bytes)\\b.*")) {
            return line(ln.substring(0, ct.start(3))) + "[" + ct.group(3).length() + " chars removed]";
        }
        Matcher tx = TEXT.matcher(strip(ln));
        if (tx.matches() && !strip(ln).contains("grpc-status") && tx.group(4).length() > 0) {
            String pre = ln.substring(0, ln.length() - strip(ln).length());
            return pre + tx.group(1) + tx.group(2) + tx.group(3) + "[" + tx.group(4).length() + " chars removed]";
        }
        String s = ln;
        s = parms(s);
        s = replaceEach(KV.matcher(s), m -> Matcher.quoteReplacement(m.group(1) + m.group(2) + "[removed]"));
        s = TELURI.matcher(s).replaceAll("tel:[number]");
        s = replaceEach(USER.matcher(s), m -> Matcher.quoteReplacement((m.group(1) == null ? "" : m.group(1))
                + mask(m.group(2)) + "@" + m.group(3)));
        s = replaceEach(LONG.matcher(s), m -> {
            String v = m.group();
            boolean dg = false, al = false;
            for (int k = 0; k < v.length(); k++) {
                char c = v.charAt(k);
                if (Character.isDigit(c)) dg = true;
                else if (Character.isLetter(c)) al = true;
            }
            return dg && al ? Matcher.quoteReplacement("[" + v.length() + " chars removed]") : Matcher.quoteReplacement(v);
        });
        s = IP6.matcher(s).replaceAll("[ipv6]");
        s = replaceEach(IP4.matcher(s), m -> {
            int a = Integer.parseInt(m.group(1));
            boolean lan = a == 10 || a == 127 || a == 192 && "168".equals(m.group(2))
                    || a == 172 && Integer.parseInt(m.group(2)) >= 16 && Integer.parseInt(m.group(2)) < 32;
            return lan ? Matcher.quoteReplacement(m.group()) : m.group(1) + "." + m.group(2) + ".x.x";
        });
        return tel(s);
    }

    /** Masks phone numbers and long ids. */
    private static String tel(String s) {
        return replaceEach(TEL.matcher(s), m -> {
            String v = m.group();
            int dg = 0;
            for (int k = 0; k < v.length(); k++) if (Character.isDigit(v.charAt(k))) dg++;
            if (dg < 7 || looksLikeTime(v)) return Matcher.quoteReplacement(v);
            String d = v.replaceAll("\\D", "");
            if (d.length() >= 14) return "[id removed]";
            return "[number .." + d.substring(d.length() - 2) + "]";
        });
    }

    /** Masks the values of carrier config parameters, except plainly technical ones. */
    private static String parms(String s) {
        return replaceEach(PARM.matcher(s), m -> {
            String nm = m.group(2).toLowerCase(java.util.Locale.ROOT);
            for (String ok : SAFE_PARM) {
                if (nm.contains(ok) && !nm.contains("user") && !nm.contains("token") && !nm.contains("pass")) {
                    return Matcher.quoteReplacement(m.group());
                }
            }
            return Matcher.quoteReplacement(m.group(1) + "[removed]" + m.group(4));
        });
    }

    private static boolean looksLikeTime(String v) {
        return v.matches("\\d{4}-\\d{2}-\\d{2}.*") || v.matches("\\d{1,2}:\\d{2}.*");
    }

    private static String mask(String user) {
        if (user.isEmpty()) return user;
        return user.matches("\\+?\\d[\\d-]*") ? "[number]" : "[user]";
    }
}
