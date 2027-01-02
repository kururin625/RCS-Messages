// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/**
 * Talks to the Tachygram RCS backend (registration, key delivery, and messaging calls).
 */
final class Tgm {
    static final String APP = "RCS";
    static final String BAP = "Bugle";
    static String RAP = BAP;
    static String RIP = BAP;
    static final String VN = "messages.android_20261013_00_rc00.phone_dynamic";
    static final String KDS = "google.internal.communications.mls.KeyDelivery";
    static final String KDSC = "google.internal.communications.mls.KdsCertificate";
    static final String KDSH = "prod-rcs-us-keydelivery-pa.googleapis.com";
    static final String MLS = "google.internal.communications.instantmessaging.v1.Mls";
    static final String MSG = "google.internal.communications.instantmessaging.v1.Messaging";
    static final int GROUP = 2;
    static final int PHONE = 1;
    static final String PKG = "com.google.android.apps.messaging";
    static final String ACERT = "0980A12BE993528C19107BC21AD811478C63CEFC";
    static final String GRP = "google.internal.communications.instantmessaging.v1.Group";
    static final String RNS = "urn:rcs:message:reactions:";
    static final String REG = "google.internal.communications.instantmessaging.v1.Registration";
    static final String SND = "357317899610";
    static final String FTT = "application/vnd.gsma.rcs-ft-http+xml";
    static final String UAG = "Bugle/325565063 (CRONET)";

    private final Http h = new Http();
    private final String host;
    private final String msis;
    private String dgr = "";
    private String fcm = "";
    private String iid = "";
    private String key = "";
    private String lang = "";
    private byte[] idk;
    private String abr = "";
    private String spt = "";
    private String tok;
    private String mid = "";

    /**
     * Gets the line this client works for.
     * @return the number in E.164, or an empty string
     */
    String msis() {
        return this.msis;
    }

    /**
     * Reads the client message id of the last message entry this client built.
     * destWrap writes it as entry field 1, and a receipt names it in payload field 104
     * field 2 field 1, so the caller needs it to tie the receipt to the row it stored.
     * @return the id, or an empty string before this client builds a message body
     */
    String mid() {
        return this.mid;
    }

    /**
     * Builds a client for a line.
     * @param h4 the host (a port is dropped)
     * @param t4 the RCS auth token, or null
     * @param m4 the line in E.164, or null
     */
    Tgm(String h4, String t4, String m4) {
        this(h4, t4, m4, false);
    }

    /**
     * A KDS client uses a separate line and never changes the registration client's line.
     * @param h4 the host (a port is dropped)
     * @param t4 the RCS auth token, or null
     * @param m4 the line in E.164, or null
     * @param kd true for a KDS client
     */
    Tgm(String h4, String t4, String m4, boolean kd) {
        this.host = bare(h4);
        this.tok = t4 == null ? "" : t4;
        this.msis = m4 == null ? "" : m4;
        if (!kd) {
            MS = this.msis;
        }
    }

    /**
     * Drops the port from a host.
     * @param u4 the host, may carry a port
     * @return the host, or an empty string when {@code u4} is null
     */
    static String bare(String u4) {
        if (u4 == null) {
            return "";
        }
        int k4 = u4.indexOf(58);
        return k4 < 0 ? u4 : u4.substring(0, k4);
    }

    /**
     * Sets the dg result for the device info.
     * @param s4 the value, or null for none
     * @return this client
     */
    Tgm dg(String s4) {
        this.dgr = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the FCM token.
     * @param s4 the token, or null for none
     * @return this client
     */
    Tgm fcm(String s4) {
        this.fcm = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the RCS auth token that Bugle carries in Register field 26.
     * Bugle reads it from the ACS configuration key XGOOGLE/ReducedFraming/AuthToken and wraps
     * it in Lgqpv with enum 1. A registration made without it answers NEEDS_RCS_REPROVISION on
     * every later RegisterRefresh.
     * @param s4 the token from the live configuration, null for none
     * @return this client
     */
    Tgm rtk(String s4) {
        this.tok = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the signed-in session token the refresh header carries in field 6.
     * @param b4 the token bytes, null for none
     * @return this client
     */
    Tgm rht(byte[] b4) {
        this.rht = b4;
        return this;
    }

    /**
     * Sets the instance id.
     * @param s4 the id, or null for none
     * @return this client
     */
    Tgm inst(String s4) {
        this.iid = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the identity key bytes for the device info.
     * @param b4 the key bytes, or null for none
     * @return this client
     */
    Tgm idk(byte[] b4) {
        this.idk = b4;
        return this;
    }

    /**
     * Sets the bearer token for the Authorization header.
     * @param s4 the token, or null for none
     * @return this client
     */
    Tgm abr(String s4) {
        this.abr = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the X-Goog-Spatula header value.
     * @param s4 the value, or null for none
     * @return this client
     */
    Tgm spt(String s4) {
        this.spt = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the API key.
     * @param s4 the key, or null for none
     * @return this client
     */
    Tgm apik(String s4) {
        this.key = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Sets the language tag for the device info and Accept-Language.
     * @param s4 the tag, or null for none
     * @return this client
     */
    Tgm lng(String s4) {
        this.lang = s4 == null ? "" : s4;
        return this;
    }

    /**
     * Builds the Id of the local line (phone number type).
     * @return the serialized Id
     */
    byte[] id() {
        Pbw p4 = new Pbw();
        p4.num(1, PHONE);
        p4.str(2, this.msis);
        p4.str(3, RIP);
        return p4.out();
    }

    /**
     * Builds the request header for a Register call.
     * @param rid the request id
     * @return the serialized header
     */
    byte[] hdr(String rid) {
        Pbw p4 = new Pbw();
        p4.str(1, rid);
        p4.str(3, RAP);
        p4.raw(7, ver());
        return p4.out();
    }

    /**
     * Builds the client version message.
     * @return the serialized message
     */
    static byte[] ver() {
        Pbw p4 = new Pbw();
        p4.num(3, 20261013L);
        p4.num(7, 4L);
        p4.num(9, 1L);
        p4.str(10, VN);
        return p4.out();
    }

    /**
     * Builds the device info message.
     * @return the serialized message
     */
    byte[] dev() {
        Pbw p4 = new Pbw();
        if (!this.fcm.isEmpty()) {
            p4.str(3, this.fcm);
        }
        if (this.idk != null && this.idk.length > 0) {
            Pbw z4 = new Pbw();
            z4.num(1, 1L);
            z4.raw(2, this.idk);
            p4.raw(6, z4.out());
        }
        if (!this.dgr.isEmpty()) {
            p4.str(7, this.dgr);
        }
        if (!this.lang.isEmpty()) {
            p4.str(8, this.lang);
        }
        Pbw c4 = new Pbw();
        for (long v4 : new long[]{15L, 17L, 6L}) {
            c4.num(1, v4);
        }
        p4.raw(16, c4.out());
        if (!this.fcm.isEmpty()) {
            Pbw a4 = new Pbw();
            a4.str(1, this.fcm);
            a4.str(2, SND);
            Pbw o4 = new Pbw();
            o4.num(1, 1L);
            o4.raw(100, a4.out());
            p4.raw(23, o4.out());
        }
        Pbw t4 = new Pbw();
        t4.num(1, 5L);
        p4.raw(30, t4.out());
        p4.raw(31, new byte[0]);
        if (!this.iid.isEmpty()) {
            p4.str(34, this.iid);
        }
        return p4.out();
    }

    static final LinkedHashMap<String, String> ST = new LinkedHashMap<>();
    static int SEQ;
    static String MS = "";
    static boolean FTON = true;
    static int WIRE;
    static boolean ANY;
    static boolean GRPC = true;
    static boolean HID;
    static long RID;

    /**
     * Builds the settings key for one registration value on the current line.
     * A Register binds a registration to the msisdn in Lgqvh field 2, so a phone with two
     * active SIMs needs one stored registration per line.
     * A registration also belongs to one app scope, so a Register under app RCS keeps a separate
     * registration values and leaves the Bugle scope untouched. Just the reg_ keys split that
     * way, because the Constellation token and the key chain belong to the line, not the scope.
     * @param b4 the base key name
     * @return the base key, then a colon and the msisdn when one is known, then a colon and the
     *         app name for a reg_ key outside the Bugle scope
     */
    static String ck(String b4) {
        return ck(b4, MS, RAP);
    }

    /**
     * Builds a cache key from an explicit line and app scope.
     * @param b4 the base key name
     * @param ms the line in E.164, may be empty
     * @param ap the app scope
     * @return the key
     */
    static String ck(String b4, String ms, String ap) {
        String k4 = ms.isEmpty() ? b4 : b4 + ":" + ms;
        return BAP.equals(ap) || !b4.startsWith("reg_") ? k4 : k4 + ":" + ap;
    }

    /**
     * Reads the registration id of the current line and app scope.
     * @param cx any context
     * @return the stored id, or zero when no Register stored one
     */
    static long crid(android.content.Context cx) {
        return cx.getSharedPreferences("rcsc", 0).getLong(ck("reg_id"), 0L);
    }

    /**
     * Reads the cached registration token of the current line and app scope.
     * @param cx any context
     * @return the token bytes, or null when no token is stored or the stored one expires within
     *         ten minutes, which also logs the key it read
     */
    static byte[] ctok(android.content.Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences("rcsc", 0);
        String b = sp.getString(ck("reg_tok"), "");
        long xp = sp.getLong(ck("reg_exp"), 0L);
        long now = System.currentTimeMillis() / 1000L;
        if (b.isEmpty() || (!ANY && xp - 600L <= now)) {
            RcsClient.p("regcache: no usable token at " + ck("reg_tok") + ", expiry " + xp
                    + " now " + now);
            return null;
        }
        ATS = sp.getLong(ck("reg_ats"), 0L);
        RcsClient.p("regcache: reusing registration " + sp.getLong(ck("reg_id"), 0L)
                + ", token expires in " + (xp - now) + "s, issued at " + ATS);
        return android.util.Base64.decode(b, android.util.Base64.NO_WRAP);
    }

    /**
     * Stores one registration for the current line and app scope.
     * @param cx any context
     * @param id the registration id the server returned
     * @param tok the credential bytes
     * @param xp the expiry, in seconds since the epoch
     * @param ats the issue time the attestation used
     */
    static void stok(android.content.Context cx, long id, byte[] tok, long xp, long ats) {
        cx.getSharedPreferences("rcsc", 0).edit()
                .putLong(ck("reg_id"), id)
                .putString(ck("reg_tok"), android.util.Base64.encodeToString(tok, android.util.Base64.NO_WRAP))
                .putLong(ck("reg_exp"), xp)
                .putLong(ck("reg_ats"), ats)
                .commit();
        ATS = ats;
        RcsClient.p("regcache: stored registration " + Long.toUnsignedString(id) + " at " + ck("reg_tok") + ", token "
                + tok.length + " bytes, expiry " + xp);
    }

    /**
     * Stores or drops the unverified token of a Register answer for the current line and scope.
     * Bugle keeps it in Ldgak field 8 until Verify ends, and Verify is the sole reader.
     * @param cx any context
     * @param tok the token bytes, or null to drop the stored one
     */
    static void spend(android.content.Context cx, byte[] tok) {
        android.content.SharedPreferences.Editor e4 = cx.getSharedPreferences("rcsc", 0).edit();
        if (tok == null) {
            e4.remove(ck("reg_pend"));
        } else {
            e4.putString(ck("reg_pend"), Base64.encodeToString(tok, Base64.NO_WRAP));
        }
        e4.commit();
        RcsClient.p("regcache: " + (tok == null ? "dropped the pending token at "
                : "stored a pending token of " + tok.length + " bytes at ") + ck("reg_pend"));
    }

    /**
     * Reads the unverified token that waits for Verify on the current line and scope.
     * @param cx any context
     * @return the token bytes, or null when no Register waits for a code
     */
    static byte[] ptk(android.content.Context cx) {
        String b4 = cx.getSharedPreferences("rcsc", 0).getString(ck("reg_pend"), "");
        return b4.isEmpty() ? null : Base64.decode(b4, Base64.NO_WRAP);
    }

    /**
     * Reads the verified flag of a Register answer.
     * Bugle reads Lgqsf field 2 at bs6/dfna.smali and waits for a code when it is false.
     * @param bd the unframed Register answer
     * @return true when field 2 holds a nonzero varint
     * @throws IOException when the body does not decode
     */
    static boolean rver(byte[] bd) throws IOException {
        Pbr r4 = new Pbr(bd);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 2 && r4.wt == 0) {
                return r4.vi() != 0;
            }
            r4.skip();
        }
        return false;
    }

    /**
     * Stores the registration id a registration response carries.
     * Bugle keeps one id per line in Ldgak.c and uses it as the KDS certificate common name.
     * bs6/dfok.smali method t writes it with Lgjzg.D(), a UTF-8 decode. Its callers pass the
     * Register response field 13 (bs6/dfna.smali:109) and the RegisterRefresh response field 8.
     * So this reads field 8 first, then field 13. A body with neither keeps the stored id.
     * @param cx any context
     * @param b4 the unframed response body
     * @throws IOException when the body does not decode
     */
    static void sinst(android.content.Context cx, byte[] b4) throws IOException {
        byte[] v4 = fld(b4, 8);
        if (v4 == null || v4.length == 0) v4 = fld(b4, 13);
        if (v4 == null || v4.length == 0) {
            RcsClient.p("regcache: this body carries no registration id in field 8 or field 13");
            return;
        }
        String s4 = new String(v4, StandardCharsets.UTF_8);
        cx.getSharedPreferences("rcsc", 0).edit().putString(ck("inst"), s4)
                .putString(ck("reg_inst"), s4).commit();
        RcsClient.p("regcache: stored registration id " + s4);
    }

    /**
     * Reads the stored instance id for the current line.
     * @param cx any context
     * @return the instance id, or an empty string when none is stored
     */
    static String ginst(android.content.Context cx) {
        return Cid.nz(cx.getSharedPreferences("rcsc", 0).getString(ck("inst"), ""));
    }

    static long ATS;

    /**
     * Reads the auth time from a Register or Verify response.
     * The live Register response wraps field 8 in a submessage that holds another field 8,
     * so this reads the varint at either depth.
     * @param body the unframed response bytes
     * @return the auth time in epoch milliseconds, or 0 when the field is absent
     * @throws IOException when the bytes do not parse as a protobuf
     */
    static long vats(byte[] body) throws IOException {
        Pbr r4 = new Pbr(body);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 8 && r4.wt == 0) {
                return r4.vi() / 1000L;
            }
            if (r4.fld == 8 && r4.wt == 2) {
                return vats(r4.blob());
            }
            r4.skip();
        }
        return 0L;
    }

    /**
     * Reads the token lifetime from a response and turns it into an expiry.
     * @param gq the response message
     * @return the expiry in epoch seconds, or 0 when the lifetime is absent
     * @throws IOException when the message doesn't parse
     */
    static long vexp(byte[] gq) throws IOException {
        Pbr r4 = new Pbr(gq);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 2 && r4.wt == 0) {
                return System.currentTimeMillis() / 1000L + r4.vi() / 1000000L;
            }
            r4.skip();
        }
        return 0L;
    }

    /**
     * Wrote a wire dump to the dumps folder. Messages (fork): turned off - the requests hold the RCS token, so
     * they're no longer written anywhere (old dumps are deleted on start, see Db.dropTestLeftovers).
     * @param nm the file name
     * @param b4 the bytes, or null
     */
    static void dmp(String nm, byte[] b4) {
    }

    /**
     * Strips the gRPC frame from a message.
     * @param b4 the framed bytes
     * @return the message
     * @throws IOException when the frame is short/its length doesn't match
     */
    static byte[] dfr5(byte[] b4) throws IOException {
        if (b4 == null || b4.length < 5) {
            throw new IOException("grpc frame is " + (b4 == null ? 0 : b4.length) + " bytes");
        }
        int n4 = ((b4[1] & 255) << 24) | ((b4[2] & 255) << 16)
                | ((b4[3] & 255) << 8) | (b4[4] & 255);
        if (n4 != b4.length - 5) {
            throw new IOException("grpc frame declares " + n4 + ", " + (b4.length - 5) + " left");
        }
        return java.util.Arrays.copyOfRange(b4, 5, b4.length);
    }

    /**
     * Reads the gRPC status of an answer.
     * @param r4 the answer, whose grpc-status header carries the real verdict
     * @return the status number, or -1 when the header is absent or holds no number
     */
    static int gst(Http.Rsp r4) {
        String s4 = Cid.nz(r4.hd("grpc-status")).trim();
        if (s4.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(s4);
        } catch (NumberFormatException e4) {
            return -1;
        }
    }

    /**
     * Unframes the payload of an answer that carries gRPC status zero.
     * @param r4 the answer
     * @param mth the method name, which the error text names
     * @return the response bytes without the five byte gRPC frame
     * @throws IOException when the HTTP code is not 200, the status is not zero, or the frame does not decode
     */
    static byte[] pay(Http.Rsp r4, String mth) throws IOException {
        int g4 = gst(r4);
        if (r4.code != 200 || g4 != 0) {
            int tc = RcsClient.tce(r4);
            throw new RcsClient.RegFail(mth + " HTTP " + r4.code + ", gRPC " + g4 + xtr(r4), r4.code, g4, tc);
        }
        return dfr5(r4.body);
    }

    /**
     * Reads the MlsError number from the mlserror-bin trailer (Bugle bs6/dbza.smali L23).
     * @param r4 the answer
     * @return the number, or a value below zero when the answer carries no such trailer
     * @throws IOException when the trailer doesn't decode
     */
    static int mle(Http.Rsp r4) throws IOException {
        String v4 = Cid.nz(r4.hd("google.internal.communications.instantmessaging.v1.mlserror-bin")).trim();
        if (v4.isEmpty()) return -1;
        Pbr p5 = new Pbr(android.util.Base64.decode(v4, android.util.Base64.NO_WRAP));
        while (p5.more()) {
            p5.next();
            if (p5.fld == 1 && p5.wt == 0) return (int) p5.vi();
            p5.skip();
        }
        return -1;
    }

    /**
     * Reads the Lgqdi reason from field 1003 of the mlserror-bin trailer (Bugle bs2/dbyl.smali L1506).
     * @param r4 the answer
     * @return the reason, or a value below zero when the trailer carries none
     * @throws IOException when the trailer doesn't decode
     */
    static int mlr(Http.Rsp r4) throws IOException {
        String v4 = Cid.nz(r4.hd(VB + "mlserror-bin")).trim();
        if (v4.isEmpty()) return -1;
        Pbr p5 = new Pbr(android.util.Base64.decode(v4, android.util.Base64.NO_WRAP));
        while (p5.more()) {
            p5.next();
            if (p5.fld != 1003 || p5.wt != 2) {
                p5.skip();
                continue;
            }
            Pbr q5 = new Pbr(p5.blob());
            while (q5.more()) {
                q5.next();
                if (q5.fld == 1 && q5.wt == 0) return (int) q5.vi();
                q5.skip();
            }
        }
        return -1;
    }

    /**
     * Adds a gRPC frame to a message.
     * @param b4 the message
     * @return the framed bytes
     */
    static byte[] fr5(byte[] b4) {
        byte[] o4 = new byte[b4.length + 5];
        o4[1] = (byte) (b4.length >>> 24);
        o4[2] = (byte) (b4.length >>> 16);
        o4[3] = (byte) (b4.length >>> 8);
        o4[4] = (byte) b4.length;
        System.arraycopy(b4, 0, o4, 5, b4.length);
        return o4;
    }

    /**
     * Posts one KDS body over gRPC with the API key, Sec-X-Google-Grpc and Origin headers that Bugle sends.
     * It dumps the request body, the raw answer and the grpc-status-details-bin trailer to the dumps folder.
     * @param mth the method name: CreateCertificate, ClaimKeyPackages or UploadKeyPackages
     * @param body the request message without the gRPC frame
     * @return the reply message without the gRPC frame
     * @throws IOException on an unknown method, an HTTP code other than 200 or a gRPC status other than 0
     */
    byte[] krpc(String mth, byte[] body) throws IOException {
        String svc;
        switch (mth) {
            case "CreateCertificate": svc = KDSC; break;
            case "ClaimKeyPackages": case "UploadKeyPackages": svc = KDS; break;
            default: throw new IOException("Unknown KDS method: " + mth);
        }
        LinkedHashMap<String, String> hd = new LinkedHashMap<>();
        hd.put("X-Goog-Api-Key", this.key);
        hd.put("Sec-X-Google-Grpc", "1");
        hd.put("Origin", "android-app://" + PKG);
        hd.put("te", "trailers");
        hd.put("grpc-accept-encoding", "identity");
        int sq = ++SEQ;
        dmp("rpc" + sq + "_" + mth + "_req.bin", body);
        Http.Rsp rsp = H2.post("https://" + this.host + "/" + svc + "/" + mth, hd, fr5(body),
                "application/grpc", "JivingJibe", h.tmo);
        dmp("rpc" + sq + "_" + mth + "_rsp.bin", rsp.body);
        dmp("rpc" + sq + "_" + mth + "_det.txt",
                Cid.nz(rsp.hd("grpc-status-details-bin")).getBytes(StandardCharsets.US_ASCII));
        return pay(rsp, mth);
    }

    /**
     * Posts an RPC call to the host.
     * @param svc  the service name
     * @param mth  the method name
     * @param body the request message without a frame
     * @return the raw response
     * @throws IOException when the transport fails
     */
    Http.Rsp rpc(String svc, String mth, byte[] body) throws IOException {
        String url = WIRE == 0
                ? "https://" + this.host + "/$rpc/" + svc + "/" + mth
                : "https://" + this.host + "/" + svc + "/" + mth;
        LinkedHashMap<String, String> hd = Http.gh(this.key, PKG, ACERT);
        hd.put("Origin", "android-app://" + PKG);
        if (GRPC) {
            hd.put("Sec-X-Google-Grpc", "1");
        }
        if (!this.spt.isEmpty()) {
            hd.put("X-Goog-Spatula", this.spt);
        }
        if (!this.abr.isEmpty()) {
            hd.put("Authorization", "Bearer " + this.abr);
            hd.put("X-Auth-Time", Long.toString(ATS != 0L ? ATS : System.currentTimeMillis()));
        }
        if (!this.lang.isEmpty()) {
            hd.put("Accept-Language", this.lang);
        }
        byte[] pay = WIRE == 0 ? body : fr5(body);
        String ct = WIRE == 2 ? "application/grpc"
                : WIRE == 1 ? "application/grpc-web+proto" : "application/x-protobuf";
        if (WIRE == 1) {
            hd.put("X-Grpc-Web", "1");
        }
        if (WIRE == 2) {
            hd.put("te", "trailers");
            hd.put("grpc-encoding", "identity");
            hd.put("grpc-accept-encoding", "identity");
        }
        RcsClient.p("tachygram: " + mth + " to " + this.host + ", " + pay.length + " byte request, ct " + ct);
        int sq = ++SEQ;
        dmp("rpc" + sq + "_" + mth + "_req.bin", pay);
        Http.Rsp rsp = WIRE == 2
                ? H2.post(url, hd, pay, ct, "grpc-java/1.62.2", this.h.tmo)
                : this.h.post(url, hd, pay, ct);
        RcsClient.blk("tachygram " + mth + " answer", rsp.head());
        RcsClient.p("tachygram: " + mth + " answered " + rsp.code + " " + rsp.why + ", "
                + (rsp.body == null ? 0 : rsp.body.length) + " bytes");
        dmp("rpc" + sq + "_" + mth + "_rsp.bin", rsp.body);
        ST.put(mth, rsp.code + " grpc-status " + Tgm.gst(rsp));
        return rsp;
    }

    private byte[] pubkey;

    /**
     * Sets the public key bytes for registration.
     * @param b4 the key bytes
     * @return this client
     */
    Tgm pub(byte[] b4) {
        this.pubkey = b4;
        return this;
    }

    /**
     * Builds a Bugle request header with no token.
     * @param rid the request id
     * @return the serialized header
     */
    byte[] anonHdr(String rid) {
        return anonHdr(rid, null);
    }

    /**
     * Builds a Bugle request header.
     * @param rid     the request id
     * @param authTok the auth token, or null
     * @return the serialized header
     */
    byte[] anonHdr(String rid, byte[] authTok) {
        Pbw p4 = new Pbw();
        p4.str(1, rid);
        p4.str(3, "Bugle");
        if (authTok != null && authTok.length > 0) {
            p4.raw(6, authTok);
        }
        Pbw ci = new Pbw();
        ci.num(3, 20261013L);
        ci.num(7, 4L);
        ci.num(9, 1L);
        ci.str(10, VN);
        p4.raw(7, ci.out());
        p4.num(202, 2L);
        return p4.out();
    }

    static final long[] C16 = {6L, 15L, 16L, 17L};
    /**
     * The device features that other phones see, by the numbers in {@link RcsClient#FV}. Messages (fork): without 1 and 2,
     * the older encryption. This app can't read chats that someone else starts with it. 5 shows that this phone has RCS.
     */
    static final long[] C30 = {5L};

    static final String[][] FTAG = {
        {"+g.3gpp.icsi-ref", "urn:urn-7:3gpp-service.ims.icsi.oma.cpm.session.group"},
        {"+g.3gpp.iari-ref", "urn%3Aurn-7%3A3gpp-application.ims.iari.rcse.im"},
        {"+g.3gpp.iari-ref", "urn%3Aurn-7%3A3gpp-application.ims.iari.rcs.fthttp"},
        {"+g.3gpp.iari-ref", "urn%3Aurn-7%3A3gpp-application.ims.iari.rcs.ftthumb"},
        {"+g.3gpp.iari-ref", "urn%3Aurn-7%3A3gpp-application.ims.iari.joyn.intmsg"},
        {"+g.3gpp.iari-ref", "urn%3Aurn-7%3A3gpp-application.ims.iari.rcs.geopush"}
    };

    static final String[][] MTAG = {
        {"+g.gsma.rcs.mls.mls-kds", "2"},
        {"+g.google.rcs.mls-launch-iteration", "1"},
        {"+g.google.rcs.mls-supports-groups", "true"},
        // Messages (fork): today's Google Messages and newer iPhones also show the GSMA standard tag; w/o it a
        // peer may treat us as unencrypted (they read our MLS messages, reply plain and end the group)
        {"+g.gsma.rcs.mls.mls-version", "v1"}
    };

    /**
     * Builds the RCS feature tag list that rides in rgData field 31.
     * bs3/dgni.smali method b sets Lgqum field 1 to a Lgquo holding the tag name, field 2
     * to a Lgquo holding the value and field 3 to the constant 1. Method a fills the
     * builder with one icsi-ref tag plus five iari-ref tags.
     * The three MLS tags follow just when KDS holds our KeyPackages, because Bugle claims
     * packages from every peer that shows them.
     * @param ml true when KDS accepted an upload for this line
     * @return the serialized Lgquq, a repeated Lgqum
     */
    static byte[] ftags(boolean ml) {
        Pbw q4 = new Pbw();
        java.util.List<String[]> al = new java.util.ArrayList<>(java.util.Arrays.asList(FTAG));
        if (ml) {
            al.addAll(java.util.Arrays.asList(MTAG));
        }
        for (String[] t4 : al) {
            Pbw n4 = new Pbw();
            n4.str(1, t4[0]);
            Pbw v4 = new Pbw();
            v4.str(1, t4[1]);
            Pbw g4 = new Pbw();
            g4.raw(1, n4.out());
            g4.raw(2, v4.out());
            g4.num(3, t4.length > 2 ? Long.parseLong(t4[2]) : 1L);
            q4.raw(1, g4.out());
        }
        return q4.out();
    }

    /**
     * Tells whether a line can advertise the MLS caps, like Bugle (bs3/ddrl.smali L1643-1845).
     * @param ms the line in E.164
     * @return true when KDS holds KeyPackages for the line and its cert age is valid, false with no app context
     */
    static boolean mlup(String ms) {
        if (RcsClient.CTX == null) return false;
        android.content.SharedPreferences sp = RcsClient.CTX.getSharedPreferences(Cid.PRF, 0);
        if (!sp.getBoolean(ck("mls_kp", ms, APP), false)) {
            RcsClient.p("mls: " + ms + " has no KeyPackages on KDS, no MLS caps");
            return false;
        }
        long[] ag;
        try {
            ag = RcsClient.mage(sp, ms);
        } catch (java.security.cert.CertificateException | IllegalArgumentException e4) {
            RcsClient.err("mls: error validating the certificate chain age of " + ms + ", no MLS caps", e4);
            return false;
        }
        if (RcsClient.mcap(ag, System.currentTimeMillis() / 1000)) return true;
        RcsClient.p("mls: " + ms + " certificate age is invalid, no MLS caps");
        return false;
    }

    /**
     * Reads one capability list from the stored settings, falling back to a proven default.
     * The advanced page writes these, so the account holder controls every declared value.
     * @param k4 the settings key
     * @param d4 the default list, used when the setting is absent or empty
     * @return the list of enum numbers to send
     */
    static long[] cvals(String k4, long[] d4) {
        if (RcsClient.CTX == null) {
            return d4;
        }
        android.content.SharedPreferences sp = RcsClient.CTX.getSharedPreferences(Cid.PRF, 0);
        if (!sp.contains(k4)) {
            return d4;
        }
        String s4 = Cid.nz(sp.getString(k4, ""));
        if (s4.isEmpty()) {
            return new long[0];
        }
        String[] p4 = s4.split(",");
        long[] o4 = new long[p4.length];
        for (int n4 = 0; n4 < p4.length; n4++) {
            o4[n4] = Long.parseLong(p4[n4].trim());
        }
        return o4;
    }

    /**
     * Tells whether an RgData field number sits in the rgx omit list of this run.
     *
     * @param f4 the RgData field number
     * @return true when the run asks to leave that field out of RegisterData
     * @throws NumberFormatException when rgx holds an entry that is not an integer
     */
    boolean ox(int f4) {
        if (RcsClient.RGX.isEmpty()) {
            return false;
        }
        for (String s4 : RcsClient.RGX.split(",")) {
            String t4 = s4.trim();
            if (!t4.isEmpty() && Integer.parseInt(t4) == f4) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds the RegisterData message.
     * @return the serialized message
     */
    byte[] rgData() {
        Pbw p4 = new Pbw();
        if (!this.fcm.isEmpty() && !ox(1)) {
            Pbw pt = new Pbw();
            pt.num(1, 1L);
            pt.str(2, this.fcm);
            p4.raw(1, pt.out());
            p4.str(3, this.fcm);
        }
        if (this.pubkey != null && this.pubkey.length > 0 && !ox(6)) {
            Pbw pk = new Pbw();
            pk.num(1, 1L);
            byte[] kb = new byte[this.pubkey.length + 1];
            kb[0] = 5;
            System.arraycopy(this.pubkey, 0, kb, 1, this.pubkey.length);
            pk.raw(2, kb);
            p4.raw(6, pk.out());
        }
        if (!this.dgr.isEmpty() && !ox(7)) {
            p4.str(7, this.dgr);
        }
        if (!this.lang.isEmpty() && !ox(8)) {
            p4.str(8, this.lang);
        }
        Pbw g16 = new Pbw();
        for (long v5 : cvals("cap16", C16)) {
            g16.vi(v5);
        }
        Pbw q16 = new Pbw();
        q16.raw(1, g16.out());
        if (!ox(16)) {
            p4.raw(16, q16.out());
        }
        long[] c09 = cvals("cap09", new long[0]);
        if (c09.length > 0) {
            Pbw g09 = new Pbw();
            for (long v5 : c09) {
                g09.vi(v5);
            }
            p4.raw(9, g09.out());
        }
        if (this.pks != null && !ox(28)) {
            p4.raw(28, this.pks);
        }
        long[] c30 = cvals("cap30", C30);
        Pbw q30 = new Pbw();
        if (c30.length > 0) {
            Pbw g30 = new Pbw();
            for (long v5 : c30) {
                g30.vi(v5);
            }
            q30.raw(1, g30.out());
        }
        if (!ox(30)) {
            p4.raw(30, q30.out());
        }
        if (!this.fcm.isEmpty() && !ox(23)) {
            Pbw a4 = new Pbw();
            a4.str(1, this.fcm);
            a4.str(2, SND);
            Pbw o4 = new Pbw();
            o4.num(1, 1L);
            o4.raw(100, a4.out());
            p4.raw(23, o4.out());
        }
        if (FTON && !ox(31)) {
            p4.raw(31, ftags(mlup(this.msis)));
        }
        if (!this.iid.isEmpty() && !ox(34)) {
            p4.str(34, this.iid);
        }
        return p4.out();
    }

    /**
     * Builds one Id submessage, the pair of an identity kind and its value.
     * @param type the identity kind, 1 for a phone number and 4 for a group
     * @param val the identity value, an msisdn or a 32 hex character group id
     * @return the serialized Id
     */
    static byte[] idw(int type, String val) {
        Pbw p4 = new Pbw();
        p4.num(1, type);
        p4.str(2, val);
        return p4.out();
    }

    /**
     * Builds one content part, the Lgrcc of the RCS payload.
     * @param ctype the mime type of the part
     * @param body the part bytes, already in the form the mime type names
     * @return the serialized Lgrcc
     */
    static byte[] grcc(String ctype, byte[] body) {
        Pbw p4 = new Pbw();
        p4.str(1, ctype);
        p4.raw(2, body);
        return p4.out();
    }

    /**
     * Builds one content block that holds parts alone, the Lgrcd of the RCS payload.
     * Field 1 repeats the parts, so a caller with headers to add uses grch instead.
     * @param ps the serialized Lgrcc parts, in the order the peer reads them
     * @return the serialized Lgrcd
     */
    static byte[] grcd(byte[]... ps) {
        Pbw p4 = new Pbw();
        for (byte[] b4 : ps) {
            p4.raw(1, b4);
        }
        return p4.out();
    }

    /**
     * Builds one content header triple, the Lgrca of the RCS payload.
     * All three fields are plain strings, proven by the newMessageInfo of Lgrca in
     * bs7/grca.smali. The inbound payload wraps the namespace in a submessage, but that is a
     * different class on the receive side.
     * @param ns the namespace string, such as urn:rcs:message:reactions:
     * @param nm the header name
     * @param vl the header value
     * @return the serialized Lgrca
     */
    static byte[] grca(String ns, String nm, String vl) {
        Pbw p4 = new Pbw();
        p4.str(1, ns);
        p4.str(2, nm);
        p4.str(3, vl);
        return p4.out();
    }

    /**
     * Builds a content block that carries header triples beside its one part.
     * Lgrcd field 1 repeats the parts and field 2 repeats the headers.
     * @param part the serialized Lgrcc part
     * @param hs the serialized Lgrca headers
     * @return the serialized Lgrcd
     */
    static byte[] grch(byte[] part, byte[]... hs) {
        Pbw p4 = new Pbw();
        p4.raw(1, part);
        for (byte[] h4 : hs) {
            p4.raw(2, h4);
        }
        return p4.out();
    }

    /**
     * Builds the SendMessage body of a reaction.
     * The reaction rides on a text/plain part, and the three headers carry the real meaning.
     * Genuine Bugle sends the legacy style, proven by a live capture: the namespace is
     * urn:rcs:message:reactions:, the reply type is message-reaction-add or
     * message-reaction-remove, and Origin-Surface-Type reads 1.
     * @param to the destination msisdn or 32 hex character group id
     * @param tgt the message id the reaction points at
     * @param emo the emoji string, which also lands in the fallback text
     * @param rtx the body of the target message, or an empty string to send the bare emoji
     * @param rem true to take the reaction back, false to add it
     * @param tok the verified auth token
     * @return the serialized Lgqqb
     */
    byte[] rctb(String to, String tgt, String emo, String rtx, boolean rem, byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, did(to));
        String bd = rtx.isEmpty() ? emo : xrt(rem, null, emo, rtx);
        byte[] ct = grch(grcc("text/plain", bd.getBytes(StandardCharsets.UTF_8)),
                grca(RNS, "In-Reply-To-Message-Id", tgt),
                grca(RNS, "Message-Reply-Type",
                        rem ? "message-reaction-remove" : "message-reaction-add"),
                grca(RNS, "Origin-Surface-Type", "1"));
        p4.raw(2, destWrap(idp(this.msis), ct, 0));
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tok));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Messages (fork): the reaction headers in inner CPIM form for an encrypted (MLS) chat: the same three
     * headers rctb puts on a plain RCS reaction, under the urn:rcs:message:reactions: namespace.
     * @param tgt the message id the reaction points at
     * @param rem true to take the reaction back
     * @return the header lines, each ending in CRLF
     */
    static String reactionHeads(String tgt, boolean rem) {
        return "NS: reactions <" + RNS + ">\r\n"
                + "reactions.In-Reply-To-Message-Id: " + tgt + "\r\n"
                + "reactions.Message-Reply-Type: " + (rem ? "message-reaction-remove" : "message-reaction-add") + "\r\n"
                + "reactions.Origin-Surface-Type: 1\r\n";
    }

    /**
     * Messages (fork): the reaction headers for a phone that speaks the GSMA standard reactions (iPhones): the GSMA
     * Reference-Type / Reference-ID pair plus Origin-Surface-Type (instead of, not next to, the
     * urn:rcs:message:reactions: pair). Its body is the bare emoji.
     * @param tgt the message id the reaction points at (for a removal, the reaction message that added it when
     *            known, else the message)
     * @param rem true to take the reaction back
     * @return the header lines, each ending in CRLF
     */
    static String reactionHeadsGsma(String tgt, boolean rem) {
        return "NS: gsma <" + GNS + ">\r\n"
                + "NS: reactions <" + RNS + ">\r\n"
                + "gsma.Reference-Type: " + (rem ? "-Reaction" : "+Reaction") + "\r\n"
                + "gsma.Reference-ID: " + tgt + "\r\n"
                + "reactions.Origin-Surface-Type: 1\r\n";
    }

    /**
     * Builds the Bugle text form of a reaction.
     * @param rem true for a removal
     * @param mt  the mime type of the target, null for a text target, or empty when unknown
     * @param emo the emoji
     * @param bd  the body of a text target
     * @return the reaction text
     */
    static String xrt(boolean rem, String mt, String emo, String bd) {
        String m4 = mt == null ? null : mt.toLowerCase(Locale.ROOT);
        String tl = m4 == null ? "\u201c\u200a" + bd + "\u200a\u201d" : m4.equals("image/gif") ? "a GIF"
                : m4.startsWith("image/") ? "a photo" : m4.startsWith("video/") ? "a video"
                : m4.startsWith("audio/") ? "an audio file" : m4.contains("vcard") ? "a contact"
                : m4.isEmpty() ? "an unknown message type" : "a file";
        return "\u200a" + (rem ? "Removed \u200c" + emo + "\u200c from " : "\u200b" + emo + "\u200b to ") + tl + "\u200a";
    }

    /**
     * Sends a reaction to one earlier message.
     * @param to the destination msisdn or 32 hex character group id
     * @param tgt the message id the reaction points at
     * @param emo the emoji string
     * @param rtx the body of the target message, or an empty string to send the bare emoji
     * @param rem true to take the reaction back
     * @param tok the verified auth token
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp rct(String to, String tgt, String emo, String rtx, boolean rem, byte[] tok) throws IOException {
        return rpc(MSG, "SendMessage", rctb(to, tgt, emo, rtx, rem, tok));
    }

    /**
     * Wraps one content block as the message entry the peer receives.
     * Field 1 is the client message id, and a delivered or read receipt names that value in
     * payload field 104 field 2 field 1, so this method keeps it in mid for the caller.
     * Field 23 is Lgqqn, which bs9/gqqn.smali declares as one enum at field 3. A live capture
     * reads 1 there for a delivered receipt and 2 for a read receipt, and 0 for a chat message.
     * @param senderIdBytes the serialized sender Id, which lands in field 8
     * @param contentBytes the serialized payload, which lands in field 12
     * @param knd the receipt kind for field 23 field 3, or zero for a chat message
     * @return the serialized entry
     */
    byte[] destWrap(byte[] senderIdBytes, byte[] contentBytes, int knd) {
        this.mid = RcsMls.mxid(UUID.randomUUID());
        return mwrap(senderIdBytes, contentBytes, knd, this.mid);
    }

    /**
     * Wraps a content block as a message entry under a saved message id.
     * @param sid the serialized sender Id
     * @param ct4 the serialized payload
     * @param knd the receipt kind for field 23 field 3, or 0 for a chat message
     * @param id  the client message id
     * @return the serialized entry
     */
    byte[] destWrap(byte[] sid, byte[] ct4, int knd, String id) {
        this.mid = id;
        return mwrap(sid, ct4, knd, id);
    }

    /**
     * Encodes one message with the ID that its authenticated CPIM data names.
     * @param sid the serialized sender Id
     * @param ct4 the serialized payload
     * @param knd the receipt kind, or zero for a chat message
     * @param id  the message ID
     * @return the serialized entry
     */
    private static byte[] mwrap(byte[] sid, byte[] ct4, int knd, String id) {
        Pbw p4 = new Pbw();
        p4.str(1, id);
        p4.num(2, 36L);
        p4.num(5, knd > 0 ? 4L : 0L);
        p4.raw(8, sid);
        p4.raw(12, ct4);
        Pbw ct = new Pbw();
        if (knd > 0) {
            ct.num(2, 19L);
        }
        ct.num(3, knd);
        p4.raw(23, ct.out());
        return p4.out();
    }

    /**
     * Builds the payload of one delivery or read receipt.
     * The payload is one bare Lgrcd that holds a single content part of mime message/imdn+xml,
     * whose body is the RFC 5438 report. bs7/gcfp.smali writes entry field 12 as a plain Lgrcd,
     * and no class in Bugle's dex carries the 101 or 104 report wrapper, so the server builds
     * that wrapper from this part. A payload with no part answers grpc 3.
     * @param knd 1 for delivered, 2 for read, and 3 for failed
     * @param tgt the client message id of the message the receipt answers
     * @param ts the time of that message, in RFC3339 form with milliseconds and a Z
     * @return the serialized payload for entry field 12
     */
    static byte[] rcpay(int knd, String tgt, String ts) {
        String nt = knd == 2 ? "display-notification" : "delivery-notification";
        String st = knd == 2 ? "displayed" : knd == 3 ? "failed" : "delivered";
        String xm = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<imdn xmlns=\"urn:ietf:params:xml:ns:imdn\">\n"
                + "<message-id>" + tgt + "</message-id>\n"
                + "<datetime>" + ts + "</datetime>\n"
                + "<" + nt + "><status><" + st + "/></status></" + nt + ">\n"
                + "</imdn>";
        return grcd(grcc(IMD, xm.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Builds the SendMessage body of one receipt.
     * The body mirrors a chat message, so field 1 names the destination, field 2 carries the
     * entry and field 3 carries the header with the auth token.
     * A group receipt goes to the sender w/ the group Id at entry field 10, like Bugle
     * (bs3/drkp$a.smali sets the recipient to the sender, bs7/gcfp.smali writes the group to Lgqpz field 10).
     * @param to  the destination msisdn or 32 hex character group id
     * @param knd 1 for delivered, 2 for read, and 3 for failed
     * @param tgt the client message id the receipt answers
     * @param ts  the time of that message, in RFC3339 form
     * @param tok the verified auth token
     * @param gi  the group id of a group message, empty for a 1:1 message
     * @return the serialized Lgqqb
     */
    byte[] rcptb(String to, int knd, String tgt, String ts, byte[] tok, String gi) {
        Pbw p4 = new Pbw();
        p4.raw(1, did(to));
        byte[] e4 = destWrap(idp(this.msis), rcpay(knd, tgt, ts), knd == 3 ? 1 : knd);
        if (!gi.isEmpty()) {
            Pbw g5 = new Pbw();
            g5.raw(10, gidp(gi));
            e4 = Mls.cat(e4, g5.out());
        }
        p4.raw(2, e4);
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tok));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Sends one delivery or read receipt.
     * @param to  the destination msisdn or 32 hex character group id
     * @param knd 1 for delivered, 2 for read, and 3 for failed
     * @param tgt the client message id the receipt answers
     * @param ts  the time of that message, in RFC3339 form
     * @param tok the verified auth token
     * @param gi  the group id of a group message, empty for a 1:1 message
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp rcpt(String to, int knd, String tgt, String ts, byte[] tok, String gi)
            throws IOException {
        return rpc(MSG, "SendMessage", rcptb(to, knd, tgt, ts, tok, gi));
    }

    /**
     * Builds the SendMessage body of a signed MLS delivery receipt (RCC.16 7.6).
     * @param to  the peer msisdn
     * @param rid the receipt id, also the AAD message id
     * @param mx  the id of the message the receipt answers
     * @param sig the signed PublicMessage
     * @param ea  the epoch authenticator, or null to leave out its header (a failed receipt, like bs3/ddpk.smali c())
     * @param era the Era-ID
     * @param fl  true for a failed-to-decrypt receipt, false for delivered
     * @param dt  the receipt time, in {@code Instant.toString()} form
     * @param tok the verified auth token
     * @return the serialized Lgqqb
     */
    byte[] mrcb(String to, String rid, String mx, byte[] sig, byte[] ea, long era, boolean fl, String dt, byte[] tok) {
        String st = fl ? "<failed><mls-client-failure-reason><failed-to-decrypt /></mls-client-failure-reason></failed>" : "<delivered />";
        String xm = "<?xml version='1.0' encoding='UTF-8' ?><imdn xmlns=\"urn:ietf:params:xml:ns:imdn\""
                + " xmlns:cpm=\"urn:oma:xml:cpm:imdn-extensions:1.0\"><message-id>" + mx + "</message-id><datetime>" + dt
                + "</datetime><delivery-notification><status>" + st + "</status></delivery-notification></imdn>";
        java.util.Base64.Encoder b4 = java.util.Base64.getEncoder();
        byte[] pt = grcc(IMD, xm.getBytes(StandardCharsets.UTF_8));
        byte[] eh = grca(MlsWire.NS, "Era-ID", Long.toString(era));
        byte[] sh = grca(MlsWire.NS, "MLS-Derived-Content-Signature", b4.encodeToString(sig));
        byte[] ct = ea == null ? grch(pt, eh, sh) : grch(pt, grca(MlsWire.NS, "Epoch-Authenticator", b4.encodeToString(ea)), eh, sh);
        Pbw p4 = new Pbw();
        p4.raw(1, did(to));
        p4.raw(2, mwrap(idp(this.msis), ct, 1, rid));
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tok));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Sends a signed MLS delivery receipt.
     * @param to  the peer msisdn, or the group id for a group message
     * @param rid the receipt id, also the AAD message id
     * @param mx  the id of the message the receipt answers
     * @param sig the signed PublicMessage
     * @param ea  the epoch authenticator, or null to leave out its header
     * @param era the Era-ID
     * @param fl  true for a failed-to-decrypt receipt, false for delivered
     * @param tok the verified auth token
     * @return the raw response
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp mrcpt(String to, String rid, String mx, byte[] sig, byte[] ea, long era, boolean fl, byte[] tok) throws IOException {
        String dt = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).toString();
        return rpc(MSG, "SendMessage", mrcb(to, rid, mx, sig, ea, era, fl, dt, tok));
    }

    /**
     * Formats one message time the way a receipt report carries it.
     * The live capture reads 2026-11-06T19:40:50.454Z, so the form keeps milliseconds and ends
     * in a literal Z, and the zone is always UTC.
     * @param ms the time in milliseconds since the epoch
     * @return the RFC3339 string
     */
    static String rfmt(long ms) {
        SimpleDateFormat f4 = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f4.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f4.format(new Date(ms));
    }

    static final String RCPC = "rcpt_pc";

    /**
     * Reads whether a receipt kind is on for a peer.
     * @param cx  any context
     * @param knd 1 for send delivered, 2 for send read, 3 for receive delivered
     * @param to  the peer msisdn or group id, or "" for the global value
     * @return true when that receipt kind is on
     */
    static boolean rcon(android.content.Context cx, int knd, String to) {
        android.content.SharedPreferences sp = cx.getSharedPreferences("rcsc", 0);
        String b4 = rcky(knd);
        String pk = b4 + ":" + to;
        if (!to.isEmpty() && sp.contains(pk) && (knd == 2 || sp.getBoolean(RCPC, false))) {
            return sp.getBoolean(pk, true);
        }
        return sp.getBoolean(b4, true);
    }

    /**
     * Stores a receipt kind for a peer / globally.
     * @param cx  any context
     * @param knd 1 for send delivered, 2 for send read, 3 for receive delivered
     * @param to  the peer msisdn or group id, or "" for the global value
     * @param on  true to turn that receipt kind on
     */
    static void rcst(android.content.Context cx, int knd, String to, boolean on) {
        String b4 = rcky(knd);
        cx.getSharedPreferences("rcsc", 0).edit()
                .putBoolean(to.isEmpty() ? b4 : b4 + ":" + to, on).apply();
    }

    /**
     * Drops the per chat receipt value for a peer.
     * @param cx  any context
     * @param knd 1 for send delivered, 2 for send read, 3 for receive delivered
     * @param to  the peer msisdn or group id
     */
    static void rccl(android.content.Context cx, int knd, String to) {
        cx.getSharedPreferences("rcsc", 0).edit().remove(rcky(knd) + ":" + to).apply();
    }

    /**
     * Gets the pref key for a receipt kind.
     * @param knd 1 for send delivered, 2 for send read, 3 for receive delivered
     * @return the pref key
     */
    private static String rcky(int knd) {
        return knd == 2 ? "rcpt_rd" : knd == 3 ? "rcpt_in" : "rcpt_dlv";
    }

    /**
     * Builds the send request from the stored CPIM part and selected line credential.
     * @param peer the peer number or group id
     * @param id   the message ID
     * @param ct   the stored CPIM part
     * @param tk   the line credential
     * @return the serialized request
     * @throws IOException when a number or the credential is missing/the stored part doesn't match the ID
     */
    byte[] mbody(String peer, String id, byte[] ct, byte[] tk) throws IOException {
        boolean gp = peer.matches("[0-9a-f]{32}");
        if (!gp && !peer.matches("\\+[1-9][0-9]{1,14}") || !msis.matches("\\+[1-9][0-9]{1,14}")) throw new IOException("MLS needs a number for each participant");
        if (tk.length == 0) throw new IOException("No RCS registration token for the selected line");
        MlsWire v4 = MlsWire.read(ct);
        if (v4 == null || !MlsWire.MT.equals(v4.mime) || v4.id != null && !id.equals(v4.id)) throw new IOException("MLS outbox message ID or content type mismatch");
        v4.era();
        v4.auth();
        Pbw p4 = new Pbw();
        p4.raw(1, dsta(peer));
        p4.raw(2, mwrap(idp(msis, APP), ct, 0, id));
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tk, APP));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Builds a SendMessageExpress request body.
     * @param selfIdBytes the serialized sender Id
     * @param toIdBytes   the serialized recipient Id
     * @param text        the message text
     * @param ctype       the content type
     * @param authTok      the auth token, or null
     * @return the serialized request
     */
    byte[] sendMsgBody(byte[] selfIdBytes, byte[] toIdBytes, String text, String ctype, byte[] authTok) {
        Pbw p4 = new Pbw();
        p4.raw(1, toIdBytes);
        byte[] content = grcd(grcc(ctype, text.getBytes(StandardCharsets.UTF_8)));
        p4.raw(2, destWrap(selfIdBytes, content, 0));
        p4.raw(3, anonHdr(UUID.randomUUID().toString(), authTok));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Builds a Tachygram request header in the {@code RAP} app scope.
     * @param rid the request id
     * @param tok the auth token, or null
     * @return the serialized Lgqwm
     */
    byte[] ahdr(String rid, byte[] tok) {
        return ahdr(rid, tok, RAP);
    }

    /**
     * Builds a Tachygram request header w/ ClientInfo, the way Bugle's bs7/gcfv.o does.
     * @param rid the request id
     * @param tok the auth token, or null
     * @param ap  the app scope for field 3
     * @return the serialized Lgqwm
     */
    byte[] ahdr(String rid, byte[] tok, String ap) {
        Pbw p4 = new Pbw();
        p4.str(1, rid);
        p4.str(3, ap);
        if (tok != null && tok.length > 0) {
            p4.raw(6, tok);
        }
        p4.raw(7, ver());
        if (HID) {
            p4.raw(10, id());
        }
        Pbw hq = new Pbw();
        hq.num(2, 27L);
        p4.raw(16, hq.out());
        p4.num(202, 2L);
        return p4.out();
    }

    /**
     * Builds an RCS request header for refresh or KeyDelivery.
     * dfpl.C passes dfok.k(), which returns RCS, and false to dfsd.a.
     * The refresh header carries fields 1, 3 and 7. KeyDelivery adds its token in field 6.
     * bs6/ddlx.smali:974 hardcodes RCS for every KeyDelivery call, while the Tachygram
     * callers keep the app the account holder chose, so the app arrives as a parameter.
     * @param rid the request id, a fresh uuid
     * @param tok the auth token, or null for refresh
     * @param ap the registration app name that lands in field 3
     * @return the serialized Lgqwm
     */
    byte[] khdr(String rid, byte[] tok, String ap) {
        Pbw p4 = new Pbw();
        p4.str(1, rid);
        p4.str(3, ap);
        if (tok != null && tok.length > 0) {
            p4.raw(6, tok);
        }
        p4.raw(7, ver());
        return p4.out();
    }

    /**
     * Builds the Id of one phone number.
     * Lgqvh reads {1: enum Lgxdy type, 2: string id, 3: string app, 6: bytes}.
     * The type is PHONE_NUMBER and the app string decides which registration scope the
     * server reads the id in.
     * @param phone the msisdn in E.164 form
     * @return the serialized Lgqvh
     */
    static byte[] idp(String phone) {
        return idp(phone, RIP);
    }

    /**
     * Encodes the peer number in one app scope.
     * @param phone the number in E.164
     * @param ap    the app scope
     * @return the serialized Id
     */
    private static byte[] idp(String phone, String ap) {
        Pbw p4 = new Pbw();
        p4.num(1, PHONE);
        p4.str(2, phone);
        p4.str(3, ap);
        return p4.out();
    }

    /**
     * Builds the Id of a group.
     * It is the same Lgqvh as idp, with the type GROUP_ID in place of PHONE_NUMBER.
     * bs4/gxdy.smali:134 names GROUP_ID, and bs7/gcey.smali:473 to 497 refuses any other
     * type for the field 2 of CreateGroup.
     * @param gid the group id, 32 hex characters that the client makes up
     * @return the serialized Lgqvh
     */
    static byte[] gidp(String gid) {
        return gidp(gid, RIP);
    }

    /**
     * Encodes a group Id in an app scope.
     * @param gid the group id
     * @param ap  the app scope
     * @return the serialized Id
     */
    private static byte[] gidp(String gid, String ap) {
        Pbw p4 = new Pbw();
        p4.num(1, GROUP);
        p4.str(2, gid);
        p4.str(3, ap);
        return p4.out();
    }

    /**
     * Builds the Id of a destination in the {@code APP} scope.
     * @param ad a 32 hex character group id or a number in E.164
     * @return the serialized Id
     */
    static byte[] dsta(String ad) {
        return ad.matches("[0-9a-f]{32}") ? gidp(ad, APP) : idp(ad, APP);
    }

    /**
     * Builds the Id of whichever destination the run names.
     * A group id is 32 lower case hex characters and a msisdn starts with a plus, so the
     * shape alone tells the two apart, so the caller passes no extra argument.
     * @param to a msisdn in E.164 form or a 32 hex character group id
     * @return the serialized Lgqvh, with the type GROUP_ID or PHONE_NUMBER
     */
    static byte[] did(String to) {
        return to.matches("[0-9a-f]{32}") ? gidp(to) : idp(to);
    }

    /**
     * Builds the CreateGroup request body.
     * Lgqyc reads {1: Lgqwm header, 2: Lgqvh group id, 3: Lgqvw profile, 4: repeated Lgqvh
     * members, 7: enum Lgxdw type}. Bugle leaves the profile out when the group carries no
     * subject and no icon, and its type enum is DEFAULT_TYPE, which is zero. So this body
     * writes fields 1, 2 and 4 alone.
     * @param gid the group id, 32 hex characters
     * @param ph the member msisdns, which do not include the group id itself
     * @param tok the verified auth token for header field 6
     * @return the serialized Lgqyc
     */
    byte[] gnbody(String gid, String[] ph, byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, RAP));
        p4.raw(2, gidp(gid));
        for (String s4 : ph) {
            p4.raw(4, idp(s4));
        }
        return p4.out();
    }

    /**
     * Creates a group on the Tachyon Group service.
     * @param gid the group id, 32 hex characters
     * @param ph the member msisdns
     * @param tok the verified auth token
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp gnew(String gid, String[] ph, byte[] tok) throws IOException {
        return rpc(GRP, "CreateGroup", gnbody(gid, ph, tok));
    }

    /**
     * Builds the SendMessage request body, with an optional second content part.
     * Lgrcd field 1 is a repeated Lgrcc, proven by bs7/gcfp.smali which fills it through
     * Lgkbo.mutableCopy then Lgjyp.addAll, so one message can carry several parts.
     * @param toPhone the destination msisdn
     * @param text the text part, sent even when empty so the part order stays fixed
     * @param tok the verified auth token, which rides in Lgqwm field 6
     * @param mt the mime type of the attachment, ignored when fb is null
     * @param fb the attachment bytes, or null for a plain text message
     * @return the serialized Lgqqb
     */
    byte[] sbody(String toPhone, String text, byte[] tok, String mt, byte[] fb) {
        Pbw p4 = new Pbw();
        p4.raw(1, did(toPhone));
        byte[] tp = grcc("text/plain", text.getBytes(StandardCharsets.UTF_8));
        byte[] content = fb == null ? grcd(tp) : grcd(tp, grcc(mt, fb));
        p4.raw(2, destWrap(idp(this.msis), content, 0));
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tok));
        if (RID != 0L) {
            p4.num(5, RID);
        }
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Sends a plain text message.
     * @param mth the Messaging method name, normally SendMessage
     * @param toPhone the destination msisdn
     * @param text the text body
     * @param tok the verified auth token
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp sendTo(String mth, String toPhone, String text, byte[] tok) throws IOException {
        return rpc(MSG, mth, sbody(toPhone, text, tok, null, null));
    }

    /**
     * Sends a message carrying one attachment beside the text part.
     * @param mth the Messaging method name, normally SendMessage
     * @param toPhone the destination msisdn
     * @param text the text body, empty when the message is an attachment alone
     * @param tok the verified auth token
     * @param mt the attachment mime type
     * @param fb the attachment bytes
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp sendf(String mth, String toPhone, String text, byte[] tok, String mt, byte[] fb)
            throws IOException {
        return rpc(MSG, mth, sbody(toPhone, text, tok, mt, fb));
    }

    private static final char[] BCH = "0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();
    private static final SecureRandom RND = new SecureRandom();

    /**
     * Builds a multipart boundary of the shape the upload client uses.
     * Lgoin picks 70 characters out of the set 0-9a-z, at bs9/goin.smali:90-141.
     * @return the boundary text, without the two leading dashes
     */
    static String bnd() {
        StringBuilder sb = new StringBuilder(70);
        for (int k4 = 0; k4 < 70; k4++) {
            sb.append(BCH[RND.nextInt(BCH.length)]);
        }
        return sb.toString();
    }

    /**
     * Uploads one file to the RCS content server as a single multipart POST.
     * Lgojf.b picks this shape for every file below 1048576 bytes, at bs9/gojf.smali:185-231.
     * The server takes no path, so the request goes to the bare ACS host, per bs6/dtfh.smali:324.
     * Part one carries the base64 Lgrbx metadata and part two carries the file bytes.
     * @param bse the content server base url, the ACS value ftHTTPCSURI
     * @param nm the file name, which rides in x-goog-upload-file-name
     * @param mt the content type of the file
     * @param fb the file bytes
     * @param tok the inner auth token bytes, which ride as a base64 Bearer value
     * @return the blob url at index 0 and the expiry instant at index 1
     * @throws IOException when the wire fails, when the answer is not 200, or when it names no url
     */
    String[] upf(String bse, String nm, String mt, byte[] fb, byte[] tok) throws IOException {
        Pbw m4 = new Pbw();
        m4.num(2, 2L);
        m4.str(4, UUID.randomUUID().toString());
        m4.num(5, 1L);
        String bd = bnd();
        ByteArrayOutputStream o4 = new ByteArrayOutputStream();
        o4.write(("--" + bd + "\r\nContent-Type: text/plain\r\n\r\n"
                + Base64.encodeToString(m4.out(), 2) + "\r\n--" + bd
                + "\r\nContent-Length: " + fb.length + "\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        o4.write(fb);
        o4.write(("\r\n--" + bd + "--").getBytes(StandardCharsets.UTF_8));
        LinkedHashMap<String, String> hd = new LinkedHashMap<>();
        hd.put("x-goog-upload-protocol", "multipart");
        hd.put("x-goog-upload-header-content-length", Integer.toString(fb.length));
        hd.put("x-goog-upload-header-content-type", mt);
        hd.put("x-goog-upload-file-name", nm);
        hd.put("upload-type", "TG");
        hd.put("authorization", "Bearer " + Base64.encodeToString(tok, 2));
        hd.put("user-agent", UAG);
        String u4 = bse.endsWith("/") ? bse : bse + "/";
        RcsClient.p("upload: " + fb.length + " byte " + mt + " to " + u4);
        Http.Rsp r4 = this.h.post(u4, hd, o4.toByteArray(), "multipart/related; boundary=" + bd);
        RcsClient.blk("upload answer", r4.head());
        if (r4.code != 200) {
            throw new IOException("upload answered " + r4.code + " " + r4.why + " " + r4.text());
        }
        byte[] lk = RcsClient.fld(r4.body, 1);
        if (lk.length == 0) {
            throw new IOException("upload answered 200 and named no url");
        }
        return new String[] {new String(lk, StandardCharsets.UTF_8),
                uti(RcsClient.fld(r4.body, 2))};
    }

    /**
     * Formats the expiry of an uploaded blob for the until attribute of the FT-HTTP XML.
     * The upload answer carries a Timestamp in field 2, whose field 1 holds whole seconds.
     * @param ex the serialized Timestamp, or an empty array when the answer carries none
     * @return the instant as 2026-11-13T14:33:00Z, or an empty string when ex is empty
     * @throws IOException when the Timestamp does not decode
     */
    static String uti(byte[] ex) throws IOException {
        if (ex.length == 0) {
            return "";
        }
        long se = 0L;
        Pbr r4 = new Pbr(ex);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 0) {
                se = r4.vi();
            } else {
                r4.skip();
            }
        }
        SimpleDateFormat sf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sf.format(new Date(se * 1000L));
    }

    /**
     * Escapes the five markup characters of XML in one element or attribute value.
     * @param s4 the raw text
     * @return the text with the ampersand, the angle brackets and both quotes replaced
     */
    static String xes(String s4) {
        return s4.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /**
     * Builds the FT-HTTP document that points the peer at an uploaded file.
     * Lfpyd.g writes this shape, at bs8/fpyd.smali:1718-2100, and the element order there puts
     * file-size, file-name and content-type before the data element.
     * @param nm the file name, written as file-name
     * @param mt the content type of the file, written as content-type
     * @param sz the file size in bytes, written as file-size
     * @param url the blob url the upload answered, written as the data url attribute
     * @param utl the expiry instant, written as the data until attribute
     * @param dur the play length in seconds, written just for an audio part over 0
     * @return the document as UTF-8 bytes
     */
    static byte[] ftx(String nm, String mt, int sz, String url, String utl, int dur) {
        boolean au = mt.contains("audio");
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        sb.append("<file xmlns=\"urn:gsma:params:xml:ns:rcs:rcs:fthttp\">");
        sb.append("<file-info type=\"file\"");
        sb.append(au ? " file-disposition=\"render\">" : ">");
        sb.append("<file-size>").append(sz).append("</file-size>");
        sb.append("<file-name>").append(xes(nm)).append("</file-name>");
        sb.append("<content-type>").append(xes(mt)).append("</content-type>");
        sb.append("<data url=\"").append(xes(url)).append("\" until=\"")
                .append(xes(utl)).append("\"/>");
        if (au && dur > 0) {
            sb.append("<playing-length xmlns=\"urn:gsma:params:xml:ns:rcs:rcs:rram\">")
                    .append(dur).append("</playing-length>");
        }
        sb.append("</file-info></file>");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Sends one uploaded file as a message whose single part is the FT-HTTP document.
     * Bugle gives the part the type application/vnd.gsma.rcs-ft-http+xml, at bs3/dqur.smali:7672.
     * @param toPhone the destination msisdn
     * @param tok the verified auth token
     * @param xml the FT-HTTP document bytes
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp sendx(String toPhone, byte[] tok, byte[] xml) throws IOException {
        return rpc(MSG, "SendMessage", ebody(toPhone, tok, FTT, xml));
    }

    /**
     * Builds a SendMessage body carrying one content part and no plaintext part.
     * An end to end encrypted message must not ship a readable copy beside the ciphertext.
     * @param toPhone the destination msisdn
     * @param tok the verified auth token
     * @param mt the content type of the single part
     * @param ct the part bytes
     * @return the serialized Lgqqb
     */
    byte[] ebody(String toPhone, byte[] tok, String mt, byte[] ct) {
        Pbw p4 = new Pbw();
        p4.raw(1, idp(toPhone));
        p4.raw(2, destWrap(idp(this.msis), grcd(grcc(mt, ct)), 0));
        p4.raw(3, ahdr(UUID.randomUUID().toString(), tok));
        if (RID != 0L) {
            p4.num(5, RID);
        }
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Sends one content part with no plaintext part beside it.
     * @param mth the Messaging method name, normally SendMessage
     * @param toPhone the destination msisdn
     * @param tok the verified auth token
     * @param mt the content type of the single part
     * @param ct the part bytes
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp sende(String mth, String toPhone, byte[] tok, String mt, byte[] ct) throws IOException {
        return rpc(MSG, mth, ebody(toPhone, tok, mt, ct));
    }

    /**
     * Builds the UploadKeyPackages request body.
     * Lgrko reads {1: RequestHeader, 2: repeated Lgrkc, 3: Lgrkc}, and Lgrkc carries one bytes
     * field, so each key package rides as one opaque blob. bs6/ddms.smali fills the batch from
     * a separate list, then adds one more from ddms.k as the last resort package.
     * @param tok the verified auth token, which rides in Lgqwm field 6
     * @param ps the key packages for the batch
     * @param lr the last resort key package
     * @return the serialized Lgrko
     */
    byte[] ukp(byte[] tok, byte[][] ps, byte[] lr) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        for (byte[] b4 : ps) {
            Pbw k4 = new Pbw();
            k4.raw(1, b4);
            p4.raw(2, k4.out());
        }
        Pbw l4 = new Pbw();
        l4.raw(1, lr);
        p4.raw(3, l4.out());
        return p4.out();
    }

    /**
     * Builds the ClaimKeyPackages request body.
     * Lgrjq reads {1: RequestHeader, 3: suite 2, 4: 1, 5: repeated Lgrka}, and Lgrka reads
     * {1: Lgqvh Id, 2: int32 KDS version}. Bugle sets Lgrka.2 to the integer of the peer tag
     * +g.gsma.rcs.mls.mls-kds (bs6/ddlr.smali:1765, bs2/dcle.smali:1401).
     * @param tok the verified auth token
     * @param kvs the mls-kds value of each peer, in the order of {@code phs}
     * @param phs the peer msisdns to claim packages for
     * @return the serialized Lgrjq
     */
    byte[] ckp(byte[] tok, int[] kvs, String... phs) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        p4.num(3, 2);
        p4.num(4, 1);
        for (int n4 = 0; n4 < phs.length; n4++) {
            Pbw a4 = new Pbw();
            a4.raw(1, idp(phs[n4], APP));
            a4.num(2, kvs[n4]);
            p4.raw(5, a4.out());
        }
        return p4.out();
    }

    /**
     * Wraps content in one DER tag with a definite length.
     * @param t4 the tag byte
     * @param v4 the content
     * @return the encoded element
     */
    static byte[] dtl(int t4, byte[] v4) {
        ByteArrayOutputStream o4 = new ByteArrayOutputStream();
        o4.write(t4);
        int n4 = v4.length;
        if (n4 < 128) {
            o4.write(n4);
        } else {
            int b4 = n4 < 256 ? 1 : n4 < 65536 ? 2 : 3;
            o4.write(0x80 | b4);
            for (int x4 = b4 - 1; x4 >= 0; x4--) o4.write((n4 >>> (8 * x4)) & 0xff);
        }
        o4.write(v4, 0, n4);
        return o4.toByteArray();
    }

    /**
     * Joins elements into one DER SEQUENCE.
     * @param p4 the elements, already encoded
     * @return the encoded SEQUENCE
     */
    static byte[] dsq(byte[]... p4) {
        ByteArrayOutputStream o4 = new ByteArrayOutputStream();
        for (byte[] x4 : p4) o4.write(x4, 0, x4.length);
        return dtl(0x30, o4.toByteArray());
    }

    /**
     * Encodes a time as a DER UTCTime, which bs9 x509.Time writes as YYMMDDhhmmssZ.
     * @param s4 the time in seconds since the epoch, which must fall inside 1950 to 2049
     * @return the encoded UTCTime
     */
    static byte[] dut(long s4) {
        SimpleDateFormat f4 = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        f4.setTimeZone(TimeZone.getTimeZone("UTC"));
        return dtl(0x17, f4.format(new Date(s4 * 1000)).getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * Builds the DER TbsParticipantInfo that key I signs.
     * The outer SEQUENCE holds exactly five elements, from the bs3/ddrb.smali g read.
     * They are the X500Name, the vendor INTEGER, the validity SEQUENCE, the identity
     * SubjectPublicKeyInfo and the GeneralNames. Nothing precedes the X500Name.
     * The X500Name holds one RDN with the attribute 2.5.4.3 and a PrintableString value, as
     * bs3/ddrb.smali builds it with DERPrintableString.
     * The GeneralNames holds one uniformResourceIdentifier, the implicit primitive tag 0x86.
     * @param inst the registration id, which becomes the common name
     * @param jpk the X.509 SubjectPublicKeyInfo of the identity key
     * @param nb the not_before time in seconds since the epoch
     * @param na the not_after time in seconds since the epoch
     * @param vid the vendor id
     * @return the DER TbsParticipantInfo
     */
    byte[] tbsp(String inst, byte[] jpk, long nb, long na, long vid) {
        if (!inst.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"))
            throw new IllegalArgumentException("The RCS certificate subject needs a UUIDv4 instance ID");
        byte[] rdn = dtl(0x31, dsq(dtl(0x06, new byte[]{0x55, 0x04, 0x03}),
                dtl(0x13, inst.getBytes(StandardCharsets.US_ASCII))));
        byte[] uri = dtl(0x86, ("tel:" + this.msis).getBytes(StandardCharsets.US_ASCII));
        return dsq(dsq(rdn), dtl(0x02, java.math.BigInteger.valueOf(vid).toByteArray()), dsq(dut(nb), dut(na)), jpk, dsq(uri));
    }

    /**
     * Builds the CreateCertificate request body.
     * Lgrju reads {1: RequestHeader, 3: Lgrke, 4: Lgrkm, 5: Lgrjo}, from the bs6/ddlx.smali
     * method c read. Lgrke carries the signing key beside its signature over the template, the
     * validity pair and the participant block. Lgrkm carries the key being certified beside a
     * proof over the auth token. Lgrki reads {1: key type enum, 2: key bytes}. ddlx.c writes
     * the internal value 3, and bs4/grkz.smali method c maps that to the wire value 1, so this
     * build writes 1. Lgkdl is google.protobuf.Timestamp, so each validity bound writes its
     * seconds and omits the nanos. Lgrjo carries the ACS identity proof, with field 1 the DER
     * signature and field 2 its expiry.
     * @param tok the verified auth token, which rides in Lgqwm field 6
     * @param k1 the X.509 SubjectPublicKeyInfo of the key being certified
     * @param k2 the X.509 SubjectPublicKeyInfo of the key that signed the template
     * @param sig the signature over the TbsParticipantInfo, made with the k2 private half
     * @param prf the signature over the auth token, made with the k1 private half
     * @param nb the not_before time in seconds since the epoch
     * @param na the not_after time in seconds since the epoch
     * @param inst the local registration id, which becomes the subject common name
     * @param vid the vendor id
     * @param tbs the DER TbsParticipantInfo
     * @param prof the DER signature out of the ACS signedEncryptionIdentityProof
     * @param pex the expiry that rode in front of that signature, in seconds since the epoch
     * @return the serialized Lgrju
     */
    byte[] ccert(byte[] tok, byte[] k1, byte[] k2, byte[] sig, byte[] prf, long nb, long na, String inst, long vid, byte[] tbs, byte[] prof, long pex) {
        Pbw a4 = new Pbw();
        a4.num(1, 1L);
        a4.raw(2, k2);
        Pbw b4 = new Pbw();
        b4.num(1, nb);
        Pbw c4 = new Pbw();
        c4.num(1, na);
        Pbw d4 = new Pbw();
        d4.raw(1, b4.out());
        d4.raw(2, c4.out());
        Pbw e4 = new Pbw();
        e4.str(1, this.msis);
        e4.str(2, inst);
        e4.num(3, vid);
        e4.raw(4, tbs);
        Pbw f4 = new Pbw();
        f4.raw(1, a4.out());
        f4.raw(2, sig);
        f4.raw(4, d4.out());
        f4.raw(5, e4.out());
        Pbw g4 = new Pbw();
        g4.num(1, 1L);
        g4.raw(2, k1);
        Pbw h4 = new Pbw();
        h4.raw(3, g4.out());
        h4.raw(4, prf);
        Pbw j4 = new Pbw();
        j4.raw(1, prof);
        j4.num(2, pex);
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        p4.raw(3, f4.out());
        p4.raw(4, h4.out());
        p4.raw(5, j4.out());
        return p4.out();
    }

    /**
     * Writes a bytes field when it holds data, as the proto3 encoder in Bugle does.
     * @param p4 the writer
     * @param fd the field number
     * @param b4 the value
     */
    private static void opt(Pbw p4, int fd, byte[] b4) {
        if (b4.length > 0) {
            p4.raw(fd, b4);
        }
    }

    /**
     * Builds the Lgqfb group state that Create and Apply carry.
     * Field order and sources follow bs2/dcjs.smali:7068-7134 and bs6/dbyq.smali:599-679.
     * @param cw the commit wrap, empty on Create
     * @param wel the MLS Welcome, or empty
     * @param gi the GroupInfo
     * @param ea the epoch authenticator
     * @param f5 the ratchet tree, or empty
     * @return the serialized Lgqfb {1 cw, 2 wel, 3 gi, 4 ea, 5 f5}, with empty fields left out
     */
    static byte[] gfb(byte[] cw, byte[] wel, byte[] gi, byte[] ea, byte[] f5) {
        Pbw p4 = new Pbw();
        opt(p4, 1, cw);
        opt(p4, 2, wel);
        opt(p4, 3, gi);
        opt(p4, 4, ea);
        opt(p4, 5, f5);
        return p4.out();
    }

    /**
     * Builds one Lgqdy control message.
     * Lgqdy reads {1: string message id, 2: Lgqea, 3: bytes previous epoch authenticator}.
     * Lgqea reads {2: Lgqfb, 4: Lgqec {1: bool}} (bs6/dbyq.smali:550-576).
     * @param mid the control message id, or empty to leave field 1 out
     * @param fb the serialized Lgqfb
     * @param pea the previous epoch authenticator, or empty
     * @return the serialized Lgqdy
     */
    static byte[] mdy(String mid, byte[] fb, byte[] pea) {
        Pbw e4 = new Pbw();
        e4.bit(1, true);
        Pbw a4 = new Pbw();
        a4.raw(2, fb);
        a4.raw(4, e4.out());
        Pbw p4 = new Pbw();
        if (!mid.isEmpty()) {
            p4.str(1, mid);
        }
        p4.raw(2, a4.out());
        opt(p4, 3, pea);
        return p4.out();
    }

    /**
     * Builds the CreateMlsConversation request body for a new 1:1 group.
     * Lgqeg reads {1: RequestHeader, 3: Lgqvh Id, 6: Lgqdy} (bs6/dbyq.smali:213-743).
     * The header and the peer use the RCS scope with no field 10, 16 or 202.
     * @param tok the verified RCS auth token
     * @param ph the peer msisdn
     * @param mid the control message id
     * @param fb the serialized Lgqfb with no commit wrap
     * @return the serialized Lgqeg
     */
    byte[] cmc(byte[] tok, String ph, String mid, byte[] fb) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        p4.raw(3, dsta(ph));
        p4.raw(6, mdy(mid, fb, new byte[0]));
        return p4.out();
    }

    /**
     * Builds the GetMlsGroupInfo request body for a 1:1 group.
     * Lgqeo reads {1: RequestHeader, 2: Lgqvh Id, 3: Lgqem} (bs6/dbyy.smali:520-736), and this body has no field 3.
     * @param tok the verified RCS auth token
     * @param ph  the peer msisdn
     * @return the serialized Lgqeo
     */
    byte[] gmib(byte[] tok, String ph) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        p4.raw(2, dsta(ph));
        return p4.out();
    }

    /**
     * Reads the server era from a GetMlsGroupInfo answer (bs6/dbvh.smali:5-49).
     * @param b4 the unframed Lgqeq answer
     * @return the era from Lgqeq f7 Lgqem f1 when f7 is set, else Lgqeq f2
     * @throws IOException when the answer doesn't decode
     */
    static long gera(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        long e4 = 0L;
        byte[] m4 = null;
        while (r4.more()) {
            r4.next();
            if (r4.fld == 2 && r4.wt == 0) {
                e4 = r4.vi();
            } else if (r4.fld == 7 && r4.wt == 2) {
                m4 = r4.blob();
            } else {
                r4.skip();
            }
        }
        if (m4 == null) {
            return e4;
        }
        Pbr l4 = new Pbr(m4);
        while (l4.more()) {
            l4.next();
            if (l4.fld == 1 && l4.wt == 0) {
                return l4.vi();
            }
            l4.skip();
        }
        return 0L;
    }

    /**
     * Builds the ApplyMlsControlMessage request body for a commit in an existing group.
     * Lgqdu reads {1: RequestHeader, 2: Lgqvh Id, 3: Lgqdy} (bs6/dbyn.smali:874-959).
     * @param tok the verified RCS auth token
     * @param ph the peer msisdn
     * @param mid the control message id
     * @param fb the serialized Lgqfb with the commit wrap in field 1
     * @param pea the epoch authenticator of the epoch before the commit
     * @return the serialized Lgqdu
     */
    byte[] amc(byte[] tok, String ph, String mid, byte[] fb, byte[] pea) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, APP));
        p4.raw(2, idp(ph, APP));
        p4.raw(3, mdy(mid, fb, pea));
        return p4.out();
    }

    /**
     * Reads every claimed key package out of a ClaimKeyPackages answer.
     * Lgrjs reads {1: ResponseHeader, 2: repeated Lgrjy}, Lgrjy reads {1: Lgqvh Id,
     * 2: repeated Lgrlb} and Lgrlb carries one bytes field.
     * @param b4 the unframed response body
     * @return every key package blob, in wire order
     * @throws IOException when the body does not decode
     */
    static java.util.ArrayList<byte[]> ckps(byte[] b4) throws IOException {
        java.util.ArrayList<byte[]> o4 = new java.util.ArrayList<>();
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 2 && r4.wt == 2) {
                Pbr y4 = new Pbr(r4.blob());
                while (y4.more()) {
                    y4.next();
                    if (y4.fld == 2 && y4.wt == 2) {
                        byte[] k4 = fld(y4.blob(), 1);
                        if (k4 != null) {
                            o4.add(k4);
                        }
                    } else {
                        y4.skip();
                    }
                }
            } else {
                r4.skip();
            }
        }
        return o4;
    }

    /**
     * Reads the certificate and its issuing chain out of a CreateCertificate answer.
     * Lgrjw reads {1: ResponseHeader, 3: bytes, 4: repeated bytes}, so field 3 holds the leaf
     * and every field 4 entry holds one chain certificate.
     * @param b4 the unframed response body
     * @return the leaf first, then every chain certificate in wire order
     * @throws IOException when the body does not decode, or when it carries no leaf
     */
    static java.util.ArrayList<byte[]> ccrt(byte[] b4) throws IOException {
        java.util.ArrayList<byte[]> o4 = new java.util.ArrayList<>();
        byte[] lf = null;
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 3 && r4.wt == 2) {
                lf = r4.blob();
            } else if (r4.fld == 4 && r4.wt == 2) {
                o4.add(r4.blob());
            } else {
                r4.skip();
            }
        }
        if (lf == null) {
            throw new IOException("CreateCertificate answered " + b4.length + " bytes with no leaf certificate");
        }
        o4.add(0, lf);
        return o4;
    }

    /**
     * Builds the LookupRegistered request body.
     * Field 1 is the request header, field 2 repeats one Id per msisdn, and field 3 asks the
     * server to include the capability set of each record.
     * @param ph the msisdns to look up
     * @param tok the auth token for the header, or null to send none
     * @return the serialized Lgqqj
     */
    byte[] lrbody(String[] ph, byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, ahdr(UUID.randomUUID().toString(), tok));
        for (String s4 : ph) {
            p4.raw(2, idp(s4));
        }
        p4.bit(3, true);
        return p4.out();
    }

    /**
     * Calls LookupRegistered for one or more msisdns.
     * @param ph the msisdns to look up
     * @param tok the auth token for the header, or null to send none
     * @return the raw response, which the caller reads with gst and pay
     * @throws IOException when the transport fails
     */
    Http.Rsp lookupReg(String[] ph, byte[] tok) throws IOException {
        return rpc(REG, "LookupRegistered", lrbody(ph, tok));
    }

    /**
     * Builds the Verify request body.
     * @param otp the code
     * @param tok the unverified token
     * @return the serialized request
     */
    byte[] vbody(String otp, byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, RAP));
        p4.str(2, otp);
        return p4.out();
    }

    /**
     * Sends a Verify call.
     * @param otp the code
     * @param tok the unverified token
     * @return the raw response
     * @throws IOException when the transport fails
     */
    Http.Rsp verify(String otp, byte[] tok) throws IOException {
        return rpc(REG, "Verify", vbody(otp, tok));
    }

    /**
     * Builds the Unregister request of one registration.
     * Bugle bs6/dghy.smali apply and bs6/dglc.smali c build Lgqtu with field 1 the request
     * header and field 4 the enum value 1. The header token names the record to drop.
     * @param tok the registration token of the record
     * @return the serialized Lgqtu
     */
    byte[] ubody(byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, khdr(UUID.randomUUID().toString(), tok, RAP));
        p4.num(4, 1);
        return p4.out();
    }

    private Cid cd;

    private byte[] rht;

    private byte[] pks;

    /**
     * Sets the PublicPreKeySets that RegisterData carries in field 28.
     * @param b4 the serialized sets, or null to leave field 28 out
     */
    void pks(byte[] b4) {
        this.pks = b4;
    }

    /**
     * Sets the client ID used for signing.
     * @param c4 the client ID
     * @return this client
     */
    Tgm sig(Cid c4) {
        this.cd = c4;
        return this;
    }

    /**
     * Encodes a byte string w/ a 4 byte little endian length prefix.
     * @param b4 the bytes, or null for an empty string
     * @return the encoded bytes
     */
    static byte[] dfc(byte[] b4) {
        int n4 = b4 == null ? 0 : b4.length;
        byte[] o4 = new byte[n4 + 4];
        o4[0] = (byte) n4;
        o4[1] = (byte) (n4 >>> 8);
        o4[2] = (byte) (n4 >>> 16);
        o4[3] = (byte) (n4 >>> 24);
        if (n4 > 0) {
            System.arraycopy(b4, 0, o4, 4, n4);
        }
        return o4;
    }

    /**
     * Encodes an int w/ a 4 byte little endian length prefix.
     * @param v4 the value
     * @return the encoded bytes
     */
    static byte[] dfd(int v4) {
        return new byte[]{4, 0, 0, 0, (byte) v4, (byte) (v4 >>> 8),
                (byte) (v4 >>> 16), (byte) (v4 >>> 24)};
    }

    /**
     * Encodes a long w/ a 4 byte little endian length prefix.
     * @param v8 the value
     * @return the encoded bytes
     */
    static byte[] dfe(long v8) {
        byte[] o4 = new byte[12];
        o4[0] = 8;
        for (int n4 = 0; n4 < 8; n4++) {
            o4[4 + n4] = (byte) (v8 >>> (n4 * 8));
        }
        return o4;
    }

    /**
     * Builds the message the RegisterRefresh signature covers.
     * @param ts the time in epoch seconds
     * @return the message bytes
     */
    byte[] rfmsg(long ts) {
        byte[] kb = new byte[this.pubkey.length + 1];
        kb[0] = 5;
        System.arraycopy(this.pubkey, 0, kb, 1, this.pubkey.length);
        byte[][] p9 = {
            dfc(RIP.getBytes(StandardCharsets.UTF_8)),
            dfd(PHONE),
            dfc(this.msis.getBytes(StandardCharsets.UTF_8)),
            dfc(this.fcm.getBytes(StandardCharsets.UTF_8)),
            dfc(null),
            dfc(null),
            dfd(1),
            dfc(kb),
            dfe(ts)
        };
        int n4 = 0;
        for (byte[] b4 : p9) {
            n4 += b4.length;
        }
        byte[] o4 = new byte[n4];
        int at = 0;
        for (byte[] b4 : p9) {
            System.arraycopy(b4, 0, o4, at, b4.length);
            at += b4.length;
        }
        return o4;
    }

    /**
     * Builds a signed refresh request with the attestation timestamp.
     * @param ts the attestation time in epoch microseconds
     * @return the protobuf request bytes
     * @throws IOException when signing fails, without sending the request
     */
    byte[] rfbody(long ts) throws IOException {
        Pbw p4 = new Pbw();
        p4.raw(1, refreshHeader(khdr(UUID.randomUUID().toString(), this.rht, RAP)));
        p4.raw(2, id());
        p4.num(3, ts);
        byte[] m4 = rfmsg(ts);
        RcsClient.p("refresh: signing " + m4.length + " message bytes");
        p4.raw(4, this.cd.xsig(m4));
        p4.raw(13, rgData());
        return p4.out();
    }

    /**
     * Messages (fork): the RegisterRefresh request header names the caller: the line's Id (field 10, the way
     * other calls' headers carry it). Without it the refresh of the app RCS registration was refused with
     * "The caller does not have permission".
     * @param header the serialized header from khdr
     * @return the header w/ the caller Id appended
     */
    byte[] refreshHeader(byte[] header) {
        Pbw p4 = new Pbw();
        p4.raw(10, id());
        byte[] tail = p4.out();
        byte[] out = java.util.Arrays.copyOf(header, header.length + tail.length);
        System.arraycopy(tail, 0, out, header.length, tail.length);
        return out;
    }

    /**
     * Sends a signed registration refresh.
     * @param ts the attestation time in epoch microseconds
     * @return the HTTP response with gRPC trailers
     * @throws IOException when signing or transport fails, without changing the registration
     */
    Http.Rsp rfr(long ts) throws IOException {
        return rpc(REG, "RegisterRefresh", rfbody(ts));
    }

    /**
     * Sends a text through SendMessageExpress.
     * @param selfIdBytes the serialized sender Id
     * @param toPhone     the recipient number
     * @param text        the message text
     * @param authTok      the auth token, or null
     * @return the raw response
     * @throws IOException when the transport fails
     */
    Http.Rsp sendMsgExpress(byte[] selfIdBytes, String toPhone, String text, byte[] authTok) throws IOException {
        return rpc(MSG, "SendMessageExpress", sendMsgBody(selfIdBytes, idw(PHONE, toPhone), text, "text/plain", authTok));
    }

    /**
     * Builds the PullMessages request body.
     * bs6/gqqv.smali declares exactly one field, number 1, a message with explicit
     * presence mapping to c:Lgqwm. So the whole request is the RequestHeader alone, and
     * the self id travels nowhere.
     * @param tok the verified auth token, which rides in Lgqwm field 6
     * @return the serialized Lgqqv
     */
    byte[] pullBody(byte[] tok) {
        Pbw p4 = new Pbw();
        p4.raw(1, ahdr(UUID.randomUUID().toString(), tok));
        return p4.out();
    }

    /**
     * Asks the server for every queued inbound message.
     * @param tok the verified auth token
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp pullMsg(byte[] tok) throws IOException {
        return rpc(MSG, "PullMessages", pullBody(tok));
    }

    /**
     * Builds the AckMessages request body.
     * bs9/gqod.smali declares field 1 as the RequestHeader Lgqwm and field 2 as a
     * repeated string, which carries one queued message id per entry.
     * @param tok the verified auth token, which rides in Lgqwm field 6
     * @param ids the message ids taken out of the pull answer
     * @return the serialized Lgqod
     */
    byte[] ackBody(byte[] tok, java.util.List<String> ids) {
        Pbw p4 = new Pbw();
        p4.raw(1, ahdr(UUID.randomUUID().toString(), tok));
        for (String s4 : ids) {
            p4.str(2, s4);
        }
        return p4.out();
    }

    /**
     * Acks the named inbound messages, so the server drops them from the queue.
     * Without this call PullMessages answers with the same message on every run.
     * @param tok the verified auth token
     * @param ids the message ids to drop
     * @return the raw response, whose grpc-status header carries the real verdict
     * @throws IOException when the call fails on the wire
     */
    Http.Rsp ackMsg(byte[] tok, java.util.List<String> ids) throws IOException {
        return rpc(MSG, "AckMessages", ackBody(tok, ids));
    }

    /**
     * Sends a Bind call.
     * @param selfIdBytes the serialized Id to bind
     * @param authTok      the auth token, or null
     * @return the raw response
     * @throws IOException when the transport fails
     */
    Http.Rsp bind(byte[] selfIdBytes, byte[] authTok) throws IOException {
        Pbw p4 = new Pbw();
        p4.raw(1, selfIdBytes);
        p4.raw(3, anonHdr(UUID.randomUUID().toString(), authTok));
        return rpc(MSG, "Bind", p4.out());
    }

    /**
     * Finds a length-delimited field in a message.
     * @param body the message
     * @param want the field number
     * @return the field bytes, or null when absent
     * @throws IOException when the message doesn't parse
     */
    static byte[] fld(byte[] body, int want) throws IOException {
        Pbr r4 = new Pbr(body);
        while (r4.more()) {
            r4.next();
            if (r4.fld == want && r4.wt == 2) {
                return r4.blob();
            }
            r4.skip();
        }
        return null;
    }

    /**
     * Builds the Register request body.
     * @return the serialized request
     */
    byte[] rbody() {
        return rbody(null);
    }

    /**
     * Builds the Register request body.
     * @param ov the RegisterData to send, or null for the default
     * @return the serialized request
     */
    byte[] rbody(byte[] ov) {
        Pbw p4 = new Pbw();
        p4.raw(6, hdr(UUID.randomUUID().toString()));
        p4.raw(10, id());
        p4.raw(18, ov != null ? ov : rgData());
        if (!this.tok.isEmpty()) {
            Pbw tk = new Pbw();
            tk.str(1, this.tok);
            tk.num(2, 1L);
            p4.raw(26, tk.out());
        }
        return p4.out();
    }

    /**
     * Sends a Register call w/ a given RegisterData.
     * @param ov the RegisterData, or null for the default
     * @return the raw response
     * @throws IOException when the transport fails
     */
    Http.Rsp regov(byte[] ov) throws IOException {
        return rpc(REG, "Register", rbody(ov));
    }

    /**
     * Reads the registration id from a Register response.
     * @param b4 the response message, or null
     * @return the id, or 0 when absent
     * @throws IOException when the message doesn't parse
     */
    static long rval(byte[] b4) throws IOException {
        if (b4 == null || b4.length == 0) {
            return 0L;
        }
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                Pbr i4 = new Pbr(r4.blob());
                while (i4.more()) {
                    i4.next();
                    if (i4.fld == 2 && i4.wt == 0) {
                        return i4.vi();
                    }
                    i4.skip();
                }
            } else {
                r4.skip();
            }
        }
        return 0L;
    }

    static final String GNS = "http://www.gsma.com";
    static final String PNS = "urn:rcs:message:replies:";
    static final String ENS = "urn:rcs:message:reactions:emotify:";
    static final String TYP = "application/im-iscomposing+xml";
    static final String IMD = "message/imdn+xml";
    static final String JMS = "instantmessaging-pa-jms-us.googleapis.com";

    /**
     * Gets the Tachygram host of a line from its ACS config (the ImUrl region host).
     * @param ms the line number
     * @return the host, {@code JMS} when the config names none
     */
    static String jms(String ms) {
        String h4 = bare(RcsClient.CTX.getSharedPreferences(Cid.PRF, 0).getString("acs_imh_" + ms, ""));
        return h4.isEmpty() ? JMS : h4;
    }

    /**
     * Posts a unary gRPC call to the Tachygram host of a line with the same headers as rpc.
     * @param ms   the line number
     * @param svc  the service name
     * @param mth  the method name
     * @param body the serialized request, without the gRPC frame
     * @return the raw response
     * @throws IOException when the call fails on the wire
     */
    static Http.Rsp jpost(String ms, String svc, String mth, byte[] body) throws IOException {
        return hpost(jms(ms), svc, mth, body);
    }

    /**
     * Posts a unary gRPC call to a Tachyon host with the jpost headers.
     * @param host the host name
     * @param svc the service name
     * @param mth the method name
     * @param body the serialized request, without the gRPC frame
     * @return the raw response
     * @throws IOException when the call fails on the wire
     */
    static Http.Rsp hpost(String host, String svc, String mth, byte[] body) throws IOException {
        LinkedHashMap<String, String> hd = Http.gh(RcsClient.TGKEY, PKG, ACERT);
        hd.put("Origin", "android-app://" + PKG);
        hd.put("Sec-X-Google-Grpc", "1");
        hd.put("te", "trailers");
        hd.put("grpc-encoding", "identity");
        hd.put("grpc-accept-encoding", "identity");
        Http.Rsp r4 = H2.post("https://" + host + "/" + svc + "/" + mth, hd, fr5(body), "application/grpc",
                "grpc-java/1.62.2", 30000);
        RcsClient.p("tachygram: " + mth + " answered " + r4.code + " grpc-status " + gst(r4));
        return r4;
    }

    /**
     * Builds the error text of a refused call, with the server's message when it sends one.
     * @param mth the method name
     * @param r4 the raw response
     * @return the error text
     */
    static String why(String mth, Http.Rsp r4) {
        return mth + ": HTTP " + r4.code + ", gRPC " + gst(r4) + xtr(r4);
    }

    private static final String VB = "google.internal.communications.instantmessaging.v1.";
    private static final java.util.regex.Pattern GP = java.util.regex.Pattern.compile("(?:gRPC|grpc-status) (-?\\d{1,9})");
    private static final java.util.regex.Pattern TP = java.util.regex.Pattern.compile("TachyonError (\\d{1,9})");
    private static final java.util.regex.Pattern MP = java.util.regex.Pattern.compile("MlsError (\\d{1,9})");
    private static final java.util.regex.Pattern HP = java.util.regex.Pattern.compile("HTTP (\\d{1,9})");
    private static final java.util.regex.Pattern AP = java.util.regex.Pattern.compile("autoconfiguration (?:failed \\d+ times for .*?|for .*? waits for the server retry-after(?:, carrier \".*?\")?), next try in (\\d+) s(?:, last error: (.+))?", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern CP = java.util.regex.Pattern.compile("waits for the carrier retry-after on every step, carrier \"([^\"]*)\", next try in (\\d+) s");
    private static final java.util.regex.Pattern SP = java.util.regex.Pattern.compile("autoconfiguration returned none.*? \\[carrier \"([^\"]*)\", next try in (\\d+) s, steps: (.+)\\]$", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern NP = java.util.regex.Pattern.compile("autoconfiguration returned none \\((.+)\\)");
    private static final java.util.regex.Pattern XP = java.util.regex.Pattern.compile("^(?:pull failed: )?[A-Za-z0-9_.$]+(?:Exception|Error)(?::.*)?$", java.util.regex.Pattern.DOTALL);
    private static final String[] GN = {"Done", "Cancelled", "Unknown error", "Request refused as invalid", "Timed out",
        "Not found", "Already exists", "Not allowed", "Limit reached", "Not ready for this request",
        "Interrupted, try again", "Value out of range", "Not supported", "Google server error",
        "Service unavailable", "Data lost", "Not signed in"};

    /**
     * Reads the Show raw errors switch.
     * @param cx any context
     * @return true when error text should carry the raw text after the friendly name
     */
    static boolean raw(android.content.Context cx) {
        return cx.getSharedPreferences(Cid.PRF, 0).getBoolean("rawerr", false);
    }

    /**
     * Reads the grpc-message header of an answer and undoes its percent escapes.
     * @param r4 the answer
     * @return the message, an empty string when the header is absent, a bad escape stays as it came
     */
    static String gmsg(Http.Rsp r4) {
        byte[] s4 = Cid.nz(r4.hd("grpc-message")).getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream o4 = new ByteArrayOutputStream();
        int n4 = 0;
        while (n4 < s4.length) {
            int hi = n4 + 2 < s4.length && s4[n4] == '%' ? Character.digit(s4[n4 + 1], 16) : -1;
            int lo = hi < 0 ? -1 : Character.digit(s4[n4 + 2], 16);
            if (lo < 0) {
                o4.write(s4[n4]);
                n4++;
            } else {
                o4.write(hi << 4 | lo);
                n4 += 3;
            }
        }
        return new String(o4.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Reads the grpc-status-details-bin trailer, a google.rpc.Status, of an answer.
     * @param r4 the answer
     * @return the status message at index 0 and the reason of the first ErrorInfo at index 1, each empty when absent
     * @throws IOException when the trailer doesn't parse
     * @throws IllegalArgumentException when the trailer isn't base64
     */
    static String[] gdet(Http.Rsp r4) throws IOException {
        String v4 = Cid.nz(r4.hd("grpc-status-details-bin")).trim();
        String[] o4 = {"", ""};
        if (v4.isEmpty()) return o4;
        Pbr p5 = new Pbr(Base64.decode(v4 + "===".substring(0, (4 - v4.length() % 4) % 4), Base64.DEFAULT));
        while (p5.more()) {
            p5.next();
            if (p5.fld == 2 && p5.wt == 2) {
                o4[0] = new String(p5.blob(), StandardCharsets.UTF_8);
            } else if (p5.fld == 3 && p5.wt == 2) {
                byte[] a4 = p5.blob();
                byte[] ty = fld(a4, 1);
                byte[] vl = fld(a4, 2);
                byte[] rs = ty == null || vl == null || !new String(ty, StandardCharsets.UTF_8).endsWith("google.rpc.ErrorInfo") ? null : fld(vl, 1);
                if (rs != null && o4[1].isEmpty()) o4[1] = new String(rs, StandardCharsets.UTF_8);
            } else {
                p5.skip();
            }
        }
        return o4;
    }

    /**
     * Builds the raw error tail of an answer: the server message, the TachyonError, the MlsError, and the status details.
     * @param r4 the answer
     * @return text that starts with a comma and a space, empty when the answer has none of them
     */
    static String xtr(Http.Rsp r4) {
        StringBuilder b5 = new StringBuilder();
        String gm = gmsg(r4);
        if (!gm.isEmpty()) b5.append(", ").append(gm);
        try {
            int tc = RcsClient.tce(r4);
            if (tc >= 0) b5.append(", TachyonError ").append(tc);
        } catch (IOException | IllegalArgumentException e4) {
            b5.append(", TachyonError undecoded: ").append(r4.hd(VB + "tachyonerror-bin"));
        }
        try {
            int me = mle(r4);
            if (me >= 0) b5.append(", MlsError ").append(me);
        } catch (IOException | IllegalArgumentException e4) {
            b5.append(", MlsError undecoded: ").append(r4.hd(VB + "mlserror-bin"));
        }
        try {
            String[] d4 = gdet(r4);
            if (!d4[0].isEmpty() && !d4[0].equals(gm)) b5.append(", details: ").append(d4[0]);
            if (!d4[1].isEmpty()) b5.append(", ErrorInfo ").append(d4[1]);
        } catch (IOException | IllegalArgumentException e4) {
            b5.append(", details undecoded: ").append(r4.hd("grpc-status-details-bin"));
        }
        return b5.toString();
    }

    /**
     * Names a TachyonError.
     * @param n4 the wire number
     * @return the friendly name
     */
    static String tcn(int n4) {
        switch (n4) {
            case 2: return "Encryption keys used up";
            case 3: return "Invalid phone number";
            case 4: return "Not registered";
            case 5: return "Registration not accepted";
            case 6: return "Group member not found";
            case 7: return "Number linked to another Google account";
            case 9: return "Google account not found";
            case 10: return "Google account needed";
            case 11: return "Sender not signed in";
            case 12: return "Recipient not found";
            case 13: return "Google account has no primary email";
            case 14: return "Google account mismatch";
            case 15: return "Recipient device not paired";
            case 16: return "One number per Google account";
            case 17: return "Too many contact actions";
            case 18: return "Contact source missing";
            case 19: return "Contact source not found";
            case 20: return "Google email mismatch";
            case 21: return "Several Google accounts found";
            case 22: return "Unregister partly failed";
            case 23: return "User ID not tied to this registration";
            case 24: return "Account restricted (Unicorn)";
            case 25: return "Google account downgraded";
            case 26: return "Too many changes in one request";
            case 27: return "Account restricted (Dasher)";
            case 28: return "Can't add a blocker to a group";
            case 29: return "Recipient not registered";
            case 30: return "Silent sign-in: number not found";
            case 31: return "Silent sign-in conflict";
            case 32: return "Identity proof rejected";
            case 33: return "Can't join group without a contact";
            case 34: return "RCS setup is no longer valid, tap Register";
            case 35: return "Group not found";
            case 36: return "Not a member of this group";
            case 37: return "Group admin only";
            case 38: return "Automatic sign-in restricted";
            case 39: return "Register again";
            case 40: return "Recipient doesn't use RCS";
            case 41: return "Number can't be added, not eligible";
            case 42: return "Number can't be added, synced";
            case 43: return "Number can't be added, reachable";
            case 44: return "Echo of your message failed";
            case 45: return "Group encryption keys missing";
            case 46: return "New group action paused";
            case 47: return "Push token missing";
            case 48: return "Google Play services token missing";
            default: return "Unknown code " + n4;
        }
    }

    /**
     * Names an MlsError.
     * @param n4 the wire number
     * @return the friendly name, or null when the number has none
     */
    static String mln(int n4) {
        switch (n4) {
            case 0: return "Unknown group encryption error";
            case 1: return "Group encryption era is out of date";
            case 2: return "Group encryption epoch is out of date";
            case 3: return "Group epoch check failed";
            case 4: return "Group credential expired";
            case 5: return "Group state out of sync";
            case 6: return "Group update unreadable";
            case 7: return "Group update check failed";
            case 8: return "Group change pending";
            case 9: return "Temporary group encryption error";
            case 10: return "Group encryption not available";
            case 11: return "Group update invalid";
            case 13: return "Group encryption input invalid";
            case 14: return "Group encryption already ended";
            case 15: return "Group control message missing";
            case 16: return "Group encryption state not found";
            case 17: return "Group era limit reached";
            case 18: return "Group epoch limit reached";
            default: return null;
        }
    }

    /**
     * Picks the friendly name for a set of error codes.
     * @param gs the gRPC status, or -1 for none
     * @param tc the TachyonError number, or -1 for none
     * @param me the MlsError number, or -1 for none
     * @param th true when the status details carry the reason SERVER_THROTTLED
     * @param ht the HTTP code
     * @return the friendly name
     */
    static String fnm(int gs, int tc, int me, boolean th, int ht) {
        String mn = me < 0 ? null : mln(me);
        if (mn != null) return mn;
        if (tc > 1) return tcn(tc);
        int g4 = gs <= 0 && ht != 200 ? RcsAuto.hgs(ht) : gs;
        if (g4 == 8) return th ? "Rate limited by Google" : "Limit reached";
        return g4 < 0 ? "No answer from the service" : g4 < GN.length ? GN[g4] : "Unknown code " + g4;
    }

    /**
     * Names the call that an error text came from.
     * @param rw the raw error text
     * @return a label that ends with a colon and a space, empty when the text has no known call
     */
    static String lab(String rw) {
        if (rw.startsWith("pull ")) return "Check for new messages failed: ";
        if (rw.startsWith("RegisterRefresh")) return "Renew failed: ";
        if (rw.startsWith("Register")) return "Register failed: ";
        if (rw.startsWith("Verify")) return "Verify failed: ";
        if (rw.startsWith("Unregister")) return "Unregister failed: ";
        return "";
    }

    /**
     * Turns a raw error text into friendly text, and appends the raw text in parentheses when the switch is on.
     * @param cx any context
     * @param rw the raw error text
     * @return the friendly text, or {@code rw} as it is when the text has no known form
     */
    static String fe(android.content.Context cx, String rw) {
        java.util.regex.Matcher g4 = GP.matcher(rw);
        java.util.regex.Matcher h4 = HP.matcher(rw);
        java.util.regex.Matcher a4 = AP.matcher(rw);
        java.util.regex.Matcher c4 = CP.matcher(rw);
        boolean hg = g4.find();
        int gs = hg ? Integer.parseInt(g4.group(1)) : -1;
        int ht = h4.find() ? Integer.parseInt(h4.group(1)) : 200;
        String fr;
        if (hg && (gs != 0 || ht != 200)) {
            java.util.regex.Matcher t4 = TP.matcher(rw);
            java.util.regex.Matcher m4 = MP.matcher(rw);
            fr = lab(rw) + fnm(gs, t4.find() ? Integer.parseInt(t4.group(1)) : -1,
                    m4.find() ? Integer.parseInt(m4.group(1)) : -1, rw.contains("ErrorInfo SERVER_THROTTLED"), ht);
        } else if (rw.contains("no verification code arrived")) {
            fr = "No verification code arrived";
        } else if (c4.find()) {
            long m5 = (Long.parseLong(c4.group(2)) + 59) / 60;
            fr = (c4.group(1).isEmpty() ? "The carrier" : c4.group(1)) + "'s setup server asked for a wait. Next try in "
                    + (m5 >= 60 ? m5 / 60 + " h " : "") + m5 % 60 + " min.";
        } else if (a4.find()) {
            fr = "Setup retry in " + a4.group(1) + " s" + (a4.group(2) == null ? "" : ", last error: " + a4.group(2));
        } else if (SP.matcher(rw).find()) {
            java.util.regex.Matcher s4 = SP.matcher(rw);
            s4.find();
            long m5 = (Long.parseLong(s4.group(2)) + 59) / 60;
            String who = s4.group(1).isEmpty() ? "the carrier" : s4.group(1);
            String nx = m5 == 0 ? "" : " Next try in " + (m5 >= 60 ? m5 / 60 + " h " : "") + m5 % 60 + " min.";
            fr = s4.group(3).contains("sent no request")
                    ? "RCS setup never reached " + who + ": " + s4.group(3) + "." + nx
                    : (s4.group(1).isEmpty() ? "The carrier" : s4.group(1)) + "'s setup server refused setup: " + s4.group(3) + "." + nx;
        } else if (rw.contains("Register needs the acs rcs token")) {
            java.util.regex.Matcher n4 = NP.matcher(rw);
            fr = "RCS setup returned no token" + (n4.find() ? " (" + n4.group(1) + ")" : "");
        } else if (rw.contains("no registration yet") || rw.contains("RegisterRefresh skipped")) {
            fr = "Register failed";
        } else if (rw.contains("refresh failed")) {
            fr = "Renew failed";
        } else if (rw.contains("rst_stream") || rw.contains("goaway")) {
            fr = "Connection problem";
        } else if (XP.matcher(rw).matches()) {
            fr = rw.contains("UnknownHostException") || rw.contains("SocketTimeoutException") ? "No connection" : "Unexpected error";
        } else {
            return rw;
        }
        return raw(cx) ? fr + " (" + rw + ")" : fr;
    }

    /** Hears a change of who types in one thread. */
    interface TypingListener {
        /**
         * Runs on a background thread after the typing senders of one thread change.
         * @param tid the thread id
         */
        void changed(long tid);
    }

    private static volatile TypingListener TL;
    private static final java.util.HashMap<Long, LinkedHashMap<String, Long>> TYS =
            new java.util.HashMap<>();
    private static final java.util.HashMap<Long, long[]> TSA = new java.util.HashMap<>();
    private static final java.util.concurrent.ScheduledExecutorService TEX =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread th = new Thread(r, "typing");
                th.setDaemon(true);
                return th;
            });
    private static final java.util.regex.Pattern XRA = java.util.regex.Pattern.compile(
            "(?s)^\u200a[^\u200b\u200a]*\u200b([^\u200b]*)\u200b[^\u200b\u200a]*\u200a(.*)\u200a[^\u200b\u200a]*\u200a\\Z",
            java.util.regex.Pattern.UNICODE_CASE);
    private static final java.util.regex.Pattern XRR = java.util.regex.Pattern.compile(
            "(?s)^\u200a[^\u200c\u200a]*\u200c([^\u200c]*)\u200c[^\u200c\u200a]*\u200a(.*)\u200a[^\u200c\u200a]*\u200a\\Z",
            java.util.regex.Pattern.UNICODE_CASE);
    private static final java.util.regex.Pattern SRA = java.util.regex.Pattern.compile(
            "(Loved|Liked|Disliked|Laughed at|Emphasized|Emphasised|Questioned) "
                    + "[\u201c\"](.*)[\u201d\"]", java.util.regex.Pattern.DOTALL);
    /** Messages (fork): an iPhone's emoji reaction text, e.g. Reacted 😹 to “Test”. */
    private static final java.util.regex.Pattern SRE = java.util.regex.Pattern.compile(
            "Reacted (\\S+?) to [\u201c\"](.*)[\u201d\"]", java.util.regex.Pattern.DOTALL);
    /** Messages (fork): an iPhone's removed emoji reaction text, e.g. Removed 😹 from “Test”. */
    private static final java.util.regex.Pattern SRX = java.util.regex.Pattern.compile(
            "Removed (\\S+?) from [\u201c\"](.*)[\u201d\"]", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern SRR = java.util.regex.Pattern.compile(
            "Removed (a heart|a like|a dislike|a laugh|an exclamation mark|an exclamation"
                    + "|a question mark) from [\u201c\"](.*)[\u201d\"]",
            java.util.regex.Pattern.DOTALL);

    /**
     * Sets the one listener that hears typing changes.
     * @param l the listener, or null to clear it
     */
    static void onTyping(TypingListener l) {
        TL = l;
    }

    /**
     * Lists who types in one thread now, and drops each state past its expiry.
     * @param tid the thread id
     * @return the sender addresses, empty when nobody types
     */
    static String[] typing(long tid) {
        long now = System.currentTimeMillis();
        synchronized (TYS) {
            LinkedHashMap<String, Long> m4 = TYS.get(tid);
            if (m4 == null) return new String[0];
            m4.values().removeIf(v -> v <= now);
            if (m4.isEmpty()) TYS.remove(tid);
            return m4.keySet().toArray(new String[0]);
        }
    }

    /**
     * Stores or ends the typing state of one sender, and tells the listener when the set of
     * typing senders changed. An active state ends by itself at its expiry time.
     * @param tid the thread id
     * @param from the sender address
     * @param exp the expiry time in milliseconds, or 0 to end the state
     * @return true when the set of typing senders changed
     */
    /** Messages (fork): when each sender's last message or reaction landed, keyed "thread|sender". */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> LAST_SENT =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Messages (fork): an "is typing" this soon after their message or reaction is dropped as late. */
    private static final long LATE_TYPING_MS = 2000L;

    /**
     * Messages (fork): someone's message or reaction landed, so they are done typing: ends their typing state now
     * (an encrypted message or a reaction ended it only when their phone later sent "idle").
     * @param tid  the thread id
     * @param from the sender address
     */
    static void typingDone(long tid, String from) {
        LAST_SENT.put(tid + "|" + from, System.currentTimeMillis());
        typingPut(tid, from, 0L);
    }

    static boolean typingPut(long tid, String from, long exp) {
        boolean chg;
        synchronized (TYS) {
            LinkedHashMap<String, Long> m4 = TYS.computeIfAbsent(tid, k -> new LinkedHashMap<>());
            Long old = exp > 0 ? m4.put(from, exp) : m4.remove(from);
            if (m4.isEmpty()) TYS.remove(tid);
            chg = exp > 0 ? old == null || old <= System.currentTimeMillis() : old != null;
        }
        if (exp > 0) {
            TEX.schedule(tgrd(() -> texp(tid, from, exp)),
                    Math.max(0L, exp - System.currentTimeMillis()),
                    java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        if (chg) tfire(tid);
        return chg;
    }

    /**
     * Ends one typing state when no later refresh replaced it, and tells the listener.
     * @param tid  the thread id
     * @param from the sender
     * @param exp  the expiry time in epoch ms
     */
    private static void texp(long tid, String from, long exp) {
        boolean hit;
        synchronized (TYS) {
            LinkedHashMap<String, Long> m4 = TYS.get(tid);
            hit = m4 != null && m4.remove(from, exp);
            if (m4 != null && m4.isEmpty()) TYS.remove(tid);
        }
        if (hit) tfire(tid);
    }

    /**
     * Runs the typing listener, when one is set.
     * @param tid the thread id
     */
    private static void tfire(long tid) {
        TypingListener l = TL;
        if (l != null) l.changed(tid);
    }

    /**
     * Wraps a task for the typing executor, which would keep a thrown error inside its future.
     * The wrapper hands the error to the uncaught handler of the thread, so it surfaces raw.
     * @param r the task
     * @return the wrapped task
     */
    private static Runnable tgrd(Runnable r) {
        return () -> {
            try {
                r.run();
            } catch (RuntimeException | Error e4) {
                Thread t4 = Thread.currentThread();
                t4.getUncaughtExceptionHandler().uncaughtException(t4, e4);
            }
        };
    }

    /**
     * Applies one inbound isComposing part when the receive choice of the thread allows it.
     * An active state lasts until lastactive plus refresh. It uses the receipt time when
     * lastactive is absent, and 120 s, the RFC 3994 default, when refresh is absent.
     * @param cx any context
     * @param tid the thread id
     * @param from the sender address
     * @param xml the part body
     * @throws IOException when the part does not parse
     */
    static void typingIn(android.content.Context cx, long tid, String from, byte[] xml)
            throws IOException {
        long[] t4 = typingParse(new String(xml, StandardCharsets.UTF_8));
        if (!typingOn(cx, false, tid)) return;
        // Messages (fork): an "is typing" that comes in right after their message or reaction is a late one
        Long sentAt = LAST_SENT.get(tid + "|" + from);
        if (t4[0] == 1 && sentAt != null && System.currentTimeMillis() - sentAt < LATE_TYPING_MS) return;
        long rf = (t4[1] > 0 ? t4[1] : 120L) * 1000L;
        typingPut(tid, from, t4[0] == 1 ? (t4[2] > 0 ? t4[2] : System.currentTimeMillis()) + rf : 0L);
    }

    /**
     * Reads one RFC 3994 isComposing document.
     * @param xml the document text
     * @return 1 for active or 0 for idle, then the refresh in seconds or 0, then the lastactive
     *         time in milliseconds or 0
     * @throws IOException when the document holds no state, or a refresh or lastactive that
     *         does not parse
     */
    static long[] typingParse(String xml) throws IOException {
        String st = xtag(xml, "state");
        if (st == null) throw new IOException("isComposing without a state: " + xml);
        String rf = xtag(xml, "refresh");
        String la = xtag(xml, "lastactive");
        try {
            return new long[]{"active".equalsIgnoreCase(st) ? 1L : 0L,
                    rf == null ? 0L : Long.parseLong(rf),
                    la == null ? 0L : java.time.OffsetDateTime.parse(la).toInstant().toEpochMilli()};
        } catch (NumberFormatException | java.time.format.DateTimeParseException e4) {
            throw new IOException("isComposing does not parse: " + xml, e4);
        }
    }

    /**
     * Reads the text of the first element with one local name, or null when absent.
     * @param xml the document
     * @param nm  the local element name
     * @return the text, or null when absent
     */
    static String xtag(String xml, String nm) {
        // Messages (fork): only the opening tag is a pattern. One pattern for all of it took hours on a long run of spaces
        java.util.regex.Matcher m4 = XPT.computeIfAbsent(nm, k4 -> java.util.regex.Pattern.compile(
                "<(?:[A-Za-z0-9_.-]+:)?" + k4 + "(?:\\s[^<>]*)?>")).matcher(xml);
        while (m4.find()) {
            int end = xml.indexOf('<', m4.end());
            if (end < 0) return null;
            if (xml.startsWith("</", end)) return xml.substring(m4.end(), end).trim();
        }
        return null;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.regex.Pattern> XPT =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Builds one RFC 3994 isComposing document for text.
     * @param on true for active with a 60 s refresh, false for idle
     * @return the UTF-8 document
     */
    static byte[] typingXml(boolean on) {
        return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<isComposing xmlns=\"urn:ietf:params:xml:ns:im-iscomposing\">"
                + "<state>" + (on ? "active" : "idle") + "</state>"
                + "<contenttype>text/plain</contenttype>"
                + (on ? "<refresh>60</refresh>" : "")
                + "</isComposing>").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Builds the SendMessage body of one typing state.
     * The entry carries field 2 = 36, field 5 = 2, field 23 = {3: 0} and one part of type
     * application/im-iscomposing+xml, with no header.
     * @param to the destination msisdn or 32 hex group id
     * @param grp true when to is a group id
     * @param ms the msisdn of the sending line
     * @param tk the verified auth token
     * @param on true for active, false for idle
     * @return the serialized request
     */
    static byte[] typingBody(String to, boolean grp, String ms, byte[] tk, boolean on) {
        Pbw e4 = new Pbw();
        e4.str(1, RcsMls.mxid(UUID.randomUUID()));
        e4.num(2, 36L);
        e4.num(5, 2L);
        e4.raw(8, RcsAuto.dest(ms, false));
        e4.raw(12, grcd(grcc(TYP, typingXml(on))));
        Pbw c4 = new Pbw();
        c4.num(3, 0L);
        e4.raw(23, c4.out());
        Pbw p4 = new Pbw();
        p4.raw(1, RcsAuto.dest(to, grp));
        p4.raw(2, e4.out());
        p4.raw(3, RcsAuto.head(tk));
        p4.num(15, 0L);
        return p4.out();
    }

    /**
     * Sends one typing state for a thread over plain RCS, in the RCS scope.
     * @param cx any context
     * @param tid the thread id
     * @param on true for active, false for idle
     * @return the raw response
     * @throws IOException when the line has no registration, the chat has no plain RCS route,
     *         or the call fails or answers a nonzero HTTP or grpc status
     */
    static Http.Rsp typingSend(android.content.Context cx, long tid, boolean on) throws IOException {
        Db db = new Db(cx);
        try {
            Tel ln = RcsClient.asub(cx, db, tid);
            byte[] tk = RcsClient.areg(cx.getSharedPreferences(Cid.PRF, 0), ln.msis);
            if (tk == null) throw new IOException("This line has no RCS registration.");
            String to = tdst(cx, db, tid, ln);
            Http.Rsp r4 = jpost(ln.msis, MSG, "SendMessage", typingBody(to, to.matches("[0-9a-f]{32}"), ln.msis, tk, on));
            if (r4.code != 200 || gst(r4) != 0) {
                throw new IOException(why("typing", r4));
            }
            return r4;
        } finally {
            db.close();
        }
    }

    /**
     * Picks the plain RCS destination of a thread for a typing state.
     * An SMS/MMS chat gets none (Messages (fork): encrypted RCS chats get typing too).
     * @throws IOException when the thread has no plain RCS destination
     * @param cx  any context
     * @param db  the store
     * @param tid the thread id
     * @param ln  the line
     * @return the group id or number to send to
     */
    private static String tdst(android.content.Context cx, Db db, long tid, Tel ln) throws IOException {
        if (!plain(db, tid)) throw new IOException("No plain RCS route for typing in thread " + tid);
        String ad = db.addr(tid);
        if (ad.matches("[0-9a-f]{32}")) return ad;
        if (db.grp(tid)) {
            String gi = db.rgid(tid);
            if (gi.isEmpty()) throw new IOException("Group thread " + tid + " has no RCS group id");
            return gi;
        }
        String[] pe = db.rec(tid);
        if (pe.length != 1) throw new IOException("Thread " + tid + " has no single recipient");
        return RcsAuto.nums(cx, ln, pe)[0];
    }

    /**
     * Reports one keystroke in a chat. It sends active at most once per 4000 ms, and sends
     * idle 10 s after the last keystroke. A failed send logs the raw error once and stops
     * the sends of the thread until typingStop.
     * @param cx any context
     * @param tid the thread id
     */
    static void typed(android.content.Context cx, long tid) {
        android.content.Context ac = cx.getApplicationContext();
        long now = System.currentTimeMillis();
        TEX.execute(tgrd(() -> {
            long[] s4 = TSA.computeIfAbsent(tid, k -> new long[3]);
            s4[1] = now;
            TEX.schedule(tgrd(() -> tidl(ac, tid, now)), 10000L,
                    java.util.concurrent.TimeUnit.MILLISECONDS);
            if (s4[2] < 0 || now - s4[0] < 4000L || !typingOn(ac, true, tid) || !plain(ac, tid)) return;
            s4[0] = now;
            s4[2] = tsnd(ac, tid, true) ? 1 : -1;
        }));
    }

    /**
     * Sends idle when no keystroke came after the one at t0 and active went out.
     * @param ac  the app context
     * @param tid the thread id
     * @param t0  the time of the keystroke in epoch ms
     */
    private static void tidl(android.content.Context ac, long tid, long t0) {
        long[] s4 = TSA.get(tid);
        if (s4 == null || s4[1] != t0 || s4[2] != 1) return;
        s4[0] = 0L;
        s4[2] = tsnd(ac, tid, false) ? 0 : -1;
    }

    /**
     * Ends typing in a chat, on send, on a cleared field or on close. It sends idle just when
     * active went out.
     * @param cx any context
     * @param tid the thread id
     */
    static void typingStop(android.content.Context cx, long tid) {
        android.content.Context ac = cx.getApplicationContext();
        TEX.execute(tgrd(() -> {
            long[] s4 = TSA.remove(tid);
            if (s4 != null && s4[2] == 1) tsnd(ac, tid, false);
        }));
    }

    /**
     * Tells whether a thread can carry typing states over plain RCS.
     * @param db the open store
     * @param tid the thread id
     * @return false for a local, encrypted or SMS chat
     */
    private static boolean plain(Db db, long tid) {
        int md = db.mode(tid);
        // Messages (fork): typing states go out in encrypted RCS chats too; other phones send theirs outside the
        // encryption as well, and an encrypted chat showed no typing at all. Only SMS/MMS chats get none.
        return md != Db.SMSMMS;
    }

    /**
     * Tells whether a thread can carry typing states, with a separate store.
     * @param cx any context
     * @param tid the thread id
     * @return the answer of plain
     */
    private static boolean plain(android.content.Context cx, long tid) {
        Db db = new Db(cx);
        try {
            return plain(db, tid);
        } finally {
            db.close();
        }
    }

    /**
     * Sends one typing state and logs a failure raw.
     * @param ac  the app context
     * @param tid the thread id
     * @param on  true for active, false for idle
     * @return true when the send worked
     */
    private static boolean tsnd(android.content.Context ac, long tid, boolean on) {
        try {
            typingSend(ac, tid, on);
            return true;
        } catch (IOException e4) {
            RcsClient.err("typing: " + (on ? "active" : "idle") + " send failed for thread " + tid, e4);
            return false;
        }
    }

    /**
     * Reads whether typing states go out or come in for one chat.
     * @param cx any context
     * @param send true for the send choice, false for the receive choice
     * @param tid the thread id
     * @return the choice of the chat, or the global choice when the chat follows it
     */
    static boolean typingOn(android.content.Context cx, boolean send, long tid) {
        Db db = new Db(cx);
        try {
            String v = db.typingChat(tid, send);
            return v.isEmpty() ? typingGlobal(cx, send) : "1".equals(v);
        } finally {
            db.close();
        }
    }

    /**
     * Reads the global typing choice, on by default.
     * @param cx any context
     * @param send true for the send choice, false for the receive choice
     * @return the choice
     */
    static boolean typingGlobal(android.content.Context cx, boolean send) {
        return cx.getSharedPreferences(Cid.PRF, 0).getBoolean(send ? "typsend" : "typrecv", true);
    }

    /**
     * Stores the global typing choice.
     * @param cx any context
     * @param send true for the send choice, false for the receive choice
     * @param on the choice
     */
    static void typingSet(android.content.Context cx, boolean send, boolean on) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putBoolean(send ? "typsend" : "typrecv", on).apply();
    }

    /**
     * Lists the header triples of one inbound payload.
     * A payload that the server wraps carries the parts in field 101 and the headers in
     * field 13, with the namespace one message deeper. A bare payload carries flat headers in
     * field 2. In a wrapped payload field 2 is the client message id, so it is no header.
     * @param pb the serialized payload
     * @return each header as namespace, name and value
     * @throws IOException when the payload does not decode
     */
    static String[][] headers(byte[] pb) throws IOException {
        java.util.ArrayList<String[]> hs = new java.util.ArrayList<>();
        java.util.ArrayList<byte[]> bf = new java.util.ArrayList<>();
        boolean env = false;
        Pbr r4 = new Pbr(pb);
        while (r4.more()) {
            r4.next();
            if (r4.wt != 2) {
                r4.skip();
                continue;
            }
            int f4 = r4.fld;
            byte[] b4 = r4.blob();
            if (f4 == 101) {
                env = true;
            } else if (f4 == 13) {
                hs.add(htri(b4, true));
            } else if (f4 == 2) {
                bf.add(b4);
            }
        }
        if (!env) {
            for (byte[] b4 : bf) hs.add(htri(b4, false));
        }
        return hs.toArray(new String[0][]);
    }

    /**
     * Reads one header triple, with the namespace nested one message deeper when nest is true.
     * @param b4   the header message
     * @param nest true when the namespace sits one message deeper
     * @return the namespace, name, and value
     * @throws IOException when the message doesn't parse
     */
    private static String[] htri(byte[] b4, boolean nest) throws IOException {
        byte[] ns = fld(b4, 1);
        if (nest && ns != null) ns = fld(ns, 1);
        byte[] nm = fld(b4, 2);
        byte[] vl = fld(b4, 3);
        return new String[]{ns == null ? "" : new String(ns, StandardCharsets.UTF_8),
                nm == null ? "" : new String(nm, StandardCharsets.UTF_8),
                vl == null ? "" : new String(vl, StandardCharsets.UTF_8)};
    }

    /**
     * Reads the first header value with one namespace and name, or null when absent.
     * @param hs the headers
     * @param ns the namespace
     * @param nm the name
     * @return the value, or null when absent
     */
    private static String hval(String[][] hs, String ns, String nm) {
        for (String[] h4 : hs) {
            if (ns.equals(h4[0]) && nm.equalsIgnoreCase(h4[1])) return h4[2];
        }
        return null;
    }

    /**
     * Reads a reaction out of the headers of one inbound message.
     * The GSMA form names the target in Reference-ID with Reference-Type +Reaction,
     * -Reaction, +Custom-Reaction or -Custom-Reaction. For a removal, Reference-ID names the
     * reaction message that added it. The legacy form that Bugle sends names the target in
     * In-Reply-To-Message-Id with Message-Reply-Type message-reaction-add or
     * message-reaction-remove, under urn:rcs:message:reactions: or its emotify namespace.
     * @param hs the headers
     * @param bd the text body
     * @return the target id, the emoji and "1" for a removal or "0" for an add, or null when
     *         the message is no reaction or names no target
     */
    static String[] reaction(String[][] hs, String bd) {
        String ty = hval(hs, GNS, "Reference-Type");
        String tg;
        boolean rem;
        if (ty != null && ty.matches("(?i)[+-](Custom-)?Reaction")) {
            tg = hval(hs, GNS, "Reference-ID");
            rem = ty.startsWith("-");
        } else {
            String ns = RNS;
            String rt = hval(hs, ns, "Message-Reply-Type");
            if (rt == null) {
                ns = ENS;
                rt = hval(hs, ns, "Message-Reply-Type");
            }
            if (rt == null || !rt.matches("(?i)message-reaction-(add|remove)")) return null;
            tg = hval(hs, ns, "In-Reply-To-Message-Id");
            rem = rt.toLowerCase(Locale.ROOT).endsWith("remove");
        }
        if (tg == null || tg.isEmpty()) return null;
        // Messages (fork): an iPhone-worded body ("Reacted ❤️ to “hi”") gives its emoji through the text reader
        String[] worded = smsReaction(bd);
        return new String[]{tg, worded != null ? worded[0] : reactionEmoji(bd), rem ? "1" : "0"};
    }

    /**
     * Reads the reply target out of the headers of one inbound message.
     * @param hs the headers
     * @return the Reference-ID of a GSMA Reply, else the In-Reply-To-Message-Id under
     *         urn:rcs:message:replies:, else an empty string
     */
    static String replyId(String[][] hs) {
        String ty = hval(hs, GNS, "Reference-Type");
        String id = ty != null && ty.equalsIgnoreCase("Reply") ? hval(hs, GNS, "Reference-ID") : null;
        if (id == null) id = hval(hs, PNS, "In-Reply-To-Message-Id");
        return id == null ? "" : id;
    }

    /**
     * Builds a content block that marks its parts as a reply, in both forms Bugle reads.
     * @param tgt the wire id of the message it answers
     * @param ps the serialized Lgrcc parts
     * @return the serialized Lgrcd
     */
    static byte[] replyBlock(String tgt, byte[]... ps) {
        Pbw p4 = new Pbw();
        for (byte[] b4 : ps) p4.raw(1, b4);
        p4.raw(2, grca(GNS, "Reference-ID", tgt));
        p4.raw(2, grca(GNS, "Reference-Type", "Reply"));
        p4.raw(2, grca(PNS, "In-Reply-To-Message-Id", tgt));
        return p4.out();
    }

    /**
     * Cuts the emoji out of a reaction body the way Bugle does.
     * The fallback text wraps the emoji in U+200B, or in U+200C for a removal. The first try
     * reads the first pair of marks before the quote, and the second reads the last pair after
     * it. A body with no marks is a bare emoji.
     * @param bd the text body
     * @return the emoji, or the trimmed body when no pair of marks fits
     */
    static String reactionEmoji(String bd) {
        for (char d4 : new char[]{'\u200b', '\u200c'}) {
            int v2 = bd.indexOf('\u200a', 1);
            int v3 = bd.indexOf(d4) + 1;
            int v4 = v3 > 0 ? bd.indexOf(d4, v3) : -1;
            if (v4 != -1 && v4 < v2) return bd.substring(v3, v4);
            int v0 = bd.lastIndexOf('\u200a', bd.length() - 2);
            int e2 = bd.lastIndexOf(d4);
            int p2 = e2 > 0 ? bd.lastIndexOf(d4, e2 - 1) : -1;
            if (p2 != -1 && v0 < p2) return bd.substring(p2 + 1, e2);
        }
        return bd.trim();
    }

    /**
     * Reads a reaction that Bugle / Crapple's Messages sent as SMS text.
     * @param bd the SMS body
     * @return the emoji, the quoted text and "1" for a removal or "0" for an add, or null when
     *         the body is no reaction text
     */
    static String[] smsReaction(String bd) {
        String t4 = bd.trim();
        for (String s4 : new String[]{bd, t4}) {
            java.util.regex.Matcher x4 = XRA.matcher(s4);
            if (x4.find()) return new String[]{x4.group(1), x4.group(2), "0"};
            x4 = XRR.matcher(s4);
            if (x4.find()) return new String[]{x4.group(1), x4.group(2), "1"};
        }
        java.util.regex.Matcher m4 = SRA.matcher(t4);
        boolean rem = false;
        if (!m4.matches()) {
            m4 = SRR.matcher(t4);
            rem = true;
            if (!m4.matches()) {
                // Messages (fork): the emoji forms an iPhone sends for any emoji reaction
                java.util.regex.Matcher e4 = SRE.matcher(t4);
                if (e4.matches()) return new String[]{e4.group(1), e4.group(2), "0"};
                e4 = SRX.matcher(t4);
                if (e4.matches()) return new String[]{e4.group(1), e4.group(2), "1"};
                return null;
            }
        }
        return new String[]{vemo(m4.group(1)), m4.group(2), rem ? "1" : "0"};
    }

    /**
     * Maps one verb or removal noun of a Crapple reaction text to its emoji.
     * @param vb the verb or noun
     * @return the emoji
     * @throws IllegalArgumentException when no emoji matches
     */
    private static String vemo(String vb) {
        switch (vb) {
            case "Loved": case "a heart": return "\u2764\ufe0f";
            case "Liked": case "a like": return "\ud83d\udc4d";
            case "Disliked": case "a dislike": return "\ud83d\udc4e";
            case "Laughed at": case "a laugh": return "\ud83d\ude02";
            case "Emphasized": case "Emphasised": case "an exclamation":
            case "an exclamation mark": return "\u203c\ufe0f";
            case "Questioned": case "a question mark": return "\u2753";
            default: throw new IllegalArgumentException("no emoji for " + vb);
        }
    }
}
