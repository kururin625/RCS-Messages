// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.content.ContextWrapper;
import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;

/**
 * Core of the RCS client: registration, transports, and the helpers around them.
 */
public class RcsClient {
    static final int GRPN = 5;
    static final String BPKG = "com.google.android.apps.messaging";
    static final String TAG = "rcsc";
    static final String VEND = "goog";
    static final String TGKEY = "AIzaSyCB5sc4sgRVObMraVTM-ymBkANcjiQXcV0";
    static String ACS = "";
    static String ES = "android.es.cape.net";
    static String DEST = "";
    static String BODY = "hello from a google-less rcs client";
    static String FNM = "note.txt";
    static String MIM = "text/plain";
    static String FPT = "";
    static int DUR;
    static String DEV = "";
    static String ERLM = "nai.epc";
    static Context CTX;
    static boolean CLOAK;
    static String DTYP;
    static String RPRO;
    static String RVER;
    static String CVRS;
    static String DGH;
    static String CAPS;
    static String CK;
    static String EVER;
    static String AMETH;
    static String PLMN;
    static String IMSI;
    static boolean VERIF;
    static String SPT;
    static String MTK;
    static String INST = "";
    static boolean INI;
    static String RGX;
    static String RTG = "";
    static String RTX = "";
    static int RK = 1;
    static boolean RON = true;
    static boolean RCL;
    static boolean GLB;
    static String DID = "";
    static volatile int RDG;
    static boolean REM;
    static boolean NOIID;
    static boolean UBAD;
    static String CVEN;
    static String TVEN;
    static String TMOD;
    static String TSWV;
    static String SUB;
    static String IMH = "instantmessaging-pa-jms-us.googleapis.com";
    static String RGH = "";
    static final String RGD = "instantmessaging-pa-us.googleapis.com";
    static final String RUA = "grpc-java/1.62.2";
    static boolean CNSON = true;
    static boolean DGON = true;
    static boolean TSON = true;
    static int DGENV = 1;
    static String DGPKG;
    static boolean DGDUMP;
    static boolean DGHOOK;
    static boolean DGSCAV;
    static boolean DGKEY;
    static boolean DGWAIT;
    static boolean DGCACHE;
    static boolean VBPROP;
    static String DGOP;
    static String DGPERF;
    static boolean VBTRIE;
    static boolean BINDID = true;
    static boolean ISSAT = true;
    static final long RGAP = 3600L;
    static final long AGAP = 900L;
    static final long ATOP = 86400L;
    static final long CPT = 3600000L;
    static final long CPN = 600000L;
    static final String NORP = "Trouble with RCS chats. Try sending without a reply.";
    static final String MWRN = "Not sent, encryption setup failed: ";
    static final long MPW = 86400000L;
    static final int RMAX = 7;
    static final long MRF = 864000L;
    static final long MJT = 960L;
    static final long MXS = 604800L;
    static final long MAG = 2678400L;
    static final long MCX = 2592000L;
    static final long MPF = 5184000L;
    static final int CTMO = 15000;
    static String DGENC;

    /**
     * Writes a line to the app log.
     * @param str the text
     */
    static void p(String str) {
        Info.LOG.put(str);
    }

    /**
     * Writes a titled block of lines to the app log.
     * @param str  the title
     * @param str2 the lines, or null
     */
    static void blk(String str, String str2) {
        p("--- " + str + " ---");
        if (str2 == null || str2.isEmpty()) {
            return;
        }
        // Messages (fork): request and answer bodies can hold sign-in codes, tokens and carrier settings, and the
        // log stays on the phone, so only the status and a few harmless headers are kept; the rest is counted
        int dropped = 0;
        for (String str3 : str2.split("\n", -1)) {
            String line = str3.trim();
            String name = line.indexOf(':') > 0 ? line.substring(0, line.indexOf(':', line.startsWith(":") ? 1 : 0)).toLowerCase(java.util.Locale.ROOT) : "";
            boolean keep = line.startsWith("HTTP/") || line.matches("[1-5][0-9][0-9]( .*)?")
                    || name.equals(":status") || name.equals("grpc-status") || name.equals("grpc-message")
                    || name.equals("content-type") || name.equals("content-length") || name.equals("date")
                    || name.equals("retry-after");
            if (keep) p("  " + str3);
            else if (!line.isEmpty()) dropped++;
        }
        if (dropped > 0) p("  (" + dropped + " more lines not logged)");
    }

    /**
     * Writes an error line w/ the stack trace and its causes to the app log.
     * @param str the text
     * @param th  the failure, or null
     */
    static void err(String str, Throwable th) {
        p("error " + str + (th == null ? "" : "\n" + Log.getStackTraceString(th)));
    }

    /**
     * Picks a string, else the fallback when it's null or empty.
     * @param str  the string
     * @param str2 the fallback
     * @return {@code str}, or {@code str2} when {@code str} is null or empty
     */
    static String pick(String str, String str2) {
        return (str == null || str.isEmpty()) ? str2 : str;
    }

    /**
     * Parses a stored int.
     * @param s4 the text, or null
     * @param d4 the default
     * @return the number, or {@code d4} when {@code s4} is null, empty, or invalid (an invalid one gets logged)
     */
    static int pi(String s4, int d4) {
        if (s4 == null || s4.trim().isEmpty()) {
            return d4;
        }
        try {
            return Integer.parseInt(s4.trim());
        } catch (NumberFormatException e4) {
            err("stored number " + s4 + " has an invalid format, using " + d4, e4);
            return d4;
        }
    }

    /**
     * Parses a stored long.
     * @param s4 the text, or null
     * @param d4 the default
     * @return the number, or {@code d4} when {@code s4} is null, empty, or invalid (an invalid one gets logged)
     */
    static long pl(String s4, long d4) {
        if (s4 == null || s4.trim().isEmpty()) {
            return d4;
        }
        try {
            return Long.parseLong(s4.trim());
        } catch (NumberFormatException e4) {
            err("stored number " + s4 + " has an invalid format, using " + d4, e4);
            return d4;
        }
    }

    /**
     * Tells if an error is a network blip.
     * @param e4 the error
     * @return true for an unknown host, a timeout, or a refused connection
     */
    static boolean net(IOException e4) {
        return e4 instanceof java.net.UnknownHostException || e4 instanceof java.net.SocketTimeoutException
                || e4 instanceof java.net.ConnectException;
    }

    /**
     * Reads a key=value argument from a list.
     * @param strArr the arguments, or null
     * @param str    the key
     * @param str2   the default
     * @return the value, or {@code str2} when the list lacks the key
     */
    static String arg(String[] strArr, String str, String str2) {
        String str3 = str + "=";
        if (strArr != null) {
            for (String str4 : strArr) {
                if (str4 != null && str4.startsWith(str3)) {
                    return str4.substring(str3.length());
                }
            }
        }
        return str2;
    }

    /**
     * Reads the run settings from a key=value argument list.
     * @param strArr the key=value arguments, empty for the UI
     */
    static void ini(String[] strArr) {
        ACS = arg(strArr, "acs", ACS);
        IMH = arg(strArr, "im", IMH);
        ES = arg(strArr, "es", ES);
        DEST = arg(strArr, "to", DEST);
        BODY = arg(strArr, "msg", BODY);
        RTG = arg(strArr, "rtg", RTG);
        RTX = arg(strArr, "rtx", RTX);
        RK = Integer.parseInt(arg(strArr, "rk", "1"));
        RON = !"0".equals(arg(strArr, "on", "1"));
        RCL = "1".equals(arg(strArr, "clr", "0"));
        GLB = "1".equals(arg(strArr, "gl", "0"));
        DID = arg(strArr, "id", DID);
        REM = "1".equals(arg(strArr, "rem", "0"));
        FNM = arg(strArr, "fn", FNM);
        MIM = arg(strArr, "mim", MIM);
        FPT = arg(strArr, "fpt", FPT);
        DUR = Integer.parseInt(arg(strArr, "dur", "0"));
        DEV = arg(strArr, "dev", DEV);
        ERLM = arg(strArr, "eaprlm", ERLM);
        DGON = !"0".equals(arg(strArr, "dg", "1"));
        TSON = "1".equals(arg(strArr, "ts43", "0"));
        DGENV = Integer.parseInt(arg(strArr, "dgenv", "1"));
        DGPKG = arg(strArr, "dgpkg", BPKG);
        DGDUMP = "1".equals(arg(strArr, "dgdump", "0"));
        DGHOOK = "1".equals(arg(strArr, "dghook", "0"));
        DGSCAV = "1".equals(arg(strArr, "dgscav", "0"));
        DGKEY = "1".equals(arg(strArr, "dgkey", "0"));
        DGWAIT = "1".equals(arg(strArr, "dgwait", "0"));
        DGCACHE = "1".equals(arg(strArr, "dgcache", "0"));
        VBPROP = "1".equals(arg(strArr, "vbprop", "0"));
        DGOP = arg(strArr, "dgop", "0");
        DGPERF = arg(strArr, "dgperf", "0");
        VBTRIE = "1".equals(arg(strArr, "vbtrie", "0"));
        BINDID = !"0".equals(arg(strArr, "bindid", "1"));
        ISSAT = !"0".equals(arg(strArr, "issat", "1"));
        DGENC = arg(strArr, "dgenc", "env2");
        String cfg4 = arg(strArr, "cfg", "");
        if (!cfg4.isEmpty()) {
            java.util.LinkedHashMap<String, String> cm4 = new java.util.LinkedHashMap<>();
            for (String pr4 : cfg4.split(";")) {
                int eq4 = pr4.indexOf('=');
                if (eq4 > 0) cm4.put(pr4.substring(0, eq4), pr4.substring(eq4 + 1));
            }
            Dg.CFG = cm4;
        }
        CLOAK = "1".equals(arg(strArr, "cloak", "0"));
        DTYP = arg(strArr, "device_type", "phone");
        RPRO = arg(strArr, "rcs_profile", "");
        RVER = arg(strArr, "rcs_version", "");
        CVRS = arg(strArr, "client_version", "20261013-00.00");
        DGH = arg(strArr, "dgh", "");
        Ts43.APPID = arg(strArr, "tsapp", "ap2014");
        CAPS = arg(strArr, "caps", "");
        CK = arg(strArr, "ck", "");
        EVER = arg(strArr, "ever", "12.0");
        PLMN = arg(strArr, "plmn", "");
        IMSI = arg(strArr, "imsi", "");
        RGH = arg(strArr, "rgh", "");
        VERIF = "1".equals(arg(strArr, "verified", "0"));
        SPT = arg(strArr, "spt", "upi-mvp");
        MTK = arg(strArr, "mtk", "");
        RGX = arg(strArr, "rgx", "");
        NOIID = "1".equals(arg(strArr, "noiid", "0"));
        UBAD = "1".equals(arg(strArr, "ubad", "0"));
        AMETH = arg(strArr, "ameth", "goog-droidguard");
        CVEN = arg(strArr, "client_vendor", "Goog");
        TVEN = arg(strArr, "terminal_vendor", "");
        TMOD = arg(strArr, "terminal_model", "");
        TSWV = arg(strArr, "terminal_sw_version", "");
        Ts43.APPID = arg(strArr, "app", Ts43.APPID);
        Tgm.RAP = Tgm.BAP;
        Tgm.RIP = Tgm.BAP;
        INST = arg(strArr, "inst", "");
        for (String k4 : new String[]{"cap09", "cap16", "cap30"}) {
            String v4 = arg(strArr, k4, null);
            if (v4 != null) {
                CTX.getSharedPreferences(Cid.PRF, 0).edit().putString(k4, v4).commit();
                p("caps: stored " + k4 + " = " + v4);
            }
        }
        if ("1".equals(arg(strArr, "wipe", "0"))) {
            p("wipe: cleared " + Cid.wipe(CTX) + " stored identity keys, the sms role and the appop are untouched");
        }
        if ("1".equals(arg(strArr, "acsclr", "0"))) {
            android.content.SharedPreferences sp4 = CTX.getSharedPreferences("rcsc", 0);
            android.content.SharedPreferences.Editor ed4 = sp4.edit();
            int nk4 = 0;
            for (String k4 : sp4.getAll().keySet()) {
                if (k4.startsWith("acs_tok") || k4.startsWith("acs_ver") || k4.startsWith("acs_proof") || k4.startsWith("acs_atk")
                        || k4.startsWith("acs_val") || k4.startsWith("acs_upd") || k4.startsWith("acs_pui")) {
                    ed4.remove(k4);
                    nk4++;
                }
            }
            ed4.commit();
            p("acs: cleared " + nk4 + " stored provisioning value(s)");
        }
        CNSON = !"0".equals(arg(strArr, "cns", "1"));
    }

    private static final java.util.HashMap<String, Tgm> TGM = new java.util.HashMap<>();

    /**
     * Builds the telephony identity for the line the account holder chose.
     * The stored choice picks the line, so a phone with two active SIMs no longer binds every
     * call to the default subscription.
     * @param cx any context
     * @return the identity bound to the stored subscription, or to the default when none is set
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static Tel tel(Context cx) {
        String s4 = SUB;
        if (s4 == null || s4.isEmpty()) {
            int sb = Tel.dsub(cx);
            s4 = sb < 0 ? null : Integer.toString(sb);
        }
        return new Tel(cx, s4 == null || s4.isEmpty() ? null : s4);
    }

    /**
     * Builds the telephony identity of one named subscription.
     * A thread that carries a line calls this, so a reply leaves on the line that holds the chat.
     * @param cx any context
     * @param sb the subscription id, or a value below zero for the chosen line
     * @return the identity of that subscription, or the chosen line when sb is below zero
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static Tel tsb(Context cx, int sb) {
        return sb < 0 ? tel(cx) : new Tel(cx, String.valueOf(sb));
    }

    /**
     * Finds the active line that answers to one msisdn.
     * The scoped stores key on the msisdn, so a token read maps back to its line through this.
     * @param cx any context
     * @param ms the msisdn in E.164 form
     * @return the identity of that line, or the chosen line when no active line carries the number
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static Tel tms(Context cx, String ms) {
        if (ms != null && !ms.isEmpty()) {
            for (Tel t4 : lns(cx)) {
                if (ms.equals(t4.msis)) {
                    return t4;
                }
            }
        }
        return tel(cx);
    }

    /**
     * Lists one telephony identity for every active subscription.
     * A dual sim phone answers two, and each one holds a separate registration and token.
     * @param cx any context
     * @return the identity of each active line, or the chosen line alone when the platform lists none
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static java.util.List<Tel> lns(Context cx) {
        java.util.ArrayList<Tel> o4 = new java.util.ArrayList<>();
        android.telephony.SubscriptionManager sm = (android.telephony.SubscriptionManager)
                cx.getSystemService(android.telephony.SubscriptionManager.class);
        java.util.List<android.telephony.SubscriptionInfo> ls =
                sm == null ? null : sm.getActiveSubscriptionInfoList();
        if (ls != null) {
            for (android.telephony.SubscriptionInfo s4 : ls) {
                o4.add(new Tel(cx, String.valueOf(s4.getSubscriptionId())));
            }
        }
        if (o4.isEmpty()) {
            o4.add(tel(cx));
        }
        return o4;
    }

    /**
     * States whether an address is the number of one active line of this phone.
     * A group that holds both lines fans each typing state of one line out to the other.
     * @param cx any context
     * @param ad the sender address
     * @return true when an active line carries that number
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static boolean own(Context cx, String ad) {
        for (Tel t4 : lns(cx)) {
            if (ad.equals(t4.msis)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds the Tachygram client of one line and reuses it for every later call.
     * The cache keys on the msisdn, because a dual sim device holds one client per line and
     * the two carry different registrations, tokens and identity keys.
     * It runs checkin and register3 on the first call of a line, so a send never re-registers.
     * @param cx any context
     * @param t4 the telephony identity, for the msisdn
     * @return the client of that line
     * @throws IOException when checkin, register3 or the identity keys fail
     */
    static synchronized Tgm tg(Context cx, Tel t4) throws IOException {
        Tgm.MS = t4.msis;
        Tgm c5 = TGM.get(t4.msis);
        if (c5 != null) {
            return c5;
        }
        Http h4 = new Http();
        Cid c4 = new Cid(cx);
        c4.ready(h4, t4);
        Tgm g4 = new Tgm(IMH, "", t4.msis).apik(TGKEY);
        g4.fcm(c4.fcm(h4));
        g4.inst(c4.iid);
        g4.idk(c4.xpub);
        g4.pub(java.util.Arrays.copyOfRange(c4.xpub, 1, c4.xpub.length));
        g4.lng(Locale.getDefault().toLanguageTag());
        g4.sig(c4);
        TGM.put(t4.msis, g4);
        return g4;
    }

    /**
     * Tells if a line has a built client.
     * @param ms the msisdn
     * @return true when tg built the client of {@code ms}
     */
    static synchronized boolean tgh(String ms) {
        return TGM.containsKey(ms);
    }

    /**
     * Points the next request at app RCS, which is where Jibe keeps the phone registrations.
     * Bugle sends its messaging traffic under that app string, and the server shows a peer
     * just inside the app scope the header names.
     */
    static void mrc() {
        Tgm.RAP = Tgm.APP;
        Tgm.RIP = Tgm.APP;
    }

    /**
     * Reads the credential for the current app scope, w/ no Register (RcsKeep renews registrations).
     * @param cx any context
     * @return the credential bytes for the header field 6
     * @throws IOException when the current scope has no live token
     */
    static byte[] tok(Context cx) throws IOException {
        if (Tgm.APP.equals(Tgm.RAP)) {
            byte[] r4 = Tgm.ctok(cx);
            if (r4 != null) {
                p("tok: using the stored app RCS registration token, " + r4.length + " bytes");
                return r4;
            }
            throw new IOException("no live RCS token for " + Tgm.MS + ", a keep pass renews it");
        }
        byte[] b4 = Tgm.ctok(cx);
        if (b4 == null) {
            throw new IOException("no live registration token for " + Tgm.MS + " under app " + Tgm.RAP + ", a keep pass renews it");
        }
        return b4;
    }

    /**
     * Renews the registration of the current scope w/ RegisterRefresh, and w/ Register when none is stored / the refresh fails w/ TachyonError 4, 5, or 14.
     * @param cx the app context
     * @param g4 the client with the stored signing key
     * @param t4 the selected line
     * @return the new token
     * @throws RegFail     when the server refused the refresh / the Register that followed
     * @throws IOException when the refresh / the Register that followed failed
     */
    static byte[] rfo(Context cx, Tgm g4, Tel t4) throws IOException {
        return rfo(cx, g4, t4, false);
    }

    /**
     * Renews the registration w/ RegisterRefresh, and w/ Register when none is stored / the refresh fails w/ TachyonError 4, 5, or 14 / the Register button asks.
     * @param cx  the app context
     * @param g4  the client with the stored signing key
     * @param t4  the selected line
     * @param frc true for the Register button, which skips the Register back-off gate and registers again after any refresh error
     * @return the new token, or the live token when it isn't expiring yet
     * @throws RegFail     when the server refused the refresh / the Register that followed
     * @throws IOException when the refresh failed / no Register may run yet / the Register failed
     */
    static byte[] rfo(Context cx, Tgm g4, Tel t4, boolean frc) throws IOException {
        return rfo(cx, g4, t4, frc, false);
    }

    /**
     * Renews the registration w/ RegisterRefresh, and w/ Register when none is stored / the refresh fails w/ TachyonError 4, 5, or 14 / the Register button asks.
     * @param cx  the app context
     * @param g4  the client with the stored signing key
     * @param t4  the selected line
     * @param frc true for the Register button, which skips the Register back-off gate and registers again after any refresh error
     * @param fr  true for Bugle's FORCE_REFRESH, which doesn't fall back to the live token when the refresh fails
     * @return the new token, or the live token when it isn't expiring yet and {@code fr} is false
     * @throws RegFail     when the server refused the refresh / the Register that followed
     * @throws IOException when the refresh failed / no Register may run yet / the Register failed
     */
    static byte[] rfo(Context cx, Tgm g4, Tel t4, boolean frc, boolean fr) throws IOException {
        boolean ns = Tgm.crid(cx) == 0L && Cid.nz(cx.getSharedPreferences(Cid.PRF, 0).getString(Tgm.ck("reg_tok"), "")).isEmpty();
        try {
            if (ns) {
                throw new IOException("no stored registration for " + t4.msis + ", RegisterRefresh skipped");
            }
            return rfr(cx, g4, t4);
        } catch (IOException e4) {
            byte[] lv = Tgm.ctok(cx);
            // Messages (fork): under app RCS the server always refuses RegisterRefresh (gRPC 7); the renewal that
            // works is a new sign-in. Keeping the live token here left it to run out, then RCS stayed off until
            // the Register button was tapped. This runs only inside the renewal window before the token ends.
            // It waits for the token's last half hour (one keep pass gap), since a new sign-in drops the old token
            // first and a failed one would otherwise end RCS early.
            long tokenLeft = cx.getSharedPreferences(Cid.PRF, 0).getLong(Tgm.ck("reg_exp"), 0L)
                    - System.currentTimeMillis() / 1000L;
            boolean appRenewal = Tgm.APP.equals(Tgm.RAP) && e4 instanceof RegFail && ((RegFail) e4).grpc == 7
                    && (lv == null || tokenLeft <= RcsKeep.WAIT + 60L);
            if (lv != null && !frc && !fr && !appRenewal) {
                err("refresh: " + t4.msis + " under app " + Tgm.RAP + ", keeping the live token", e4);
                return lv;
            }
            if (net(e4)) {
                throw e4;
            }
            if (appRenewal) p("refresh: " + t4.msis + " under app RCS was refused, signing in again before the token ends");
            if (!ns && !frc && !tre(e4) && !appRenewal) {
                err("refresh: " + t4.msis + " under app " + Tgm.RAP + ", refresh failed w/o TachyonError 4, 5, or 14, Bugle sends no Register for that, the next keep pass refreshes again", e4);
                throw e4;
            }
            android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
            String tk = Tgm.ck("reg_try");
            String nk = Tgm.ck("reg_n");
            long nw = System.currentTimeMillis() / 1000L;
            long lt = sp.getLong(tk, 0L);
            int n = sp.getInt(nk, 0);
            if (nw < lt) {
                lt = nw;
                sp.edit().putLong(tk, lt).commit();
            }
            long at = n == 0 ? 0L : lt + (RGAP << Math.min(n - 1, RMAX));
            // Messages (fork): w/ Automatic retry off, only a Register the user starts tries again
            if (!frc && n > 0 && !sp.getBoolean("rcsauto", true)) {
                throw new IOException((ns ? "no registration yet, " : "refresh failed, ") + n
                        + " failed Register tries, automatic retry is off", e4);
            }
            if (!frc && nw < at) {
                throw new IOException((ns ? "no registration yet, " : "refresh failed, ") + n
                        + " failed Register tries, next Register try in " + (at - nw) + " s", e4);
            }
            err("refresh: " + t4.msis + " under app " + Tgm.RAP + ", registering again", e4);
            try {
                byte[] r4 = rnw(cx, g4, t4);
                if (java.util.Arrays.equals(r4, Tgm.ptk(cx))) {
                    sp.edit().putLong(tk, nw).putInt(nk, n + 1).commit();
                } else {
                    sp.edit().remove(tk).remove(nk).commit();
                }
                return r4;
            } catch (AcsFail e6) {
                throw e6;
            } catch (IOException e5) {
                sp.edit().putLong(tk, nw).putInt(nk, n + 1).commit();
                throw e5;
            }
        }
    }

    /**
     * Tells if a RegisterRefresh error calls for a new Register, like Bugle's dfou.
     * @param e4 the refresh error
     * @return true for a RegFail w/ TachyonError 4 (REGISTRATION_NOT_FOUND), 5 (REGISTRATION_UNAUTHENTICATED), or 14 (GAIA_ID_MISMATCH)
     */
    static boolean tre(IOException e4) {
        if (!(e4 instanceof RegFail)) {
            return false;
        }
        int tc = ((RegFail) e4).tachyon;
        return tc == 4 || tc == 5 || tc == 14;
    }

    /**
     * Renews a registration token with a fresh Register call.
     * The server authenticates the refresh signature and then denies the caller, so a new
     * Register is the renewal that works. Field 34 carries the GMS IID token.
     * Before the Register it drops the saved registration of this scope, so the server keeps one slot.
     * Field 26 carries the ACS RCS token for Id app Bugle, Id app RCS sends none (the server answers gRPC 7 when it's there). An answer with field 2 false
     * holds a token that just Verify takes, so it goes to the pending key and the stored
     * registration stays as it is.
     * The ACS RCS token comes from the stored config while it's still valid, like Bugle's getRcsTachyonAuthToken, and from a new config pass after that.
     * @param cx the app context
     * @param g4 the client with the stored signing key
     * @param t4 the selected line
     * @return the new token, after storing it as the registration or as the pending token
     * @throws IOException when the acs token, attestation, transport or answer checks fail, leaving the cached registration unchanged
     */
    static byte[] rnw(Context cx, Tgm g4, Tel t4) throws IOException {
        android.content.SharedPreferences sq = cx.getSharedPreferences(Cid.PRF, 0);
        String sa = Acs.atk(sq, t4.msis);
        long lf = Acs.left(sq, t4.msis);
        String a6;
        if (!sa.isEmpty() && lf > 0) {
            p("register: " + t4.msis + " reuses the stored acs rcs token, the config refresh is due in " + lf + " s");
            a6 = sa;
        } else {
            Cfg c6;
            try {
                c6 = pacs(cx, t4);
            } catch (IOException e4) {
                if (Acs.atk(sq, t4.msis).isEmpty()) {
                    throw e4;
                }
                err("register: " + t4.msis + " config refresh, using the stored acs rcs token like Bugle", e4);
                c6 = null;
            }
            a6 = c6 == null ? "" : pick(c6.pick(Cfg.AKEY), "");
            if (a6.isEmpty()) {
                a6 = Acs.atk(sq, t4.msis);
                if (!a6.isEmpty()) {
                    p("register: " + t4.msis + " got no new acs rcs token, using the stored one, " + a6.length() + " chars");
                }
            }
        }
        if (a6.isEmpty()) {
            String w4 = Acs.WHY.get();
            java.util.ArrayList<String> st = Acs.STP.get();
            String s6 = "";
            if (!st.isEmpty()) {
                android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
                long nw = System.currentTimeMillis() / 1000L;
                Long ra = Acs.RA.get();
                int n = sp.getInt("acs_n:" + t4.msis, 0);
                long nx = ra != null ? ra - nw
                        : n == 0 ? 0L : sp.getLong("acs_try:" + t4.msis, nw) + abo(n) - nw;
                CharSequence cn = cx.getSystemService(android.telephony.TelephonyManager.class)
                        .createForSubscriptionId(t4.sid).getSimCarrierIdName();
                s6 = " [carrier \"" + (cn == null ? "" : cn) + "\", next try in " + Math.max(nx, 0L) + " s, steps: "
                        + String.join(", ", st) + "]";
            }
            throw new AcsFail("Register needs the acs rcs token for " + t4.msis
                    + ", autoconfiguration returned none" + (w4 == null ? "" : " (" + w4 + ")") + s6, null);
        }
        // Messages (fork): run DroidGuard before the old registration is dropped, so a DroidGuard
        // failure leaves the old registration in place instead of none
        String dgt = DGON ? dgtr(cx, t4, t4.msis) : null;
        String ot = sq.getString(Tgm.ck("reg_tok"), "");
        if (!ot.isEmpty()) {
            try {
                unrg(cx, g4, t4);
            } catch (IOException e4) {
                err("register: " + t4.msis + " the saved registration drop before the new Register did not go through", e4);
            }
        }
        boolean f26 = !Tgm.APP.equals(Tgm.RIP);
        p(f26 ? "register: acs rcs token " + a6.length() + " chars for field 26" : "register: no field 26");
        g4.rtk(f26 ? a6 : "");
        if (DGON) {
            g4.dg(dgt);
        }
        g4.inst(iidt(cx, t4, "register"));
        byte[] bd;
        if (Tgm.APP.equals(Tgm.RAP)) {
            bd = rchk(rgp(cx, "Register", g4.rbody(null)), "Register");
        } else {
            Tgm.WIRE = 0;
            Http.Rsp r4 = g4.regov(null);
            if (r4.code != 200) {
                throw new RegFail("Register HTTP " + r4.code + " " + r4.why, r4.code, -1, -1);
            }
            bd = r4.body;
        }
        byte[] gq = Tgm.fld(bd, 5);
        byte[] nt = gq == null ? null : Tgm.fld(gq, 1);
        if (nt == null) {
            throw new IOException("Register 200 with no token in field 5");
        }
        if (!Tgm.rver(bd)) {
            Tgm.spend(cx, nt);
            return nt;
        }
        Tgm.stok(cx, Tgm.rval(bd), nt, Tgm.vexp(gq), Tgm.vats(bd));
        Tgm.sinst(cx, bd);
        return nt;
    }

    /**
     * Gives the ACS back-off gap after failed passes, like Bugle's provisioning RetryState.
     * @param n4 the failed pass count
     * @return the gap in seconds, 0 when no pass failed
     */
    static long abo(int n4) {
        return n4 == 0 ? 0L : Math.min(AGAP << Math.min(n4 - 1, RMAX), ATOP);
    }

    /**
     * Runs autoconfiguration for a line, w/ the ACS back-off (the Register button skips it, but not the carrier retry-after).
     * @param cx the app context
     * @param t4 the line
     * @return the configuration, or null when ACS returned none
     * @throws IOException when the server retry-after / the back-off wait still runs / autoconfiguration fails
     */
    static Cfg pacs(Context cx, Tel t4) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String tk = "acs_try:" + t4.msis;
        String nk = "acs_n:" + t4.msis;
        String wk = "acs_why:" + t4.msis;
        String lc = sp.getString(wk, "");
        String le = lc.isEmpty() ? "" : ", last error: " + lc;
        long nw = System.currentTimeMillis() / 1000L;
        long lt = sp.getLong(tk, 0L);
        int n = sp.getInt(nk, 0);
        if (nw < lt) {
            lt = nw;
            sp.edit().putLong(tk, lt).commit();
        }
        boolean fr = Cns.FRC.contains(t4.msis);
        long rw = Acs.rwt(cx, t4.msis);
        if (rw > 0 && fr) {
            p("acs: " + t4.msis + " FALLBACK, the Register button goes through the " + rw + " s server retry-after (owner choice, Bugle waits it out)");
        }
        if (rw > 0 && !fr) {
            p("acs: " + t4.msis + " waits " + rw + " s more for the server retry-after, tap Register to go anyway");
            CharSequence cn = cx.getSystemService(android.telephony.TelephonyManager.class)
                    .createForSubscriptionId(t4.sid).getSimCarrierIdName();
            throw new AcsFail("autoconfiguration for " + t4.msis + " waits for the server retry-after, carrier \""
                    + (cn == null ? "" : cn) + "\", next try in " + rw + " s" + le, null);
        }
        long at = n == 0 ? 0L : lt + abo(n);
        if (nw < at && !fr) {
            throw new AcsFail("autoconfiguration failed " + n + " times for " + t4.msis + ", next try in " + (at - nw) + " s" + le, null);
        }
        Mcfg m6 = Mcfg.get(cx, t4);
        Cfg c6;
        try {
            boolean z6 = nacs(cx, t4);
            c6 = prov(cx, t4, z6);
            String w6 = Acs.WHY.get();
            if (!z6 && CNSON && m6.upi() && (c6 == null || pick(c6.pick(Cfg.AKEY), "").isEmpty())
                    && w6 != null && w6.contains("rcs_msisdn_token") && Acs.rwt(cx, t4.msis) <= 0) {
                p("acs: " + t4.msis + " got \"" + w6 + "\", verifying the number and running setup once more");
                c6 = prov(cx, t4, true);
            }
        } catch (IOException e4) {
            if (net(e4)) {
                throw e4;
            }
            sp.edit().putLong(tk, nw).putInt(nk, n + 1).putString(wk, String.valueOf(e4)).commit();
            throw new AcsFail("error running autoconfiguration for " + t4.msis + ": " + e4, e4);
        }
        if (c6 == null || pick(c6.pick(Cfg.AKEY), "").isEmpty()) {
            java.util.ArrayList<String> s5 = Acs.STP.get();
            String w5 = Acs.WHY.get();
            String cs = !s5.isEmpty() ? String.join(", ", s5) : w5 == null ? "" : w5;
            if (!cs.isEmpty()) {
                sp.edit().putString(wk, cs).commit();
            }
            Long ra = Acs.RA.get();
            if (ra == null && !Boolean.TRUE.equals(Acs.GOT.get())) {
                sp.edit().putLong(tk, nw).commit();
                p("acs: " + t4.msis + " sent no request, so the back-off stays at " + n + " passes");
            } else if (ra == null) {
                sp.edit().putLong(tk, nw).putInt(nk, n + 1).commit();
                p("acs: " + t4.msis + " got no rcs token, " + (n + 1) + " failed passes, next pass in " + abo(n + 1) + " s");
            } else {
                p("acs: " + t4.msis + " waits for the server retry-after, " + (ra - nw) + " s, the back-off stays at " + n);
            }
        } else {
            sp.edit().remove(tk).remove(nk).remove(wk).commit();
        }
        return c6;
    }

    /**
     * Renews the registration w/ header app RCS and the given Id app.
     * The token lands under the RCS-scope keys, which the KDS calls read.
     * @param cx the app context
     * @param g4 the client of the line
     * @param t4 the line
     * @param id  the Id app, Tgm.BAP or Tgm.APP
     * @param frc true to skip the Register back-off gate
     * @return the new token bytes
     * @throws IOException when the refresh and the Register that followed both fail
     */
    static synchronized byte[] rrg(Context cx, Tgm g4, Tel t4, String id, boolean frc) throws IOException {
        String ap = Tgm.RAP;
        String ip = Tgm.RIP;
        Tgm.RAP = Tgm.APP;
        Tgm.RIP = id;
        try {
            return rfo(cx, g4, t4, frc);
        } finally {
            Tgm.RAP = ap;
            Tgm.RIP = ip;
        }
    }

    /**
     * Refreshes the RCS registration of a line after gRPC 16, keeping the stored token and the back-offs (Bugle's FORCE_REFRESH in dhbk).
     * @param cx any context
     * @param t4 the line
     * @return the new RCS token bytes
     * @throws IOException when the refresh fails / the Register after TachyonError 4, 5, or 14 fails / no live token got stored
     */
    static synchronized byte[] r16(Context cx, Tel t4) throws IOException {
        String ms = t4.msis;
        String om = Tgm.MS;
        String ap = Tgm.RAP;
        String ip = Tgm.RIP;
        try {
            Tgm g4 = tg(cx, t4);
            mrc();
            p("r16: " + ms + " got gRPC 16, forcing a RegisterRefresh w/ the stored RCS token, back-offs stay");
            rfo(cx, g4, t4, false, true);
        } finally {
            Tgm.MS = om;
            Tgm.RAP = ap;
            Tgm.RIP = ip;
        }
        byte[] tk = areg(cx.getSharedPreferences(Cid.PRF, 0), ms);
        if (tk == null) {
            throw new IOException("error refreshing the RCS registration for " + ms + ": no live token stored");
        }
        p("r16: " + ms + " has a live RCS token again, " + tk.length + " bytes");
        return tk;
    }

    /**
     * Posts one Registration call under app RCS with the headers Bugle sends and nothing else.
     * Tgm.rpc adds X-Android-Package, X-Android-Cert and Accept through Http.gh. The 403 that
     * this scope answered names those headers as the first lead, so this posts the gRPC frame
     * itself and leaves every one of them out. Register and Verify both go to the host rhst picks,
     * because a Verify on another host answered NOT_FOUND for the pending token.
     * @param cx  any context
     * @param mth the method name, Register or Verify
     * @param bd  the request body without the gRPC frame
     * @return the raw answer, whose headers carry the gRPC trailers
     * @throws IOException when the transport fails
     */
    static Http.Rsp rgp(Context cx, String mth, byte[] bd) throws IOException {
        String h4 = rhst(cx);
        LinkedHashMap<String, String> hd = new LinkedHashMap<>();
        hd.put("X-Goog-Api-Key", TGKEY);
        hd.put("Sec-X-Google-Grpc", "1");
        hd.put("Origin", "android-app://" + BPKG);
        hd.put("te", "trailers");
        hd.put("grpc-encoding", "identity");
        hd.put("grpc-accept-encoding", "identity");
        byte[] pb = Tgm.fr5(bd);
        p("register: posting " + mth + ", " + pb.length + " bytes to " + h4 + " under app " + Tgm.RAP);
        Tgm.dmp(mth + "_" + Tgm.RAP + "_req.bin", bd);
        Http.Rsp r4 = H2.post("https://" + h4 + "/" + Tgm.REG + "/" + mth, hd, pb,
                "application/grpc", RUA, new Http().tmo);
        blk(mth + " answer", r4.head());
        p("register: " + mth + " answer body " + Sip.hex(r4.body));
        Tgm.dmp(mth + "_" + Tgm.RAP + "_rsp.bin", r4.body);
        Tgm.ST.put(mth, r4.code + " grpc-status " + Tgm.gst(r4));
        return r4;
    }

    /**
     * Picks the host for Register and Verify of the current line, with no port.
     * The run argument rgh wins. Else the line uses the ImUrl of its last ACS configuration, as
     * Bugle does at bs3/dfuz.smali 442. With no ImUrl it uses RGD, the default of the Bugle flag
     * tachyon_phone_host_and_port at bs6/dftd.smali 15.
     * @param cx any context
     * @return the host name
     */
    static String rhst(Context cx) {
        String h4 = RGH.isEmpty()
                ? cx.getSharedPreferences(Cid.PRF, 0).getString("acs_imh_" + Tgm.MS, RGD) : RGH;
        return Tgm.bare(h4);
    }

    /** Names an autoconfiguration failure, which doesn't count as a failed Register try. */
    static final class AcsFail extends IOException {
        /**
         * Builds a setup failure.
         * @param m4 the raw error text
         * @param c4 the cause, or null
         */
        AcsFail(String m4, Throwable c4) {
            super(m4, c4);
        }
    }

    /**
     * Names one registration call that the server refused.
     * It carries the HTTP code, the gRPC status and the TachyonError of the trailer, so a
     * caller picks its next step without reading the text again.
     */
    static final class RegFail extends IOException {
        final int http;
        final int grpc;
        final int tachyon;

        /**
         * Builds one refusal.
         * @param m4 the raw error text
         * @param ht the HTTP code
         * @param gr the gRPC status, or a value below zero when the answer named none
         * @param tc the TachyonError number, or a value below zero when the trailer named none
         */
        RegFail(String m4, int ht, int gr, int tc) {
            super(m4);
            this.http = ht;
            this.grpc = gr;
            this.tachyon = tc;
        }
    }

    /**
     * Reads the TachyonError number out of the trailer of one answer.
     * The server names it in the trailer
     * google.internal.communications.instantmessaging.v1.tachyonerror-bin, whose value is one
     * base64 TachyonError with the number in field 1. The Pixel 9 build reads the same value
     * at smali_classes6/dbmm.smali lines 152 to 176.
     * @param r4 the answer
     * @return the number, or a value below zero when the answer carries no such trailer
     * @throws IOException when the trailer does not decode
     */
    static int tce(Http.Rsp r4) throws IOException {
        String v4 = Cid.nz(r4.hd(
                "google.internal.communications.instantmessaging.v1.tachyonerror-bin")).trim();
        if (v4.isEmpty()) {
            return -1;
        }
        Pbr p5 = new Pbr(Base64.decode(v4, Base64.NO_WRAP));
        while (p5.more()) {
            p5.next();
            if (p5.fld == 1 && p5.wt == 0) {
                return (int) p5.vi();
            }
            p5.skip();
        }
        return -1;
    }

    /**
     * Reads the payload of a registration answer, or names the refusal.
     * @param r4  the answer
     * @param mth the method name, which the error text names
     * @return the response bytes without the five byte gRPC frame
     * @throws RegFail     when the HTTP code is not 200 or the gRPC status is not zero
     * @throws IOException when the frame does not decode
     */
    static byte[] rchk(Http.Rsp r4, String mth) throws IOException {
        int gs = Tgm.gst(r4);
        if (r4.code != 200 || gs != 0) {
            int tc = tce(r4);
            throw new RegFail(mth + " HTTP " + r4.code + ", gRPC " + gs + Tgm.xtr(r4), r4.code, gs, tc);
        }
        return Tgm.dfr5(r4.body);
    }

    /**
     * Reads the GMS IID token for Register data field 34.
     * @param cx the app context
     * @param t4 the selected line
     * @param m4 the call name for the log line
     * @return the token, or an empty string when none is stored / noiid is set (field 34 then stays out, like Bugle at bs6/dgku.smali:485)
     */
    static String iidt(Context cx, Tel t4, String m4) {
        String i5 = NOIID ? "" : Cid.nz(new Cid(cx).get("iid"));
        p(m4 + ": " + t4.msis + (i5.isEmpty() ? " Constellation IID token is not available, field 34 stays out"
                : " field 34 carries the gms iid token, " + i5.length() + " chars"));
        return i5;
    }

    /**
     * Renews a registration with one timestamp for attestation and signing.
     * Register data field 34 carries the GMS IID token, and it's left out when none is stored (Bugle leaves it out too at bs6/dgku.smali:485).
     * Under app RCS it adds the stored prekeys in field 28 until a refresh stores state 3 (REGISTERED_WITH_PREKEYS), like Bugle at bs2/cvks.smali:2246.
     * @param cx the app context
     * @param g4 the client with the stored signing key
     * @param t4 the selected line
     * @return the new token, after storing its expiry and instance id
     * @throws IOException when prekey generation, attestation, signing, the transport or the answer check fails, without changing the cached registration
     */
    static byte[] rfr(Context cx, Tgm g4, Tel t4) throws IOException {
        g4.inst(iidt(cx, t4, "refresh"));
        boolean ap = Tgm.APP.equals(Tgm.RAP);
        g4.rht(ap ? otk(cx) : null);
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String sk = Tgm.ck("reg_tst");
        g4.pks(null);
        if (ap && sp.getInt(sk, 0) != 3) {
            Db d4 = new Db(cx);
            Etf e4 = etf(cx, d4);
            if (d4.gv("etf.pk.max").isEmpty()) {
                e4.gen();
            }
            g4.pks(e4.pkst());
        }
        try {
            byte[] nt = rfr(cx, g4, t4, System.currentTimeMillis() * 1000L, true);
            if (ap) {
                boolean et = has(Tgm.cvals("cap09", new long[0]), 1L) || has(Tgm.cvals("cap30", Tgm.C30), 1L);
                sp.edit().putInt(sk, et || sp.getInt(sk, 0) == 3 ? 3 : 2).commit();
            }
            return nt;
        } finally {
            g4.pks(null);
        }
    }

    /**
     * States whether a value list holds a value.
     * @param a4 the list
     * @param v4 the value
     * @return true when {@code a4} holds {@code v4}
     */
    static boolean has(long[] a4, long v4) {
        for (long x4 : a4) {
            if (x4 == v4) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sends a RegisterRefresh and stores the token it returns.
     * @param cx  the app context
     * @param g4  the client with the stored signing key
     * @param t4  the selected line
     * @param ts  the attestation time in epoch microseconds
     * @param one true when a retry w/ the server time is still allowed
     * @return the new token
     * @throws IOException when attestation, signing, the transport or the answer check fails
     */
    private static byte[] rfr(Context cx, Tgm g4, Tel t4, long ts, boolean one) throws IOException {
        if (DGON) {
            g4.dg(dgtr(cx, t4, g4.msis(), ts));
        }
        Tgm.WIRE = 2;
        byte[] rb = rchk(Tgm.APP.equals(Tgm.RAP) ? rgp(cx, "RegisterRefresh", g4.rfbody(ts)) : g4.rfr(ts), "RegisterRefresh");
        byte[] wn = Tgm.fld(rb, 6);
        if (wn != null) {
            p("refresh: server warning " + Base64.encodeToString(wn, Base64.NO_WRAP));
        }
        byte[] gq = Tgm.fld(rb, 2);
        byte[] nt = gq == null ? null : Tgm.fld(gq, 1);
        if (nt == null) {
            boolean sk = false;
            long sv = 0L;
            Pbr r4 = new Pbr(rb);
            while (r4.more()) {
                r4.next();
                if (r4.fld == 3 && r4.wt == 0) sk = r4.vi() != 0L;
                else if (r4.fld == 4 && r4.wt == 0) sv = r4.vi();
                else r4.skip();
            }
            if (one && sk && sv != 0L) {
                p("refresh: no token, retrying with server time " + sv);
                return rfr(cx, g4, t4, sv, false);
            }
            throw new IOException("RegisterRefresh response has no token in field 2");
        }
        long xp = Tgm.vexp(gq);
        long id = Tgm.rval(rb);
        Tgm.sinst(cx, rb);
        Tgm.stok(cx, id, nt, xp, System.currentTimeMillis());
        return nt;
    }

    /**
     * Reads the live token of the current line and scope, inside the renewal window too.
     * @param cx any context
     * @return the token bytes, or null when the store holds none or the stored one expired
     */
    static byte[] otk(Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String b4 = Cid.nz(sp.getString(Tgm.ck("reg_tok"), ""));
        if (b4.isEmpty() || sp.getLong(Tgm.ck("reg_exp"), 0L) <= System.currentTimeMillis() / 1000L) {
            return null;
        }
        return Base64.decode(b4, Base64.NO_WRAP);
    }

    /**
     * Finishes a registration of the current line and scope with the code the verification
     * message carried.
     * It sends the pending token of the Register answer to the host that Register used. An accepted
     * code drops the pending token and becomes the stored registration, a refused code keeps it.
     * @param cx  the app context
     * @param g4  the client of the line
     * @param otp the six digit code
     * @return one line naming the length of the new token
     * @throws RegFail     when the server refused the call
     * @throws IOException when no Register waits for a code, or the answer lacks the token or the
     *     registration id
     */
    static String vfy(Context cx, Tgm g4, String otp) throws IOException {
        byte[] tk = Tgm.ptk(cx);
        if (tk == null) {
            throw new IOException("Verify needs a pending Register token, the store holds none at "
                    + Tgm.ck("reg_pend"));
        }
        byte[] vb;
        if (Tgm.APP.equals(Tgm.RAP)) {
            vb = rchk(rgp(cx, "Verify", g4.vbody(otp, tk)), "Verify");
        } else {
            Tgm.WIRE = 2;
            vb = rchk(g4.verify(otp, tk), "Verify");
        }
        Tgm.spend(cx, null);
        byte[] gq = Tgm.fld(vb, 4);
        byte[] nt = gq == null ? null : Tgm.fld(gq, 1);
        if (nt == null) {
            throw new IOException("Verify answered with no token in field 4");
        }
        byte[] id = Tgm.fld(vb, 8);
        if (id == null || id.length == 0) {
            throw new IOException("Verify answered with no registration id in field 8");
        }
        Tgm.stok(cx, Tgm.rval(vb), nt, Tgm.vexp(gq), Tgm.ATS);
        Tgm.sinst(cx, vb);
        cx.getSharedPreferences(Cid.PRF, 0).edit().remove(Tgm.ck("reg_try")).remove(Tgm.ck("reg_n")).commit();
        return "verify ok, token " + nt.length + " bytes";
    }

    /**
     * Runs Verify with one code for each scope of one line that holds a pending Register token.
     * Bugle matches the code text and never the sender, at bs3/dfrq.smali, so this takes a
     * code from any sender. A failed scope does not stop the next one.
     * @param cx  the app context
     * @param t4  the line
     * @param otp the six digit code
     * @return one result per verified scope, or an empty string when no scope waits for a code
     * @throws IOException the first failure, when no scope verified
     */
    static synchronized String vall(Context cx, Tel t4, String otp) throws IOException {
        String ap = Tgm.RAP;
        String ms = Tgm.MS;
        StringBuilder o4 = new StringBuilder();
        IOException e5 = null;
        try {
            for (String sc : new String[] {Tgm.APP, Tgm.BAP}) {
                Tgm.RAP = sc;
                Tgm.MS = t4.msis;
                if (Tgm.ptk(cx) == null) {
                    continue;
                }
                try {
                    String r4 = vfy(cx, tg(cx, t4), otp);
                    o4.append(o4.length() == 0 ? "" : "; ").append(sc).append(' ').append(r4);
                } catch (IOException e4) {
                    err("verify: scope " + sc + " of " + t4.msis, e4);
                    if (e5 == null) {
                        e5 = e4;
                    }
                }
            }
        } finally {
            Tgm.RAP = ap;
            Tgm.MS = ms;
        }
        if (o4.length() == 0 && e5 != null) {
            throw e5;
        }
        return o4.toString();
    }

    /**
     * Loads the stored run settings (the run args get read once per process).
     * @param cx any context
     */
    static synchronized void up(Context cx) {
        if (CTX == null) {
            CTX = cx.getApplicationContext();
        }
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        if (!INI) {
            ini(new String[0]);
            INI = true;
        }
        NOIID = sp.getBoolean("noiid", false);
        Tgm.FTON = sp.getBoolean("ftags", true);
    }

    /**
     * Walks a LookupRegistered answer and keeps the result for one address.
     * @param b4 the unframed response body
     * @param ad the address to match
     * @return the capability bit set
     * @throws IOException when the body does not decode
     */
    static int cbits(byte[] b4, String ad) throws IOException {
        int o4 = 0;
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 4 && r4.wt == 2) {
                o4 |= xcb(r4.blob(), ad);
            } else {
                r4.skip();
            }
        }
        return o4;
    }

    /**
     * Reads a registration result.
     * @param b4 the result bytes
     * @param ad the address this result must name
     * @return the capability bit set, 0 when the result names another address
     * @throws IOException when the body does not decode
     */
    static int xcb(byte[] b4, String ad) throws IOException {
        int o4 = 0;
        boolean hit = false;
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                hit = ad.equals(idn(r4.blob()));
            } else if (r4.fld == 8 && r4.wt == 2) {
                r4.blob();
                o4 |= 2;
            } else if (r4.fld == 5 && r4.wt == 2) {
                o4 |= wkb(r4.blob());
            } else {
                r4.skip();
            }
        }
        return hit ? o4 : 0;
    }

    /**
     * Reads one instance record and scans its feature tags.
     * @param b4 the instance bytes
     * @return the capability bits from the tags
     * @throws IOException when the body does not decode
     */
    static int wkb(byte[] b4) throws IOException {
        int o4 = 0;
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 6 && r4.wt == 2) {
                o4 |= umb(r4.blob());
            } else {
                r4.skip();
            }
        }
        return o4;
    }

    /**
     * Reads a feature tag.
     * @param b4 the tag bytes
     * @return 1 for an rcs chat / file transfer iari tag, 4 for our MLS launch iteration, 8 for MLS group support, else 0
     * @throws IOException when the body does not decode
     */
    static int umb(byte[] b4) throws IOException {
        String[] t4 = utag(b4);
        if (t4[0].contains("rcs.mls")) p("caps: peer tag " + t4[0] + "=" + t4[1]);
        int o4 = t4[0].equals(Tgm.MTAG[1][0]) && t4[1].matches("[+-]?[0-9]+") && new java.math.BigInteger(t4[1]).equals(new java.math.BigInteger(Tgm.MTAG[1][1])) ? 4
                : t4[0].equals(Tgm.MTAG[2][0]) && Boolean.parseBoolean(t4[1]) ? 8 : 0;
        if (t4[0].equals("+g.gsma.rcs.mls.mls-version") && t4[1].equalsIgnoreCase("v1")) o4 |= GSMA; // Messages (fork)
        if (t4[0].equals("+g.3gpp.iari-ref") && (t4[1].contains("iari.rcse.im") || t4[1].contains("iari.rcs.fthttp"))) o4 |= 1;
        return o4;
    }

    /**
     * Splits a feature tag into its name and value.
     * @param b4 the tag bytes
     * @return the name and the value, empty when absent
     * @throws IOException when the body does not decode
     */
    static String[] utag(byte[] b4) throws IOException {
        String nm = "", vl = "";
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                nm = uon(r4.blob());
            } else if (r4.fld == 2 && r4.wt == 2) {
                vl = uon(r4.blob());
            } else {
                r4.skip();
            }
        }
        return new String[]{nm, vl};
    }

    /**
     * Reads a feature tag value for an address out of a LookupRegistered answer.
     * @param b4 the unframed response body
     * @param ad the address to match
     * @param nm the tag name
     * @return the value, or empty when the address shows no such tag
     * @throws IOException when the body does not decode
     */
    static String tagv(byte[] b4, String ad, String nm) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 4 && r4.wt == 2) {
                String v4 = xtv(r4.blob(), ad, nm);
                if (!v4.isEmpty()) return v4;
            } else {
                r4.skip();
            }
        }
        return "";
    }

    /**
     * Reads a feature tag value out of a registration result.
     * @param b4 the result bytes
     * @param ad the address this result must name
     * @param nm the tag name
     * @return the value, or empty when the result names another address / shows no such tag
     * @throws IOException when the body does not decode
     */
    static String xtv(byte[] b4, String ad, String nm) throws IOException {
        boolean hit = false;
        String o4 = "";
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                hit = ad.equals(idn(r4.blob()));
            } else if (r4.fld == 5 && r4.wt == 2) {
                Pbr w4 = new Pbr(r4.blob());
                while (w4.more()) {
                    w4.next();
                    if (w4.fld == 6 && w4.wt == 2) {
                        String[] t4 = utag(w4.blob());
                        if (o4.isEmpty() && t4[0].equals(nm)) o4 = t4[1];
                    } else {
                        w4.skip();
                    }
                }
            } else {
                r4.skip();
            }
        }
        return hit ? o4 : "";
    }

    /**
     * Unwraps the one member oneof that holds a feature tag string.
     * @param b4 the wrapper bytes
     * @return the string, or empty when absent
     * @throws IOException when the body does not decode
     */
    static String uon(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                return new String(r4.blob(), StandardCharsets.UTF_8);
            }
            r4.skip();
        }
        return "";
    }

    /**
     * Reads the address out of an Id message.
     * @param b4 the id bytes
     * @return the address, or empty when absent
     * @throws IOException when the body does not decode
     */
    static String idn(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 2 && r4.wt == 2) {
                return new String(r4.blob(), StandardCharsets.UTF_8);
            }
            r4.skip();
        }
        return "";
    }

    /**
     * Sends one reaction to a message of this thread.
     * Bugle reads the emoji out of the fallback text, not out of a header, so the body of the
     * target message has to ride along. bs6/doxy.smali takes the substring between the first
     * two U+200B marks of the part text, and a bare emoji leaves it with nothing to read.
     * @param cx  any context
     * @param db  the local store
     * @param t4  the thread row id
     * @param key the row key of the target message
     * @param tg  the wire message id the reaction points at, empty for none
     * @param tx  the body of the target message, which lands in the fallback text
     * @param bd  the emoji
     * @param rem true to take the reaction back, false to add it
     * @return one line naming what happened, shown in the user interface
     */
    static synchronized String rea(Context cx, Db db, long t4, String key, String tg, String tx, String bd, boolean rem) {
        // Messages (fork): in a chat w/ a live encrypted (MLS) group the reaction goes inside it, encrypted
        boolean plainRefused = db.loc(t4) || db.seen(t4) || mlock(db.mode(t4),db.fp(t4));
        try {
            String sent = mlsReaction(cx, db, t4, key, tg, tx, bd, rem, plainRefused);
            if (sent != null) return sent;
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException e4) {
            err("encrypted reaction failed", e4);
            return (rem ? "Reaction not removed: " : "Reaction not sent: ") + Tgm.fe(cx, String.valueOf(e4.getMessage()));
        }
        if (plainRefused) return "No encrypted reaction channel. Nothing sent.";
        try {
            if (tg.isEmpty() || xway(cx,db,t4)) return xrea(cx,db,t4,key,tx,bd,rem);
        } catch (IOException | RuntimeException e4) {
            err("reaction failed", e4);
            return "reaction failed: " + e4;
        }
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        mrc();
        String ad = db.addr(t4);
        try {
            Tgm g4 = tg(cx, tsb(cx, db.sbi(t4)));
            byte[] tk = tok(cx);
            Tgm.WIRE = 2;
            Http.Rsp r4 = g4.rct(ad, tg, bd, tx, rem, tk);
            int gs = Tgm.gst(r4);
            if (gs == 0) {
                if (rem) db.clearReaction(key, "");
                else db.setReaction(key, "", bd, System.currentTimeMillis());
            }
            if (gs != 0) return (rem ? "Reaction not removed: " : "Reaction not sent: ") + Tgm.fe(cx, "reaction grpc-status " + gs + Tgm.xtr(r4));
            return (rem ? "reaction removed, " : "reaction sent, ") + "grpc-status " + gs;
        } catch (IOException | RuntimeException e4) {
            err("reaction failed", e4);
            return (rem ? "Reaction not removed: " : "Reaction not sent: ") + Tgm.fe(cx, String.valueOf(e4));
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
        }
    }

    /**
     * Messages (fork): sends a reaction inside the chat's encrypted (MLS) group: the reaction headers go in the
     * inner CPIM and the usual reaction text is the body, so the other phone shows it on the message.
     * Used for every chat whose plain RCS reaction is refused (encrypted chats), and for live encrypted chats
     * w/ Android users and encrypted groups, where a plain RCS reaction would end the encryption.
     * A 1:1 chat w/ a standard-only peer (iPhones) keeps the plain RCS reaction, which those phones show.
     * @param plainRefused true when the plain RCS reaction isn't allowed in this chat
     * @return the result line, or null when the chat has no live encrypted group to use
     */
    private static String mlsReaction(Context cx, Db db, long t4, String key, String tg, String tx, String bd,
                                      boolean rem, boolean plainRefused) throws IOException, java.security.GeneralSecurityException {
        if (tg.isEmpty()) return null;
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        if (noE2ee(cx) && smode(db,t4) == Db.AUTO) return null;
        Tel ln;
        byte[] tk;
        String mg;
        try {
            ln = asub(cx,db,t4);
            tk = areg(sp,ln.msis);
            mg = tk == null ? "" : mgid(cx,db,t4,ln,sp);
            if (!mg.isEmpty() && ended(cx,ln,mg)) mg = "";
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException e4) {
            return null; // no RCS line / no encrypted group: the usual reaction path decides
        }
        if (mg.isEmpty()) return null;
        String gi = gidt(db,t4);
        String[] pe = db.rec(t4);
        if (gi.isEmpty() && pe.length != 1) return null;
        // a phone w/o Google's MLS tag (an iPhone) gets the GSMA reaction headers and its own reaction wording;
        // a plain RCS reaction to a message it got encrypted only shows there as text
        boolean standardOnly = gi.isEmpty() && (db.cpb(pe,Long.MAX_VALUE,Long.MAX_VALUE) & 4) == 0;
        String to = !gi.isEmpty() ? gi : RcsAuto.nums(cx,ln,pe)[0];
        // the GSMA form reads the body as the reaction itself, so a standard-only phone gets the bare emoji
        String body = tx.isEmpty() || standardOnly ? bd : Tgm.xrt(rem, null, bd, tx);
        String added = db.gv("rmy:" + key); // the id of our reaction message, which a GSMA removal names
        String heads = standardOnly ? Tgm.reactionHeadsGsma(rem && !added.isEmpty() ? added : tg, rem)
                : Tgm.reactionHeads(tg, rem);
        String id = Mtg.send(MlsIn.open(cx,ln.msis), tk, to, mg.getBytes(StandardCharsets.UTF_8), body, null, heads);
        if (rem) {
            db.clearReaction(key, "");
            db.del("rmy:" + key);
        } else {
            db.setReaction(key, "", bd, System.currentTimeMillis());
            db.sv("rmy:" + key, id);
        }
        p("reaction: thread " + t4 + " " + (rem ? "removal" : "reaction") + " sent encrypted as " + id);
        return (rem ? "reaction removed, " : "reaction sent, ") + "grpc-status 0";
    }

    /**
     * Tells if a thread sends as SMS / MMS right now, from the cached caps.
     * @param cx any context
     * @param db the local store
     * @param t4 the thread row id
     * @return true when the transport pick gives SMS or MMS
     * @throws IOException when no active sending line exists
     */
    static boolean xway(Context cx, Db db, long t4) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        int fp = db.fp(t4);
        boolean seen = db.seen(t4);
        int md = amod(smode(db,t4),fp,seen,sp.getInt("defmode",Db.AUTO));
        Tel ln = asub(cx,db,t4);
        byte[] tk = areg(sp,ln.msis);
        int cp = !db.rgid(t4).isEmpty() || !db.loc(t4) && db.addr(t4).matches("[0-9a-f]{32}") ? 1 : db.cpb(db.rec(t4),Long.MAX_VALUE,Long.MAX_VALUE);
        boolean ne = noE2ee(cx) && md == Db.AUTO;
        RcsAuto.Way w4 = RcsAuto.pick(md,ne ? Db.PNONE : fp,!ne && seen,!ne && alive(db,t4,ln.msis,tk,sp),tk != null,db.grp(t4) || db.rec(t4).length > 1,false,cp);
        return w4 == RcsAuto.Way.SMS || w4 == RcsAuto.Way.MMS;
    }

    /**
     * Sends a reaction in the Bugle text form, as SMS in a direct chat / MMS in a group, and stores it.
     * @param cx  any context
     * @param db  the local store
     * @param t4  the thread row id
     * @param key the row key of the target message
     * @param tx  the body of the target message
     * @param bd  the emoji
     * @param rem true to take the reaction back, false to add it
     * @return the SMS / MMS result line, or the raw error
     * @throws IOException when the thread has no recipients / no active sending line exists / the SMS send fails
     */
    private static String xrea(Context cx, Db db, long t4, String key, String tx, String bd, boolean rem) throws IOException {
        String[] pe = db.rec(t4);
        if (pe.length == 0) throw new IOException("thread " + t4 + " has an invalid recipient list");
        boolean many = pe.length > 1 || db.grp(t4);
        Tel ln = asub(cx,db,t4);
        String xt = Tgm.xrt(rem,db.rmt(key),bd,tx);
        String res = many ? MmsOut.send(cx,db,t4,ln,pe,xt,null) : sms(cx,ln,pe[0],xt,null,t4);
        if (!Later.sent(res)) return res;
        if (many) db.sv("rx:n:" + res.substring("MMS queued: ".length()),key);
        if (rem) db.clearReaction(key,"");
        else db.setReaction(key,"",bd,System.currentTimeMillis());
        return res;
    }

    static final String MWAIT = "No accepted MLS group for this conversation. Nothing sent.";

    /**
     * Reads the subscription and local MLS prerequisites for one thread. Sends no requests.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return the status text
     */
    static String mstat(Context cx, Db db, long th) {
        try {
            mlink(cx,db,th);
            return "Encrypted with MLS";
        } catch (SecurityException ex) {
            return "Phone access is off. Allow it in app settings to check this line.";
        } catch (IOException | RuntimeException ex) {
            return ex.getMessage() == null ? ex.toString() : ex.getMessage();
        }
    }

    /**
     * Returns the accepted route, or raises an error with the missing prerequisite.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return the accepted route
     * @throws IOException when the line, the cert, or the group is missing
     */
    static MlsLink mlink(Context cx, Db db, long th) throws IOException {
            android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
            int sb = db.sbi(th);
            if (sb < 0) {
                sb = Tel.dsub(cx);
                if (sb < 0) sb = android.telephony.SubscriptionManager.getDefaultSubscriptionId();
            }
            android.telephony.SubscriptionManager sm = cx.getSystemService(android.telephony.SubscriptionManager.class);
            android.telephony.TelephonyManager tm = cx.getSystemService(android.telephony.TelephonyManager.class);
            if (sb < 0 || sm == null || tm == null || sm.getActiveSubscriptionInfo(sb) == null)
                throw new IOException("Choose an active sending line.");
            String ms = Tel.line(cx, sm, tm.createForSubscriptionId(sb), sb);
            if (ms.isEmpty()) throw new IOException("No phone number for the selected line.");
            mreg(sp.getAll(), ms, System.currentTimeMillis() / 1000);
            if (sp.getString(Tgm.ck("mls_chain", ms, Tgm.APP), "").isEmpty())
                throw new IOException("The sending line needs an MLS certificate.");
            MlsLink link = MlsLink.get(db,th,ms);
            if (link == null) throw new IOException(MWAIT);
            return link;
    }

    /**
     * Builds the Key Verifier code of a 1:1 thread from the keys the server lists for both numbers.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return 60 digits, in 12 groups of 5 separated by a space
     * @throws IOException when the thread isn't 1:1 / the number is invalid / the lookup fails / a side has no keys
     */
    static synchronized String scode(Context cx, Db db, long th) throws IOException {
        String[] pe = db.rec(th);
        if (pe.length != 1) throw new IOException("this chat has " + pe.length + " other members, and a safety code covers a 1:1 chat");
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        mrc();
        try {
            Tel t4 = tsb(cx, db.sbi(th));
            String ad = RcsAuto.nums(cx, t4, pe)[0];
            Tgm g4 = tg(cx, t4);
            byte[] tk = tok(cx);
            Tgm.WIRE = 2;
            Http.Rsp r4 = g4.lookupReg(new String[]{t4.msis, ad}, tk);
            int gs = Tgm.gst(r4);
            if (gs != 0 || r4.body == null || r4.body.length < 6) {
                throw new IOException("error looking up the keys for " + t4.msis + " and " + ad + ": grpc-status " + gs + Tgm.xtr(r4));
            }
            byte[] b4 = Tgm.dfr5(r4.body);
            java.util.List<Kv.Key> mk = kvk(b4, t4.msis), hk = kvk(b4, ad);
            String code = Kv.code(mk, hk);
            // Messages (fork): only stand behind the code when the keys the chat really uses are in Google's list
            String note = sused(cx, db, th, t4, ad, mk, hk);
            return note.isEmpty() ? code : code + "\n" + note;
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
        }
    }

    /**
     * Messages (fork): checks the keys this chat really uses against the keys Google lists, for the safety code.
     * An MLS chat compares the leaf keys of its group roster w/ the listed MLS keys; a legacy chat compares the
     * identity key of its session w/ the listed instance keys.
     * @return empty when the keys match, else a note to show under the code
     * @throws IOException when a key the chat uses is missing from Google's list (no code is shown then)
     */
    static String sused(Context cx, Db db, long th, Tel t4, String ad, java.util.List<Kv.Key> mk, java.util.List<Kv.Key> hk)
            throws IOException {
        String gid = mgid(cx, db, th, t4, cx.getSharedPreferences(Cid.PRF, 0));
        if (!gid.isEmpty()) {
            java.util.List<MlsRoster.Member> ros;
            byte[] self;
            try {
                ros = MlsRoster.read(MlsIn.roster(cx, t4.msis, gid));
                self = MlsIn.leaf(cx, t4.msis);
            } catch (IOException | java.security.GeneralSecurityException | IllegalStateException ex) {
                p("safety: roster of " + gid + " didn't load: " + ex);
                return "Messages couldn't read this chat's encryption keys, so it couldn't check this code against them.";
            }
            // who is in it comes first: a stranger reads along even when every listed key is right
            boolean mine = false, theirs = false;
            for (MlsRoster.Member m : ros) {
                if (java.util.Arrays.equals(m.leaf, self)) mine = kin(m.spki, mk, true);
                else if (m.tels.contains(ad)) theirs = true;
                else if (!m.tels.contains(t4.msis)) {
                    p("safety: someone who is neither " + ad + " nor this line is in group " + gid);
                    throw new IOException("Someone who isn't part of this chat is in its encryption, so there's no safety code "
                            + "to compare. Don't send anything sensitive in this chat.");
                }
            }
            if (!theirs) {
                p("safety: " + ad + " isn't in group " + gid);
                throw new IOException(ad + " isn't in this chat's encryption right now, so there's no safety code to compare.");
            }
            if (!mine) {
                p("safety: this line's roster key isn't in the listed MLS keys, the key formats don't line up");
                return "Messages couldn't match Google's key list to this chat's keys, so this code is only based on the keys Google lists.";
            }
            for (MlsRoster.Member m : ros) {
                if (java.util.Arrays.equals(m.leaf, self)) continue;
                boolean peer = m.tels.contains(ad);
                if (!kin(m.spki, peer ? hk : mk, true)) {
                    String who = peer ? ad : t4.msis;
                    p("safety: a roster key for " + who + " isn't in the keys Google lists for it");
                    throw new IOException("This chat uses an encryption key for " + who + " that isn't in the keys Google lists "
                            + "for that number, so there's no safety code to compare. Someone could be in the middle. "
                            + "Don't send anything sensitive in this chat.");
                }
            }
            return "";
        }
        byte[] ik = db.gb("etf." + ad + ".ik");
        if (ik != null) {
            if (kin(ik, hk, false)) return "";
            throw new IOException("This chat's legacy encryption uses a key for " + ad + " that isn't in the keys Google "
                    + "lists for that number, so there's no safety code to compare. Don't send anything sensitive in this chat.");
        }
        return "This chat isn't end-to-end encrypted yet, so this code only covers the keys Google lists for both numbers.";
    }

    /**
     * Messages (fork): tells if a key the chat uses is among listed keys: the same bytes, or the raw key at the
     * end of a DER SPKI.
     * @param used the key the chat uses (an SPKI for MLS, a Signal key for legacy)
     * @param ls   the listed keys
     * @param mls  true to look at the MLS keys only, false for the instance keys only
     * @return true when listed
     */
    static boolean kin(byte[] used, java.util.List<Kv.Key> ls, boolean mls) {
        for (Kv.Key k : ls) {
            if (mls != Kv.MDV.equals(k.dev) || k.val.length == 0) continue;
            if (java.util.Arrays.equals(used, k.val)) return true;
            if (used.length > k.val.length && java.util.Arrays.equals(java.util.Arrays.copyOfRange(used,
                    used.length - k.val.length, used.length), k.val)) return true;
            if (k.val.length > used.length && java.util.Arrays.equals(java.util.Arrays.copyOfRange(k.val,
                    k.val.length - used.length, k.val.length), used)) return true;
        }
        return false;
    }

    /**
     * Reads the Key Verifier keys of an address out of a LookupRegistered answer.
     * @param b4 the unframed response body
     * @param ad the address
     * @return the MLS key and every instance key the server lists for the address
     * @throws IOException when the body does not decode
     */
    static java.util.List<Kv.Key> kvk(byte[] b4, String ad) throws IOException {
        java.util.List<Kv.Key> ls = new java.util.ArrayList<>();
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld != 4 || r4.wt != 2) {
                r4.skip();
                continue;
            }
            byte[] e4 = r4.blob();
            if (!ad.equals(idn(fld(e4, 1)))) continue;
            Pbr q4 = new Pbr(e4);
            while (q4.more()) {
                q4.next();
                if (q4.fld == 8 && q4.wt == 2) {
                    byte[] k4 = fld(fld(q4.blob(), 2), 2);
                    if (k4.length > 0) ls.add(new Kv.Key(ad, Kv.MDV, k4));
                } else if (q4.fld == 5 && q4.wt == 2) {
                    byte[] w4 = q4.blob();
                    byte[] k4 = fld(fld(w4, 3), 2);
                    if (k4.length > 0) ls.add(new Kv.Key(ad, new String(fld(w4, 1), StandardCharsets.UTF_8), k4));
                } else {
                    q4.skip();
                }
            }
        }
        return ls;
    }

    /**
     * Sends text on the accepted MLS channel for this line and thread.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @param tx the text
     * @param ur the attachment uri, or null
     * @return the result text, a raw error on failure
     */
    static String msend(Context cx, Db db, long th, String tx, String ur) {
        try {
            MlsLink link = mlink(cx,db,th);
            if (ur != null) return "No encrypted file-transfer channel. Nothing sent.";
            return link.send(cx,db,tx);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            return "MLS send failed: " + Tgm.fe(cx, String.valueOf(ex.getMessage()));
        }
    }

    /**
     * Checks whether this transport selection requires MLS before a send.
     * @param md the chat transport mode
     * @param fp the chat encryption pick
     * @return true when the chat must use MLS
     */
    static boolean mlock(int md, int fp) {
        return fp == Db.PMLS && (md == Db.AUTO || md == Db.E2EE);
    }

    /**
     * Resolves the sending line without provisioning or changing the thread.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return the sending line
     * @throws IOException when no active sending line exists
     */
    static Tel asub(Context cx, Db db, long th) throws IOException {
        int sb = db.sbi(th);
        if (sb < 0) {
            sb = Tel.dsub(cx);
            if (sb < 0) sb = android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId();
        }
        android.telephony.SubscriptionManager sm = cx.getSystemService(android.telephony.SubscriptionManager.class);
        if (sb < 0 || sm == null || sm.getActiveSubscriptionInfo(sb) == null) throw new IOException("Choose an active sending line.");
        return new Tel(cx, String.valueOf(sb));
    }

    /**
     * Keeps a chat's encryption choice when a global default changes.
     * @param md   the chat transport mode
     * @param fp   the chat encryption pick
     * @param seen true when the thread has local history
     * @param def  the default mode
     * @return the mode to use
     */
    static int amod(int md, int fp, boolean seen, int def) {
        if (md != Db.AUTO || seen || fp == Db.PMLS) return md;
        return def;
    }

    /**
     * Reads the stored RCS-scope credential of one line, with no network request.
     * @param sp the rcsc preferences
     * @param ms the line msisdn
     * @return the credential bytes from atk, or null when the line has no number or no live token,
     *         which selects the carrier or makes an RCS chat with no SMS fallback wait
     */
    static byte[] areg(android.content.SharedPreferences sp, String ms) {
        return ms.isEmpty() ? null : atk(sp.getAll(), ms, System.currentTimeMillis() / 1000);
    }

    /**
     * Reads the local channel and its credentials without a network request.
     * @param db the app database
     * @param th the thread id
     * @param ms the line number
     * @param tk the RCS-scope token, or null
     * @param sp the rcsc preferences
     * @return true when the line has a token, a cert chain, and an accepted MLS group
     */
    static boolean alive(Db db, long th, String ms, byte[] tk, android.content.SharedPreferences sp) {
        return tk != null && !sp.getString(Tgm.ck("mls_chain",ms,Tgm.APP),"").isEmpty() && MlsLink.get(db,th,ms) != null;
    }

    /**
     * Describes the next transport from local state. Just an accepted MLS channel gets an encryption label.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return the label text
     */
    static String hint(Context cx, Db db, long th) {
        int fp = db.fp(th);
        boolean seen = db.seen(th);
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        int md = amod(smode(db,th),fp,seen,sp.getInt("defmode",Db.AUTO));
        boolean many = db.grp(th);
        String[] rc = db.rec(th);
        boolean ph = rc.length > 0;
        for (String p4 : rc) {
            if (!Main.a4ph(p4)) ph = false;
        }
        if (!ph && rc.length > 0)
            return many || rc[0].indexOf('@') > 0 ? "MMS for text and files." : "SMS for text, MMS for files.";
        try {
            Tel line = asub(cx,db,th);
            byte[] tk = areg(sp,line.msis);
            boolean ne = noE2ee(cx) && md == Db.AUTO;
            String mg = !ne && mgok(md,fp,tk) ? mgid(cx,db,th,line,sp) : "";
            if (!mg.isEmpty() && !ended(cx,line,mg))
                return db.draft(th)[1] == null ? "MLS encrypted RCS" : "Waiting for encrypted file transfer";
            int cp = !db.rgid(th).isEmpty() || !db.loc(th) && db.addr(th).matches("[0-9a-f]{32}") ? 1 : db.cpb(db.rec(th),Long.MAX_VALUE,Long.MAX_VALUE);
            boolean pr = tk == null && md == Db.AUTO && !pinned(cx,db,th) && (!seen || ne)
                    || !many && rc.length == 1 && offer(cx,db,th,md,fp,tk) && nomls(cp)
                    || many && rc.length > 1 && fp == Db.PMLS && !seen && offer(cx,db,th,md,fp,tk) && groupCannotEncrypt(cp);
            switch (RcsAuto.pick(md,ne ? Db.PNONE : fpq(cx,db,th,md,fp,pr),!ne && useq(db,th,md,seen,pr),!ne && alive(db,th,line.msis,tk,sp),tk != null,many,db.draft(th)[1] != null,cp)) {
                case MLS: return db.draft(th)[1] == null ? "MLS encrypted RCS" : "Waiting for encrypted file transfer";
                case ETF: return "Legacy encryption selected";
                case RCS: return md == Db.RCS && cp >= 0 && (cp & 1) == 0 ? (many ? "RCS without MLS, a member has no RCS" : "RCS without MLS, peer has no RCS") : "RCS without MLS";
                case LOOK: return "Automatic: RCS when available, otherwise " + (many ? "MMS" : "SMS or MMS");
                case SMS: return "SMS for text, MMS for files.";
                case MMS: return "MMS for text and files.";
                default: return md == Db.RCS ? "Waiting for RCS registration"
                        : offer(cx,db,th,md,fp,tk) ? "RCS message, encryption not ready yet" : "Waiting for encryption. Your message stays in drafts.";
            }
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            if (md == Db.E2EE || mlock(md,fp) || seen && md == Db.AUTO) return "Waiting for encryption. Your message stays in drafts.";
            return "Check the sending line and phone permissions.";
        }
    }

    /**
     * Messages (fork): the RCS check when a chat opens. Like {@link #recap}, but a cached "no RCS" (or a
     * missing answer) counts as stale after 15 s, so opening a chat finds out right away when the person
     * has turned RCS on, w/o anyone having to text first. A cached "has RCS" stays good for the usual hour.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return true when the RCS bit of the members changed
     * @throws IOException when the line / a number is invalid, or the lookup fails
     */
    static boolean recapOpen(Context cx, Db db, long th) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        int md = amod(smode(db,th),db.fp(th),db.seen(th),sp.getInt("defmode",Db.AUTO));
        String[] pe = db.rec(th);
        if (md != Db.AUTO && md != Db.RCS || pe.length == 0 || !db.rgid(th).isEmpty() || !db.loc(th) && db.addr(th).matches("[0-9a-f]{32}")) return false;
        Tel ln = asub(cx,db,th);
        byte[] tk = areg(sp,ln.msis);
        if (tk == null) return false;
        String[] np = RcsAuto.nums(cx,ln,pe);
        if (db.cpb(np,CPT,15000L) >= 0) return false;
        int od = db.cpb(np,Long.MAX_VALUE,Long.MAX_VALUE);
        int nw = RcsAuto.caps(db,ln.msis,np,tk);
        p("open: thread " + th + " caps " + od + " -> " + nw);
        return od < 0 || ((od ^ nw) & 1) != 0;
    }

    /**
     * Refreshes the cached RCS caps of the members of a thread once the cache goes stale.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return true when the RCS bit of the members changed
     * @throws IOException when the line / a number is invalid, or the lookup fails
     */
    static boolean recap(Context cx, Db db, long th) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        int md = amod(smode(db,th),db.fp(th),db.seen(th),sp.getInt("defmode",Db.AUTO));
        String[] pe = db.rec(th);
        if (md != Db.AUTO && md != Db.RCS || pe.length == 0 || !db.rgid(th).isEmpty() || !db.loc(th) && db.addr(th).matches("[0-9a-f]{32}")) return false;
        Tel ln = asub(cx,db,th);
        byte[] tk = areg(sp,ln.msis);
        if (tk == null) return false;
        String[] np = RcsAuto.nums(cx,ln,pe);
        if (db.cpb(np,CPT,CPN) >= 0) return false;
        int od = db.cpb(np,Long.MAX_VALUE,Long.MAX_VALUE);
        return od < 0 || ((od ^ RcsAuto.caps(db,ln.msis,np,tk)) & 1) != 0;
    }

    /**
     * Selects a transport once. A failed handoff leaves the draft without resending on another transport.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @param tx the text
     * @param ur the attachment uri, or null
     * @param rq the row key this one answers, or an empty string
     * @param wi the wire id for an RCS row, or an empty string for a fresh one
     * @return the result text, a raw error on failure
     */
    static String send(Context cx, Db db, long th, String tx, String ur, String rq, String wi) {
        synchronized (RcsAuto.gate(th)) {
            String key = wi.isEmpty() ? "" : db.gv("x:" + wi);
            if (!key.isEmpty() && !db.gv(key).isEmpty()) return RcsAuto.dupe(cx,db,th,key,wi);
            if (!key.isEmpty()) p("send: wire id " + wi + " names row " + key + ", which is gone, sending a new row");
            // Messages (fork): a group this phone left / was removed from takes no more messages
            if (GroupChat.notInGroup(db, th)) return "You're not in this group anymore.";
            return asend(cx,db,th,tx,ur,rq,wi);
        }
    }

    /**
     * Picks a transport and sends a message.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @param tx the text
     * @param ur the attachment uri, or null
     * @param rq the row key this one answers, or an empty string
     * @param wi the wire id for an RCS row, or an empty string for a fresh one
     * @return the result text, a raw error on failure
     */
    private static String asend(Context cx, Db db, long th, String tx, String ur, String rq, String wi) {
        try {
            android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
            int fp = db.fp(th);
            boolean seen = db.seen(th);
            int md = amod(smode(db,th),fp,seen,sp.getInt("defmode",Db.AUTO));
            Tel ln = asub(cx,db,th);
            byte[] tk = areg(sp,ln.msis);
            boolean live = alive(db,th,ln.msis,tk,sp);
            // Messages (fork): Settings > Messaging > End-to-end encryption off: an Automatic chat skips MLS and
            // legacy encryption and goes plain RCS (or SMS/MMS w/o RCS). A chat set to Encrypted keeps its setting.
            boolean ne = noE2ee(cx) && md == Db.AUTO;
            if (ne) live = false;
            if (db.sbi(th) < 0) db.ssb(th,ln.sid);
            String[] pe = db.currentPeople(th); // Messages (fork): without the people who were removed from a group
            boolean many = pe.length > 1 || db.grp(th);
            boolean madeGroup = many && !db.rgid(th).isEmpty(); // Messages (fork): an RCS group exists, whoever is left in it
            if (madeGroup && pe.length == 0) return "Nobody else is in this group.";
            boolean sj = !db.gv("subj:" + th).isEmpty();
            boolean ph = pe.length > 0;
            for (String p4 : pe) {
                if (!Main.a4ph(p4)) ph = false;
            }
            if (!ph && pe.length > 0) {
                boolean eml = pe[0].indexOf('@') > 0;
                p("send: thread " + th + " holds an address that no RCS registration covers, going over " + (many || ur != null || eml ? "MMS" : "SMS"));
                return xms(cx,db,th,ln,pe,tx,ur,many || ur != null || eml);
            }
            String mg = !ne && mgok(md,fp,tk) ? mgid(cx,db,th,ln,sp) : "";
            boolean end = ended(cx,ln,mg);
            if (end) {
                p("mls group " + mg + " carries end_mls, sending without MLS");
                mg = "";
            }
            if (ne) p("send: thread " + th + ", end-to-end encryption is off in settings, no MLS");
            // Messages (fork): a 1:1 chat set to Encrypted RCS whose encryption ended (end_mls) restarts it (a new era
            // of the encrypted chat) when we send. Only these chats restart; if it can't, the user is asked (CANT_ENCRYPT).
            boolean restartingEncryption = false;
            boolean setToEncrypted = md == Db.E2EE && !many && pe.length == 1;
            if (end && setToEncrypted) {
                String to = RcsAuto.nums(cx,ln,pe)[0];
                db.del("mg:" + ln.msis + ":" + to);
                p("send: thread " + th + " is set to Encrypted RCS, restarts encryption after end_mls: a new era of the chat");
                end = false;
                restartingEncryption = true;
            }
            int cp = -1;
            String gt = null;
            String[] gm = null;
            boolean gs = false;
            if (!ne && !end && mg.isEmpty() && mgok(md,fp,tk) && !many && (ur == null || setToEncrypted) && !sj && pe.length == 1 && !sp.getString(Tgm.ck("mls_chain",ln.msis,Tgm.APP),"").isEmpty()) {
                String to = RcsAuto.nums(cx,ln,pe)[0];
                cp = RcsAuto.capc(db,ln.msis,new String[]{to},tk);
                p("send: thread " + th + " peer caps " + cp + " (1 RCS, 4 MLS launch " + Tgm.MTAG[1][1] + ", 8 MLS groups, 16 GSMA MLS v1), MLS start needs 1+4");
                if ((cp & 5) == 5) {
                    gt = to;
                    gm = new String[]{to};
                } else if ((cp & (1 | 4 | GSMA)) == (1 | GSMA) && (setToEncrypted || gsmaTry(cx,db,to))) {
                    // Messages (fork): the peer only advertises the GSMA standard (mls-version v1), e.g. an iPhone;
                    // a failed setup goes as plain RCS like before
                    p("send: thread " + th + " peer has only the GSMA MLS tags (caps " + cp + "), setting up encryption");
                    gt = to;
                    gm = new String[]{to};
                    gs = true;
                }
            }
            if (!ne && !end && mg.isEmpty() && mgok(md,fp,tk) && many && ur == null && !sj && !sp.getString(Tgm.ck("mls_chain",ln.msis,Tgm.APP),"").isEmpty()) {
                String gi = gidt(db,th);
                String[] gp = gi.isEmpty() || pe.length > 1 ? RcsAuto.nums(cx,ln,pe) : RcsAuto.ros(gi,ln.msis,tk);
                gp = java.util.Arrays.stream(gp).filter(n -> !n.equals(ln.msis)).toArray(String[]::new);
                if (!gi.isEmpty()) db.gadd(gi,false,gp);
                cp = RcsAuto.capc(db,ln.msis,gp,tk);
                if ((cp & 13) == 13) {
                    gt = db.rgid(th).isEmpty() && !gi.isEmpty() ? gi : RcsAuto.group(db,th,ln,gp,tk,cp);
                    gm = gp;
                }
            }
            if (gt != null) {
                try {
                    mg = Mtg.grp(cx,db,kds(sp,ln.msis),tk,ln.msis,gt,gm);
                    if (gs) p("send: thread " + th + " encryption w/ the standard-only peer is set up, group " + mg);
                } catch (IOException | java.security.GeneralSecurityException | IllegalStateException ex) {
                    if (gs || restartingEncryption || setToEncrypted) {
                        p("send: thread " + th + " encryption setup " + (restartingEncryption ? "(restart after end_mls)" : gs ? "w/ the standard-only peer" : "(chat set to Encrypted RCS)") + " failed" + (setToEncrypted ? "" : ", sending plain RCS") + ": " + ex);
                        if (gs && !setToEncrypted) db.sv("gsno:" + Db.ckey(gt), Long.toString(System.currentTimeMillis()));
                        mg = "";
                    } else {
                    RcsAuto.Way wy = RcsAuto.pick(md,fp,seen,live,true,many,false,cp);
                    if (wy == RcsAuto.Way.WAIT || wy == RcsAuto.Way.MLS) throw ex;
                    long un = pl(db.gv("mp:" + th), 0L);
                    if (un <= System.currentTimeMillis()) {
                        p("send: thread " + th + " not sent, MLS setup failed, asking to send w/o MLS: " + ex);
                        return MWRN + Tgm.fe(cx, String.valueOf(ex.getMessage()));
                    }
                    p("send: thread " + th + " goes w/o MLS until " + java.time.Instant.ofEpochMilli(un) + " after an MLS setup error: " + ex);
                    }
                }
            }
            // Messages (fork): a 1:1 chat set to Encrypted RCS that still has no encryption (the restart / setup
            // didn't work, or the peer shows no encryption support) asks before it switches to unencrypted RCS
            if (setToEncrypted && mg.isEmpty() && !live && tk != null) {
                p("send: thread " + th + " is set to Encrypted RCS but can't be encrypted now, asking to switch to unencrypted RCS");
                return CANT_ENCRYPT;
            }
            // Messages (fork): an encrypted group chat can't carry files yet, so a picture/file there asks first and,
            // only after "Send unencrypted" for this one message, goes as plain RCS. Nothing is downgraded w/o the
            // user's tap.
            boolean enc = !mg.isEmpty() || live && (md == Db.AUTO || md == Db.E2EE) && fp != Db.PETF;
            // Messages (fork): a 1:1 MLS chat sends pictures and files end-to-end encrypted, like Google
            // Messages / iPhones (FT-HTTP w/ <mls-file>); groups keep the old behavior
            if (ur != null && !mg.isEmpty() && !many && pe.length == 1 && tk != null && !sj && !ne) {
                p("send: thread " + th + " sends the file end-to-end encrypted");
                String to = RcsAuto.nums(cx,ln,pe)[0];
                long row = db.loc(th) ? db.proxy(th,pe[0]) : th;
                db.ssb(row,ln.sid);
                return RcsAuto.fsend(cx,db,th,row,ln,to,mg,tx,ur,tk,rq,wi);
            }
            if (ur != null && enc) {
                boolean one = !many && pe.length == 1 && tk != null && !sj;
                boolean ask = one && offer(cx,db,th,md,fp,tk);
                if (ask && fplOk(db,th)) {
                    p("send: thread " + th + " is encrypted, this file goes as plain RCS (user tapped Send unencrypted)");
                    String to = RcsAuto.nums(cx,ln,pe)[0];
                    long row = db.loc(th) ? db.proxy(th,pe[0]) : th;
                    db.ssb(row,ln.sid);
                    if (!rq.isEmpty()) p("send: thread " + th + ", rcs reply to " + rq);
                    return RcsAuto.send(cx,db,th,row,ln,to,false,tx,ur,tk,rq,wi);
                }
                p("send: thread " + th + " is encrypted and can't send files encrypted, "
                        + (ask ? "asking to send this one as plain RCS" : many ? "group chat, nothing sent" : "encrypted only, nothing sent"));
                if (ask) return FWRN;
                return many ? "Pictures and files can't be sent in an encrypted group chat yet. Nothing sent."
                        : "This chat only sends encrypted, and pictures and files can't be sent encrypted yet. Nothing sent.";
            }
            if (!mg.isEmpty()) {
                if (ur != null) return "No encrypted file-transfer channel. Nothing sent.";
                String gi = gidt(db,th);
                if (!gi.isEmpty()) return RcsAuto.mls(cx,db,th,ln,gi,gi,mg,tx,tk);
                return RcsAuto.mls(cx,db,th,ln,pe[0],RcsAuto.nums(cx,ln,pe)[0],mg,tx,tk);
            }
            // Messages (fork): a peer w/ RCS but no MLS at all (e.g. an iPhone) can't do encryption, so an
            // Automagic chat sends plain RCS right away instead of waiting for encryption that never comes.
            // Messages (fork): w/o an RCS registration an Automagic chat acts like RCS is off and texts
            // ...but never a chat w/ encrypted history: that one holds the message (no silent downgrade)
            boolean pr = tk == null && md == Db.AUTO && !pinned(cx,db,th) && (!seen || ne);
            if (pr) p("send: thread " + th + " has no RCS registration, sending as text");
            if (tk == null && md == Db.AUTO && seen && !ne) {
                p("send: thread " + th + " has encrypted history and no RCS registration, held");
                return "RCS isn't connected right now. This chat has been encrypted, so Messages won't switch it to "
                        + "an unencrypted text on its own. Nothing sent. To text anyway, set Transport to SMS/MMS in "
                        + "the chat details.";
            }
            if (!pr && !many && pe.length == 1 && offer(cx,db,th,md,fp,tk)) {
                if (cp < 0) cp = RcsAuto.capc(db,ln.msis,RcsAuto.nums(cx,ln,pe),tk);
                pr = nomls(cp);
                // Messages (fork): a chat that was encrypted before never drops to plain RCS on its own; it asks
                // (Send unencrypted), and after that tap it may go plain for a day like after a setup error
                if (pr && seen && !ne && pl(db.gv("mp:" + th), 0L) <= System.currentTimeMillis()) {
                    p("send: thread " + th + " was encrypted before and the peer shows no encryption support now (caps " + cp + "), asking first");
                    return MWRN + "this chat was end-to-end encrypted before, and the other phone doesn't show encryption support now.";
                }
                if (pr) p("send: thread " + th + " peer caps " + cp + ", RCS w/o MLS, sending plain RCS");
            }
            // Messages (fork): the same for a group: when its members don't all support group encryption,
            // waiting for it would never end, so it goes as plain RCS, or group MMS w/o RCS
            if (!pr && many && (pe.length > 1 || madeGroup) && fp == Db.PMLS && offer(cx,db,th,md,fp,tk)) {
                if (cp < 0) cp = RcsAuto.capc(db,ln.msis,RcsAuto.nums(cx,ln,pe),tk);
                if (!db.rgid(th).isEmpty()) cp |= 1;
                pr = groupCannotEncrypt(cp);
                if (pr && seen && !ne && !plain(db,th,md)) {
                    p("send: group thread " + th + " was encrypted before and its members don't all support it now (caps " + cp + "), asking first");
                    return MWRN + "this group was end-to-end encrypted before, and not every phone in it shows encryption support now.";
                }
                if (pr) p("send: group thread " + th + " shared caps " + cp + ", no group encryption, sending " + ((cp & 1) != 0 ? "plain RCS" : "group MMS"));
            }
            RcsAuto.Way way = RcsAuto.pick(md,ne ? Db.PNONE : fpq(cx,db,th,md,fp,pr),!ne && useq(db,th,md,seen,pr),live,tk!=null,many,ur!=null||sj,pr ? cp : -1);
            if (way == RcsAuto.Way.MLS) return msend(cx,db,th,tx,ur);
            if (way == RcsAuto.Way.WAIT && offer(cx,db,th,md,fp,tk)) return MWRN + NOTREADY;
            if (way == RcsAuto.Way.WAIT) return why(cx,db,th,md,fp,tk,seen,live,pr,cp);
            String ad = db.addr(th);
            boolean id = !db.loc(th) && ad.matches("[0-9a-f]{32}");
            if (pe.length == 0 || many && pe.length < 2 && !madeGroup) {
                if (id && tk != null && (md == Db.AUTO || md == Db.RCS)) way = RcsAuto.Way.RCS;
                else throw new IOException("Open a conversation with the full recipient list.");
            }
            String[] np = null;
            if (way == RcsAuto.Way.LOOK) {
                np = RcsAuto.nums(cx,ln,pe);
                if (cp < 0) cp = RcsAuto.capc(db,ln.msis,np,tk);
                if (many && !db.rgid(th).isEmpty()) cp |= 1;
                way = RcsAuto.pick(md,ne ? Db.PNONE : fpq(cx,db,th,md,fp,pr),!ne && useq(db,th,md,db.seen(th),pr),!ne && alive(db,th,ln.msis,tk,sp),true,many,ur!=null||sj,cp);
            }
            if (way == RcsAuto.Way.MLS) return msend(cx,db,th,tx,ur);
            if (way == RcsAuto.Way.WAIT && offer(cx,db,th,md,fp,tk)) return MWRN + NOTREADY;
            if (way == RcsAuto.Way.WAIT) return why(cx,db,th,md,fp,tk,seen,live,pr,cp);
            if (way == RcsAuto.Way.ETF) {
                if (id || many || ur != null || pe.length != 1) return "Legacy encryption supports direct text only. Nothing sent.";
                String to = RcsAuto.nums(cx,ln,pe)[0];
                return RcsAuto.etf(cx,db,th,db.proxy(th,pe[0]),ln,to,tx,tk,wi);
            }
            if (way == RcsAuto.Way.RCS) {
                if (!id && np == null) np = RcsAuto.nums(cx,ln,pe);
                String to;
                if (id || !many) {
                    to = id ? ad : np[0];
                } else {
                    try {
                        to = RcsAuto.group(db,th,ln,np,tk,md == Db.RCS ? -1 : cp);
                    } catch (IOException ex) {
                        // Messages (fork): when the RCS group can't be made (e.g. someone in it has no RCS), an
                        // Automatic group chat goes as group MMS
                        if (md != Db.AUTO) throw ex;
                        p("send: thread " + th + " can't make the RCS group, sending as group MMS: " + ex.getMessage());
                        return xms(cx,db,th,ln,pe,tx,ur,true);
                    }
                }
                long row = db.loc(th) ? db.proxy(th,many ? to : pe[0]) : th;
                db.ssb(row,ln.sid);
                if (!rq.isEmpty()) p("send: thread " + th + ", rcs reply to " + rq);
                return RcsAuto.send(cx,db,th,row,ln,to,many || id,tx,ur,tk,rq,wi);
            }
            if (!rq.isEmpty()) {
                p("send: thread " + th + ", reply to " + rq + " refused on " + way);
                return NORP;
            }
            if (id) throw new IOException("Carrier messaging needs the phone numbers for this group.");
            if (way == RcsAuto.Way.MMS) return xms(cx,db,th,ln,pe,tx,ur,true);
            if (way != RcsAuto.Way.SMS || pe.length != 1 || ur != null) throw new IOException("No transport for this message.");
            return xms(cx,db,th,ln,pe,tx,ur,false);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            p("send: thread " + th + " failed: " + ex);
            return "Send failed: " + Tgm.fe(cx, String.valueOf(ex.getMessage()));
        }
    }

    /**
     * Hands a message to the carrier transports.
     * @param cx  any context
     * @param db  the app database
     * @param th  the thread id
     * @param ln  the sending line
     * @param pe  the recipients
     * @param tx  the text body
     * @param ur  the file uri, or null
     * @param mms true to send MMS, false to send SMS
     * @return the transport receipt
     * @throws IOException when no sms service exists / the MMS build fails
     */
    private static String xms(Context cx, Db db, long th, Tel ln, String[] pe, String tx, String ur, boolean mms) throws IOException {
        if (mms) {
            return MmsOut.send(cx,db,th,ln,pe,tx,ur);
        }
        long row = db.proxy(th,pe[0]);
        db.ssb(row,ln.sid);
        long nw4 = System.currentTimeMillis();
        String key = db.add(row,1,tx,nw4,Db.WSMS,Db.SSEND,null,null,null,android.provider.Telephony.Sms.MESSAGE_TYPE_OUTBOX,nw4);
        p("send: thread " + th + ", sms row " + key + " in the outbox");
        boolean ok = false;
        try {
            String res = sms(cx,ln,pe[0],tx,key,th);
            ok = true;
            return res;
        } finally {
            if (!ok) db.sfin(key,false,-1);
        }
    }

    /** Messages (fork): the reason shown with the "Send without encryption" button. */
    static final String NOTREADY = "encryption isn't ready for this chat yet. You can send it as plain RCS, "
            + "which isn't end-to-end encrypted.";

    /** Messages (fork): the answer when a 1:1 chat set to Encrypted RCS can't be encrypted (Chat asks to switch). */
    static final String CANT_ENCRYPT = "Can't encrypt this chat right now.";

    /**
     * Messages (fork): tells if Settings > Chats > End-to-end encryption is off.
     * @param cx any context
     * @return true when Automatic chats send w/o MLS / legacy encryption
     */
    static boolean noE2ee(Context cx) {
        return cx.getSharedPreferences(Cid.PRF,0).getBoolean("noe2ee", false);
    }

    /** Messages (fork): the answer when an encrypted chat gets a picture/file (Chat shows Send unencrypted). */
    static final String FWRN = "Not sent: pictures and files can't be sent end-to-end encrypted yet. You can send "
            + "this one as plain RCS, which isn't end-to-end encrypted. Your texts stay encrypted.";

    /**
     * Messages (fork): lets the next file send of a chat go as plain RCS (one tap of Send unencrypted).
     * @param db the app database
     * @param th the thread id
     */
    static void fpl(Db db, long th) {
        db.sv("fpl:" + th, Long.toString(System.currentTimeMillis() + 120000L));
        p("send: thread " + th + " may send its next file as plain RCS");
    }

    /**
     * Messages (fork): takes the one-shot permission of {@link #fpl} (it's used up even when the send fails).
     * @param db the app database
     * @param th the thread id
     * @return true when the user allowed it in the last 2 minutes
     */
    static boolean fplOk(Db db, long th) {
        long un = pl(db.gv("fpl:" + th), 0L);
        if (un == 0L) return false;
        db.del("fpl:" + th);
        return un > System.currentTimeMillis();
    }

    /**
     * Messages (fork): tells if the user allowed this chat to go w/o MLS (Send without encryption, which
     * {@link #mpln} keeps for a day). Only for Automagic chats.
     * @param db the app database
     * @param th the thread id
     * @param md the resolved mode
     * @return true inside the window
     */
    static boolean plain(Db db, long th, int md) {
        return md == Db.AUTO && pl(db.gv("mp:" + th), 0L) > System.currentTimeMillis();
    }

    /**
     * Messages (fork): tells if the user pinned the chat's encryption pathway himself, in the advanced
     * chat details. A local (MLS) chat only defaults to MLS, which doesn't count.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return true for a pathway the user picked
     */
    static boolean pinned(Context cx, Db db, long th) {
        return Db.fpon(cx) && !db.gv("fp:" + th).isEmpty();
    }

    /**
     * Messages (fork): tells pick if the chat counts as having encrypted history. A chat inside the
     * {@link #plain} window doesn't, so Automagic picks RCS or SMS.
     * @param db   the app database
     * @param th   the thread id
     * @param md   the resolved mode
     * @param seen the chat's history flag
     * @return the flag to hand to {@link RcsAuto#pick}
     */
    static boolean useq(Db db, long th, int md, boolean seen, boolean pr) {
        return seen && !(pr || plain(db, th, md));
    }

    /**
     * Messages (fork): tells if looked-up caps show a peer w/ RCS but w/o any MLS support.
     * @param cp the caps bits, below 0 when unknown
     * @return true for RCS w/o MLS
     */
    static boolean nomls(int cp) {
        return cp >= 0 && (cp & 1) != 0 && (cp & 12) == 0;
    }

    /**
     * Messages (fork): tells if the looked-up caps the members of a group share rule out group encryption, which
     * needs RCS (1), our MLS version (4) and MLS groups (8) on every phone.
     * @param sharedCaps the caps bits all members share, below 0 when unknown
     * @return true when the group can't be encrypted
     */
    static boolean groupCannotEncrypt(int sharedCaps) {
        return sharedCaps >= 0 && (sharedCaps & 13) != 13;
    }

    /** Messages (fork): caps bit for a peer that advertises the GSMA MLS standard (+g.gsma.rcs.mls.mls-version=v1). */
    static final int GSMA = 16;

    /**
     * Messages (fork): tells if a send may set up encryption w/ a peer that only uses the GSMA standard (e.g. an
     * iPhone): end-to-end encryption is on and the last failed try for this number is over a day old.
     * @param cx any context
     * @param db the app database
     * @param to the peer number
     * @return true to try
     */
    static boolean gsmaTry(Context cx, Db db, String to) {
        if (noE2ee(cx)) return false;
        long no = pl(db.gv("gsno:" + Db.ckey(to)), 0L);
        if (no + 86400000L > System.currentTimeMillis()) {
            p("send: encryption w/ " + to + " failed less than a day ago, not trying again yet");
            return false;
        }
        return true;
    }

    /**
     * Messages (fork): the pathway to hand to pick. Inside the {@link #plain} window a chat that only
     * defaults to MLS is treated as having no pathway, so it may go as plain RCS.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @param md the resolved mode
     * @param fp the stored / default pathway
     * @return the pathway for pick
     */
    static int fpq(Context cx, Db db, long th, int md, int fp, boolean pr) {
        return fp == Db.PMLS && (pr || plain(db, th, md)) && !pinned(cx, db, th) ? Db.PNONE : fp;
    }

    /**
     * Messages (fork): the chat's transport as the user set it. A local (MLS) chat w/o a stored choice only
     * defaults to Encrypted RCS, which would keep e.g. an iPhone chat waiting forever, so it reads as
     * Automagic (which still uses MLS whenever the peer supports it).
     * @param db the app database
     * @param th the thread id
     * @return the stored mode
     */
    static int smode(Db db, long th) {
        return db.loc(th) && db.gv("md:" + th).isEmpty() ? Db.AUTO : db.mode(th);
    }

    /**
     * Messages (fork): tells if the last RCS lookup found the person of a 1:1 chat on RCS.
     * @param db the app database
     * @param th the thread id
     * @return true when the cached caps (any age) have the RCS bit
     */
    static boolean peerRcs(Db db, long th) {
        if (db.grp(th)) return false;
        String[] rc = db.rec(th);
        if (rc.length != 1) return false;
        int cp = db.cpb(rc, Long.MAX_VALUE, Long.MAX_VALUE);
        return cp >= 0 && (cp & 1) != 0;
    }

    /**
     * Messages (fork): logs why a send waits and gives the user the reason and the setting to change,
     * instead of a bare "Waiting for encryption".
     * @return the result text, ending in "Nothing sent."
     */
    static String why(Context cx, Db db, long th, int md, int fp, byte[] tk, boolean seen, boolean live,
            boolean pr, int cp) {
        int sm = db.mode(th);
        p("send: thread " + th + " waits: mode " + md + " (stored " + sm + ", default "
                + cx.getSharedPreferences(Cid.PRF, 0).getInt("defmode", Db.AUTO) + "), pathway " + fp
                + ", pinned " + pinned(cx, db, th) + ", token " + (tk != null) + ", history " + seen + ", mls live "
                + live + ", plain window " + plain(db, th, md) + ", peer w/o mls " + pr + ", caps " + cp);
        if (tk == null) return md == Db.RCS ? "This line needs an RCS registration. Nothing sent."
                : "Waiting for RCS registration. Nothing sent.";
        if (md == Db.E2EE && nomls(cp)) return "The other phone has RCS but doesn't support RCS encryption (MLS), "
                + "which is normal for iPhones right now. Encrypted RCS can't work with it. Set Transport in the chat "
                + "details to Automatic (encrypts when it can) or Plaintext RCS. Nothing sent.";
        if (md == Db.E2EE) return sm == Db.E2EE
                ? "This chat is set to Encrypted RCS only and encryption isn't ready. To send anyway, open the chat "
                + "details and set Transport to Automatic or Plaintext RCS. Nothing sent."
                : "Your Default transport is Encrypted RCS and encryption isn't ready for this chat. Change it in "
                + "Settings > About > advanced options, or set this chat's Transport in its details. Nothing sent.";
        if (fp == Db.PETF) return "This chat is pinned to legacy encryption, which isn't ready. Nothing sent.";
        if (fp == Db.PMLS && pinned(cx, db, th)) return "This chat's encryption pathway is pinned to MLS and "
                + "encryption isn't ready. Change Encryption pathway in the chat details to send. Nothing sent.";
        return "Waiting for encryption. Nothing sent.";
    }

    /**
     * Messages (fork): tells if a chat that waits for encryption may offer to send w/o it. Only Automagic
     * chats w/ an RCS registration whose pathway the user didn't pin to MLS / legacy encryption.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @param md the resolved mode
     * @param fp the stored / default pathway
     * @param tk the registration token, or null
     * @return true to offer
     */
    static boolean offer(Context cx, Db db, long th, int md, int fp, byte[] tk) {
        return md == Db.AUTO && tk != null && fp != Db.PETF && !(fp == Db.PMLS && pinned(cx, db, th));
    }

    /**
     * Lets a chat send w/o MLS for a day after an MLS setup error.
     * @param db the app database
     * @param th the thread id
     */
    static void mpln(Db db, long th) {
        long un = System.currentTimeMillis() + MPW;
        db.sv("mp:" + th, Long.toString(un));
        p("send: thread " + th + " may go w/o MLS until " + java.time.Instant.ofEpochMilli(un));
    }

    /**
     * Checks if a chat may use an MLS group that Bugle / Mtg set up.
     * @param md the chat transport mode
     * @param fp the chat encryption pick
     * @param tk the RCS-scope token, or null
     * @return true when the mode allows MLS and the line has a token
     */
    static boolean mgok(int md, int fp, byte[] tk) {
        return (md == Db.AUTO || md == Db.E2EE) && fp != Db.PETF && tk != null;
    }

    /**
     * Reads the 1:1 MLS group id that this line shares w/ the peer of a thread.
     * @param cx any context
     * @param db app database
     * @param th the thread
     * @param ln the sending line
     * @param sp the rcsc prefs
     * @return the group id text, or an empty string when the line has no MLS cert / the chat has no group
     * @throws IOException when the peer number doesn't normalize to E.164
     */
    static String mgid(Context cx, Db db, long th, Tel ln, android.content.SharedPreferences sp) throws IOException {
        if (sp.getString(Tgm.ck("mls_chain",ln.msis,Tgm.APP),"").isEmpty()) return "";
        String gi = gidt(db,th);
        if (!gi.isEmpty()) return db.gv("mg:" + ln.msis + ":" + gi);
        String[] pe = db.rec(th);
        if (pe.length != 1 || db.grp(th)) return "";
        return db.gv("mg:" + ln.msis + ":" + RcsAuto.nums(cx,ln,pe)[0]);
    }

    /**
     * Checks whether an MLS group of a line carries end_mls, so sends skip MLS until the group revives.
     * @param cx any context
     * @param ln the line
     * @param mg the group id text, or an empty string for none
     * @return true when the group ended MLS
     * @throws IOException                            when the line has no MLS cert / the group controls don't parse
     * @throws java.security.GeneralSecurityException when the MLS store fails
     */
    static boolean ended(Context cx, Tel ln, String mg) throws IOException, java.security.GeneralSecurityException {
        return !mg.isEmpty() && Mtg.over(MlsIn.open(cx,ln.msis),mg.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Gets the RCS group id of a thread.
     * @param db the app database
     * @param th the thread id
     * @return the group id / an empty string when the thread has none
     */
    static String gidt(Db db, long th) {
        String ad = db.addr(th);
        if (!db.loc(th) && ad.matches("[0-9a-f]{32}")) return ad;
        return db.rgid(th);
    }

    /**
     * Reads the members of a group from Jibe (GetGroupInfo) and stores them.
     * @param cx any context
     * @param db the app database
     * @param gi the group id
     * @param ms the line to ask from, in E.164
     * @return true when the members got stored, false when the line has no RCS registration / the call fails
     */
    static boolean gros(Context cx, Db db, String gi, String ms) {
        byte[] tk = areg(cx.getSharedPreferences(Cid.PRF,0), ms);
        if (tk == null) {
            p("group " + gi + ": no RCS registration on " + ms + ", members not read");
            return false;
        }
        try {
            String[] ot = RcsAuto.ros(gi, ms, tk);
            String[] al = java.util.Arrays.copyOf(ot, ot.length + 1);
            al[ot.length] = ms;
            db.gadd(gi, true, al);
            return true;
        } catch (IOException ex) {
            err("error reading members of group " + gi + " on " + ms, ex);
            return false;
        }
    }

    /**
     * Fills in the members of a group thread that has none stored, using the first line that can read them.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     */
    static void gfill(Context cx, Db db, long th) {
        String gi = gidt(db, th);
        if (gi.isEmpty() || db.drec(th).length > 0) return;
        for (Tel t4 : lns(cx)) if (!t4.msis.isEmpty() && gros(cx, db, gi, t4.msis)) return;
    }

    /**
     * Messages (fork): reads who's in a group from the server and stores it, from the line the group uses.
     * @param cx any context
     * @param db the app database
     * @param th the thread id
     * @return true when the server answered
     */
    static boolean readGroupMembers(Context cx, Db db, long th) {
        String group = gidt(db, th);
        if (group.isEmpty()) return false;
        try {
            return gros(cx, db, group, GroupChat.ownNumberInGroup(cx, db, th));
        } catch (IOException ex) {
            p("group " + group + ": members not read: " + ex.getMessage());
            return false;
        }
    }

    static final String[] DN = {"NONE", "E2EE", "GROUP_E2EE",
            "MMS_GROUP_UPGRADE_METRICS_COLLECTION", "MULTI_DEVICE", "TACHYGRAM"};

    /**
     * Looks up the RCS caps of a number from a line that's already registered.
     * @param cx any context
     * @param n  the number
     * @return    the caps bits (1 RCS, 4 MLS, 8 MLS groups), or -1 when no line holds a token
     * @throws IOException when the lookup fails on every line that tried
     */
    static int rcap(Context cx, String n) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String e = Db.ckey(n);
        IOException la = null;
        for (Tel t4 : lns(cx)) {
            byte[] tk = areg(sp, t4.msis);
            if (tk == null || t4.msis.equals(e)) continue;
            try {
                return RcsAuto.caps(Db.one(cx), t4.msis, new String[]{e}, tk);
            } catch (IOException ex) {
                la = ex;
            }
        }
        if (la != null) throw la;
        return -1;
    }

    /**
     * Asks Jibe what one peer registration holds and formats it for the user interface.
     * Advanced mode shows this inside a chat, per the account holder request.
     * @param cx any context
     * @param ad the peer address
     * @return a multi line report, or one line naming what refused
     */
    static String tinf(Context cx, String ad) {
        return tinf(cx, ad, -1);
    }

    /**
     * Asks Jibe what a peer registration holds, from a named line, and formats it for the user interface.
     * @param cx any context
     * @param ad the peer address
     * @param sb the subscription id of the line, or a value below zero for the chosen line
     * @return a multi line report, or a line naming what refused
     */
    static synchronized String tinf(Context cx, String ad, int sb) {
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        mrc();
        try {
            Tel t4 = tsb(cx, sb);
            Tgm g4 = tg(cx, t4);
            byte[] tk = tok(cx);
            Tgm.WIRE = 2;
            Http.Rsp r4 = g4.lookupReg(new String[]{t4.msis, ad}, tk);
            int gs = Tgm.gst(r4);
            if (gs != 0 || r4.body == null || r4.body.length < 6) {
                return "lookup grpc-status " + gs + " for " + t4.msis + " and " + ad;
            }
            return xrep(Tgm.dfr5(r4.body));
        } catch (IOException | RuntimeException e4) {
            err("tinf failed", e4);
            return "lookup failed: " + e4;
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
        }
    }

    /**
     * Walks a LookupRegistered answer and formats every entry it holds.
     * The caller asks about the line it's on as well as the peer, so the report shows
     * whether the server sees the caller registration at all.
     * @param b4 the unframed response body
     * @return the report, or a line saying the answer named no registration
     * @throws IOException when the body does not decode
     */
    static String xrep(byte[] b4) throws IOException {
        StringBuilder sb = new StringBuilder();
        Pbr r4 = new Pbr(b4);
        int n4 = 0;
        while (r4.more()) {
            r4.next();
            if (r4.fld == 4 && r4.wt == 2) {
                n4++;
                sb.append("--- entry ").append(n4).append(" ---\n");
                xone(r4.blob(), sb);
            } else {
                r4.skip();
            }
        }
        return n4 == 0 ? "the answer named no registration" : sb.toString();
    }

    /**
     * Reads one length delimited field out of a message.
     * @param b4 the message bytes, or null
     * @param wt the field number to find
     * @return the field bytes, or an empty array when absent
     * @throws IOException when the body does not decode
     */
    static byte[] fld(byte[] b4, int wt) throws IOException {
        if (b4 == null) {
            return new byte[0];
        }
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == wt && r4.wt == 2) {
                return r4.blob();
            }
            r4.skip();
        }
        return new byte[0];
    }

    /**
     * Formats one registration result into the report.
     * @param b4 the result bytes
     * @param sb the report under construction
     * @throws IOException when the body does not decode
     */
    static void xone(byte[] b4, StringBuilder sb) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                sb.append("address   ").append(idn(r4.blob())).append('\n');
            } else if (r4.fld == 3 && r4.wt == 2) {
                byte[] c4 = r4.blob();
                sb.append("caps      ");
                for (byte v4 : c4) {
                    int n4 = v4 & 255;
                    sb.append(n4 < DN.length ? DN[n4] : Integer.toString(n4)).append(' ');
                }
                sb.append('\n');
            } else if (r4.fld == 2 && r4.wt == 0) {
                sb.append("status    ").append(r4.vi()).append('\n');
            } else if (r4.fld == 8 && r4.wt == 2) {
                sb.append("key block ").append(r4.blob().length)
                        .append(" bytes, encrypted rcs ready\n");
            } else if (r4.fld == 5 && r4.wt == 2) {
                xins(r4.blob(), sb);
            } else {
                r4.skip();
            }
        }
    }

    /**
     * Formats one instance record, with its key and every feature tag.
     * @param b4 the instance bytes
     * @param sb the report under construction
     * @throws IOException when the body does not decode
     */
    static void xins(byte[] b4, StringBuilder sb) throws IOException {
        sb.append("instance\n");
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                sb.append("  uuid    ").append(new String(r4.blob(), StandardCharsets.UTF_8))
                        .append('\n');
            } else if (r4.fld == 3 && r4.wt == 2) {
                byte[] k4 = r4.blob();
                byte[] pb = fld(k4, 2);
                sb.append("  key     type ").append(kty(k4)).append(", ")
                        .append(pb.length).append(" bytes, ").append(Sip.hex(pb)).append('\n');
            } else if (r4.fld == 6 && r4.wt == 2) {
                byte[] g4 = r4.blob();
                sb.append("  tag     ").append(uon(fld(g4, 1))).append(" = ")
                        .append(uon(fld(g4, 2))).append('\n');
            } else {
                r4.skip();
            }
        }
    }

    /**
     * Reads the key type enum out of a key message.
     * @param b4 the key bytes
     * @return the enum value, or 0 when absent
     * @throws IOException when the body does not decode
     */
    static int kty(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 0) {
                return (int) r4.vi();
            }
            r4.skip();
        }
        return 0;
    }

    /**
     * Hands a text message to the radio over SMS, w/ a sent result per part and a delivery report on the last part.
     * @param cx  any context
     * @param t4  the telephony identity, for the subscription id
     * @param ad  the destination address
     * @param tx  the text body
     * @param key the row key that {@link Srx} writes the results to, or null for a send w/o a row (an SMS reaction)
     * @param th  the system thread id, for the failed notification
     * @return a line naming the part count
     * @throws IOException when no sms service exists
     */
    static String sms(Context cx, Tel t4, String ad, String tx, String key, long th) throws IOException {
        android.telephony.SmsManager sm = Tel.smgr(cx, t4.sid);
        java.util.ArrayList<String> pr = sm.divideMessage(tx);
        int n4 = pr.size();
        String tag = key == null ? "r" + System.nanoTime() : key;
        boolean dlv = key != null && Tgm.rcon(cx, 3, ad);
        java.util.ArrayList<android.app.PendingIntent> si = new java.util.ArrayList<>();
        java.util.ArrayList<android.app.PendingIntent> di = new java.util.ArrayList<>();
        for (int p4 = 0; p4 < n4; p4++) {
            si.add(Srx.spi(cx, Srx.SNT, tag, p4, th));
            di.add(dlv && p4 == n4 - 1 ? Srx.spi(cx, Srx.DLV, tag, p4, th) : null);
        }
        Db db = Db.one(cx);
        db.sv("sp:" + tag, n4 + "," + android.app.Activity.RESULT_OK + ",-1");
        p("sms: " + tag + " to " + ad + ", " + n4 + " part(s), delivery report " + (dlv ? "asked" : "off"));
        boolean ok = false;
        try {
            if (n4 == 1) sm.sendTextMessage(ad, null, tx, si.get(0), di.get(0));
            else sm.sendMultipartTextMessage(ad, null, pr, si, di);
            ok = true;
        } finally {
            if (!ok) db.del("sp:" + tag);
        }
        return "sms handed to the radio, " + n4 + " part(s)";
    }

    /** Takes the sent results and delivery reports of SMS sends and writes them to the rows. */
    public static final class Srx extends android.content.BroadcastReceiver {
        static final String SNT = "app.kururin.messages.SMS_SENT";
        static final String DLV = "app.kururin.messages.SMS_DELIVERED";

        /**
         * Builds the sent / delivered PendingIntent for an SMS part. It's mutable, so the errorCode, pdu, and format extras from the radio land.
         * @param cx  any context
         * @param act {@link #SNT} / {@link #DLV}
         * @param tag the send tag, a row key / a reaction tag
         * @param p4  the part index
         * @param th  the system thread id
         * @return the broadcast PendingIntent
         */
        static android.app.PendingIntent spi(Context cx, String act, String tag, int p4, long th) {
            android.content.Intent in = new android.content.Intent(act,
                    android.net.Uri.parse("jjsms:" + android.net.Uri.encode(tag) + "/" + p4), cx, Srx.class)
                    .putExtra("tag", tag).putExtra("part", p4).putExtra("th", th);
            return android.app.PendingIntent.getBroadcast(cx, p4, in, android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | (android.os.Build.VERSION.SDK_INT >= 31 ? android.app.PendingIntent.FLAG_MUTABLE : 0));
        }

        /**
         * Hands a sent result to {@link #sres} / a delivery report to {@link #sdlv}.
         * @param cx any context
         * @param in the result intent
         */
        @Override
        public void onReceive(Context cx, android.content.Intent in) {
            String act = in.getAction();
            String tag = in.getStringExtra("tag");
            if (tag == null) {
                p("sms result with action " + act + " names no send, ignored");
                return;
            }
            try {
                if (SNT.equals(act)) sres(cx, tag, in.getIntExtra("part", -1), in.getLongExtra("th", -1L), getResultCode(), in.getIntExtra("errorCode", -1));
                else if (DLV.equals(act)) sdlv(cx, tag, in.getByteArrayExtra("pdu"), in.getStringExtra("format"));
                else p("sms result with action " + act + " ignored");
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                err("writing the sms result for " + tag, ex);
            }
        }

        /**
         * Counts the sent result of an SMS part, then hands it to a Constellation run, writes the row state, and posts the failed notification once every part reports.
         * @param cx  any context
         * @param tag the send tag
         * @param p4  the part index
         * @param th  the system thread id
         * @param rc  the result code, {@code Activity.RESULT_OK} / a {@code SmsManager} RESULT_ value
         * @param ec  the radio error code, -1 when the radio gave none
         * @throws NumberFormatException when the pending send entry has an invalid count
         * @throws IllegalStateException when the provider updates no row
         */
        static void sres(Context cx, String tag, int p4, long th, int rc, int ec) {
            Db db = Db.one(cx);
            String[] sp = db.gv("sp:" + tag).split(",", 3);
            if (sp.length < 3) {
                p("sms: sent result " + rc + " for " + tag + " part " + p4 + ", no send waits on it");
                return;
            }
            int left = Integer.parseInt(sp[0]) - 1;
            int frc = Integer.parseInt(sp[1]);
            int fec = Integer.parseInt(sp[2]);
            if (rc != android.app.Activity.RESULT_OK && frc == android.app.Activity.RESULT_OK) {
                frc = rc;
                fec = ec;
            }
            p("sms: " + tag + " part " + p4 + " sent result " + rc + ", error code " + ec + ", " + left + " part(s) left");
            if (left > 0) {
                db.sv("sp:" + tag, left + "," + frc + "," + fec);
                return;
            }
            db.del("sp:" + tag);
            Cns.mres(tag, frc, fec);
            boolean ok = frc == android.app.Activity.RESULT_OK;
            if (tag.startsWith("r")) p("sms: reaction " + tag + (ok ? " sent" : " not sent"));
            else if (db.gv(tag).isEmpty()) p("sms: row " + tag + " is gone, result " + frc + " dropped");
            else db.sfin(tag, ok, fec);
            if (!ok) Notify.failed(cx, th, "error sending SMS: result code " + frc + ", error code " + fec);
        }

        /**
         * Reads an SMS delivery report and writes its status to the row (the 3gpp2 delivered status maps to STATUS_COMPLETE, like Bugle).
         * @param cx  any context
         * @param tag the row key
         * @param pdu the status report PDU, or null
         * @param fmt the PDU format, 3gpp / 3gpp2
         * @throws IllegalStateException when the provider updates no row
         */
        static void sdlv(Context cx, String tag, byte[] pdu, String fmt) {
            android.telephony.SmsMessage sm = pdu == null ? null : android.telephony.SmsMessage.createFromPdu(pdu, fmt);
            if (sm == null) {
                p("sms: delivery report for " + tag + " holds no message, format " + fmt);
                return;
            }
            int st = sm.getStatus();
            if (st == 0x20000) st = android.provider.Telephony.Sms.STATUS_COMPLETE;
            p("sms: delivery report for " + tag + ", format " + fmt + ", status " + st);
            Db db = Db.one(cx);
            if (db.gv(tag).isEmpty()) {
                p("sms: row " + tag + " is gone, delivery report dropped");
                return;
            }
            db.sdr(tag, st);
        }
    }

    /**
     * Builds the Etouffee crypto bound to the local store and the stored identity.
     * @param cx any context
     * @param db the local store
     * @return the crypto, ready for gen, x3dh, enc and dec
     * @throws IOException when checkin or the identity keys fail
     */
    static Etf etf(Context cx, Db db) throws IOException {
        mrc();
        Cid c4 = new Cid(cx);
        c4.ready(new Http());
        return new Etf(db, c4);
    }

    /**
     * Decrypts one inbound Etouffee part and reads the text out of the envelope it holds.
     * The envelope is the one Etf.env builds, so field 2 is the content type and field 3 is the
     * body. A body whose type is not a text type reads as empty, because this client stores text.
     * @param cx any context
     * @param db the local store
     * @param ad the msisdn that sent the part, which keys the stored session
     * @param eb the ciphertext out of the part
     * @return the text of the envelope, or empty when the envelope holds no text body
     * @throws IOException when no session exists for the address, the tag fails, or the
     *     envelope does not decode
     */
    static String edc(Context cx, Db db, String ad, byte[] eb) throws IOException {
        byte[] pe = etf(cx, db).dec(ad, eb);
        byte[] mt = fld(pe, 2);
        if (mt.length == 0 || !new String(mt, StandardCharsets.UTF_8).startsWith("text/")) {
            return "";
        }
        return new String(fld(pe, 3), StandardCharsets.UTF_8);
    }

    /**
     * Publishes our prekeys, fetches the peer bundle and opens an Etouffee session.
     * It runs SetPreKeys when no prekey batch exists yet.
     * @param g4 the shared client
     * @param e4 the crypto
     * @param tk the verified auth token
     * @param ad the peer address
     * @return null when the session opened, else one line naming what refused
     * @throws IOException when a call fails on the wire or a crypto step fails
     */
    static String x3dh(Tgm g4, Etf e4, byte[] tk, String ad) throws IOException {
        Tgm.WIRE = 2;
        if (CTX.getSharedPreferences(Cid.PRF, 0).getLong("etf_pub", 0L) == 0L) {
            e4.gen();
            Http.Rsp pr = g4.rpc(Tgm.REG, "SetPreKeys", e4.sreq(g4, tk));
            int ps = Tgm.gst(pr);
            p("etouffee: SetPreKeys grpc-status " + ps);
            if (ps != 0) {
                return "etouffee: SetPreKeys grpc-status " + ps;
            }
            CTX.getSharedPreferences(Cid.PRF, 0).edit()
                    .putLong("etf_pub", System.currentTimeMillis() / 1000L).commit();
        }
        Http.Rsp br = g4.rpc(Tgm.REG, "GetPreKeyBatch", e4.greq(g4, tk, ad, new String[0]));
        int bs = Tgm.gst(br);
        p("etouffee: GetPreKeyBatch grpc-status " + bs);
        if (bs != 0 || br.body == null || br.body.length < 6) {
            return "etouffee: GetPreKeyBatch grpc-status " + bs;
        }
        java.util.ArrayList<byte[]> bl = Etf.bndl(Tgm.dfr5(br.body));
        p("etouffee: peer published " + bl.size() + " prekey bundle(s)");
        if (bl.isEmpty()) {
            return "etouffee: the peer published no prekey bundle";
        }
        e4.x3dh(ad, bl.get(0));
        return null;
    }

    /**
     * Reads an attachment into memory through the content resolver.
     * @param cx any context
     * @param u4 the content uri the picker returned
     * @return the whole file as bytes
     * @throws IOException when the uri does not open or the read fails
     */
    static byte[] rdu(Context cx, android.net.Uri u4) throws IOException {
        java.io.InputStream in = cx.getContentResolver().openInputStream(u4);
        if (in == null) {
            throw new IOException("the content resolver gave no stream for " + u4);
        }
        try {
            return Http.rest(in);
        } finally {
            in.close();
        }
    }

    /**
     * Pulls the queue of every active line and stores each message.
     * A dual sim phone drains both lines, because each registration holds a separate queue.
     * @param cx any context
     * @param db the local store
     * @return one line per active line, naming what came back
     */
    static String pull(Context cx, Db db) {
        StringBuilder o4 = new StringBuilder();
        for (Tel t4 : lns(cx)) {
            if (o4.length() != 0) {
                o4.append("; ");
            }
            o4.append(t4.msis).append(": ").append(pul1(cx, db, t4));
        }
        return o4.toString();
    }

    /**
     * Pulls the queued inbound RCS messages of one line and stores each one.
     * It reads the stored RCS-scope token and renews no registration. A message that won't store
     * gets no ack until a resend of it lands, so the server keeps it.
     * It holds the RcsClient monitor, because Push.Hub stores stream messages through the same
     * static scope, line and wire fields.
     * @param cx any context
     * @param db the local store
     * @param t4 the line to drain
     * @return one line naming what came back
     */
    static synchronized String pul1(Context cx, Db db, Tel t4) {
        if (!RcsKeep.role(cx)) {
            return "pull skipped, this app isn't the default SMS app";
        }
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        mrc();
        try {
            Tgm g4 = tg(cx, t4);
            byte[] tk = areg(cx.getSharedPreferences(Cid.PRF, 0), t4.msis);
            if (tk == null) {
                return "no usable RCS token for " + t4.msis;
            }
            Tgm.WIRE = 2;
            int n4 = 0;
            boolean more = true;
            boolean rt = true;
            while (more) {
                Http.Rsp r4 = g4.pullMsg(tk);
                int gs = Tgm.gst(r4);
                if (gs == 16 && rt) {
                    rt = false;
                    tk = r16(cx, t4);
                    mrc();
                    Tgm.WIRE = 2;
                    continue;
                }
                if (gs != 0) {
                    return "pull grpc-status " + gs + Tgm.xtr(r4);
                }
                if (r4.body == null || r4.body.length < 5) {
                    return "pull grpc-status 0 with a "
                            + (r4.body == null ? 0 : r4.body.length) + " byte body";
                }
                java.util.ArrayList<String> ids = new java.util.ArrayList<>();
                int held = 0;
                more = false;
                Pbr r5 = new Pbr(Tgm.dfr5(r4.body));
                while (r5.more()) {
                    r5.next();
                    if (r5.fld == 2 && r5.wt == 2) {
                        byte[] m5 = r5.blob();
                        String id;
                        try {
                            id = inb(cx, db, g4, tk, m5, t4.sid);
                        } catch (IOException | RuntimeException e4) {
                            id = pfl(cx, db, g4, tk, m5, e4);
                        }
                        if (id == null) held++;
                        else ids.add(id);
                    } else if (r5.fld == 3 && r5.wt == 0) {
                        more = r5.vi() != 0;
                    } else {
                        r5.skip();
                    }
                }
                n4 += ids.size();
                if (ids.isEmpty()) {
                    if (held > 0) return "Messages held for framing or authentication: " + held + ". No delivery receipt";
                    break;
                }
                int as = Tgm.gst(g4.ackMsg(tk, ids));
                p("pull: acked " + ids.size() + " message(s), grpc-status " + as);
                if (as != 0) {
                    return "pull ok, " + n4 + " message(s), ack grpc-status " + as;
                }
                if (held > 0) return "Received " + n4 + " messages. Messages held for framing or authentication: " + held;
            }
            return "pull ok, " + n4 + " message(s)";
        } catch (IOException | RuntimeException e4) {
            err("pull failed", e4);
            return "pull failed: " + e4;
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
        }
    }

    /**
     * Runs the due local retries of MLS parts that didn't decrypt, for every line.
     * It holds the RcsClient monitor, because a receipt goes out through the same static scope and wire fields as pul1.
     * @param cx any context
     * @param db the local store
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static synchronized void mrty(Context cx, Db db) {
        if (!RcsKeep.role(cx)) {
            p("mls: local retries skipped, this app isn't the default SMS app");
            return;
        }
        if (MlsIn.due(db) > System.currentTimeMillis()) return;
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        mrc();
        try {
            java.util.HashMap<String, Tel> ls = new java.util.HashMap<>();
            for (Tel t4 : lns(cx)) ls.put(t4.msis, t4);
            java.util.HashMap<String, Tgm> gm = new java.util.HashMap<>();
            java.util.HashMap<String, byte[]> tm = new java.util.HashMap<>();
            for (String k4 : db.kvm("mr:").keySet()) {
                int c4 = k4.indexOf(':', 3);
                String ln = c4 < 0 ? "" : k4.substring(3, c4);
                if (!gm.containsKey(ln)) {
                    Tel t4 = ls.get(ln);
                    Tgm g4 = null;
                    byte[] tk = null;
                    if (t4 == null) {
                        p("mls: line " + ln + " of " + k4 + " isn't active, its local retries send no receipt");
                    } else {
                        try {
                            g4 = tg(cx, t4);
                            tk = areg(cx.getSharedPreferences(Cid.PRF, 0), ln);
                        } catch (IOException | RuntimeException e4) {
                            err("building the client of line " + ln + ", its local retries send no receipt: ", e4);
                        }
                    }
                    gm.put(ln, g4);
                    tm.put(ln, tk);
                }
                Tgm.WIRE = 2;
                MlsIn.rtry(cx, db, ln, gm.get(ln), tm.get(ln), k4);
            }
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
        }
    }

    /**
     * Messages (fork): tells if a failure report about a sent message comes from the chat that message went to:
     * the same RCS group, or (1:1) the person the chat is with.
     * @param db  the app database
     * @param key the sent message's row key
     * @param ad  who sent the report, in E.164
     * @param gi  the RCS group the report names, or empty
     * @return true when the report may act on the message
     */
    static boolean fromItsChat(Db db, String key, String ad, String gi) {
        long thread = db.rowThread(key);
        if (thread == 0) return false;
        long local = pl(db.gv("pxr:" + thread), 0L);
        long[] chats = local != 0 ? new long[]{thread, local} : new long[]{thread};
        String sender = ad == null ? "" : ad.replaceAll("[^0-9]", "");
        for (long t : chats) {
            if (!gi.isEmpty()) {
                if (gi.equals(gidt(db, t))) return true;
                continue;
            }
            String[] people = db.rec(t);
            if (people.length != 1 || db.grp(t)) continue;
            String person = people[0].replaceAll("[^0-9]", "");
            if (!sender.isEmpty() && (person.endsWith(sender) || sender.endsWith(person)) && Math.min(person.length(), sender.length()) >= 7) return true;
        }
        return false;
    }

    /**
     * Handles a failed delivery report for a message this line sent, like Bugle (bs2/ddkl.smali L6427). An MLS message the peer failed to decrypt gets resent once in the current epoch, like Bugle (bs10/ddpq.smali L575, L767, bs6/ddpx.smali L836).
     * @param cx any context
     * @param db the local store
     * @param g4 the transport
     * @param tk the auth token
     * @param id the inbox id of the report
     * @param ad the report sender in E.164
     * @param gi the group id, or an empty string
     * @param rm the message id the report names, or null
     * @param xm the report XML
     * @return the inbox id, which the caller acks
     */
    private static String nack(Context cx, Db db, Tgm g4, byte[] tk, String id, String ad, String gi, String rm, String xm) {
        String cr = frsn(xm, "mls-client-failure-reason");
        String sr = frsn(xm, "mls-server-failure-reason");
        p("mls: processing a negative delivery receipt " + id + " from " + ad + " for " + rm + ", client_failure_reason=" + cr + ", server_failure_reason=" + sr);
        String key = rm == null ? "" : db.gv("x:" + rm);
        String[] mv = key.isEmpty() ? new String[0] : db.gv(key).split(",", 4);
        if (mv.length < 2 || !rm.equals(db.gv("w:" + key)) || Integer.toString(Db.SNONE).equals(mv[1])) {
            p("mls: negative delivery receipt for " + rm + " names no current outgoing row, skipped");
            return id;
        }
        // Messages (fork): only someone in the chat the message went to may ask for it again; a report from
        // anyone else is ignored (the message stays as it was)
        if (!fromItsChat(db, key, ad, gi)) {
            p("mls: negative delivery receipt " + id + " for " + rm + " comes from outside that chat, ignored");
            return id;
        }
        db.sxs(key, 0, Db.SFAIL);
        String old = db.gv("mo:" + key);
        if (!"failed-to-decrypt".equals(cr) || !Integer.toString(Db.WMLS).equals(mv[0]) || !old.isEmpty()) {
            RcsAuto.got(cx, db, rm);
            p("mls: message " + rm + " marked failed" + (old.isEmpty() ? "" : ", it resends " + old + " already, no second resend"));
            return id;
        }
        String to = gi.isEmpty() ? ad : gi;
        String gp = db.gv("mg:" + g4.msis() + ":" + to);
        try {
            if (gp.isEmpty()) throw new IOException("line " + g4.msis() + " holds no MLS group for " + to);
            String nid = Mtg.send(MlsIn.open(cx, g4.msis()), tk, to, gp.getBytes(StandardCharsets.UTF_8),
                    db.mtx(Long.parseLong(key.substring(2))), rm);
            db.lnk(nid, key);
            db.sv("mo:" + key, rm);
            db.sxs(key, 0, Db.SSENT);
            p("mls: FTD message marked for resending: original_message_id=" + rm + ", resent as " + nid);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            RcsAuto.got(cx, db, rm);
            err("resending " + rm + ", marked failed: ", ex);
        }
        return id;
    }

    /**
     * Reads a failure reason out of a failed delivery report.
     * @param xm the report XML
     * @param nm the reason element, mls-client-failure-reason / mls-server-failure-reason
     * @return the name of its first child element, or "none" when the report has no such element
     */
    private static String frsn(String xm, String nm) {
        java.util.regex.Matcher m4 = java.util.regex.Pattern
                .compile("<(?:[\\w.-]+:)?" + nm + "\\s*>\\s*<(?:[\\w.-]+:)?([\\w.-]+)").matcher(xm);
        return m4.find() ? m4.group(1) : "none";
    }

    /**
     * Logs a failed store of an inbound message w/ its try count, and holds it on the server until a resend of it lands.
     * @param cx any context
     * @param db the local store
     * @param g4 the transport
     * @param tk the auth token
     * @param b4 the InboxMessage bytes
     * @param e4 the store error
     * @return the message id when a resend of it landed, else null, so the message gets no ack
     * @throws IOException when the message bytes don't decode
     */
    static String pfl(Context cx, Db db, Tgm g4, byte[] tk, byte[] b4, Exception e4) throws IOException {
        String id = wid(b4);
        String rs = db.gv("pfa:" + id);
        if (!rs.isEmpty()) {
            db.del("pfn:" + id);
            err("storing message " + id + ", its resend " + rs + " landed, so it gets an ack", e4);
            return id;
        }
        String k4 = "pfn:" + id;
        int n4 = pi(db.gv(k4), 0) + 1;
        db.sv(k4, Integer.toString(n4));
        err("storing message " + (id.isEmpty() ? "with no id" : id) + ", try " + n4 + ", held", e4);
        if (n4 >= MlsIn.RMAX && !id.isEmpty()) MlsIn.hold(cx, db, g4, tk, id, b4);
        return null;
    }

    /**
     * Reads the server id of an InboxMessage.
     * @param b4 the InboxMessage bytes
     * @return the field 1 id, or an empty string when absent
     * @throws IOException when the bytes do not decode
     */
    static String wid(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                return new String(r4.blob(), StandardCharsets.UTF_8);
            }
            r4.skip();
        }
        return "";
    }

    /**
     * Reads the group id out of the conversation Id an inbound message carries at field 10.
     * bs9/gqpy.smali declares the Id with field 1 as the type and field 2 as the value, and a
     * live PullMessages capture reads type 2 with the 32 hex group id beside it.
     * @param b4 the serialized Id
     * @return the 32 hex character group id, or an empty string when the Id names one person
     * @throws IOException when the Id does not decode
     */
    static String gid(byte[] b4) throws IOException {
        long ty = 0;
        String vl = "";
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 0) {
                ty = r4.vi();
            } else if (r4.fld == 2 && r4.wt == 2) {
                vl = new String(r4.blob(), StandardCharsets.UTF_8);
            } else {
                r4.skip();
            }
        }
        return ty == 2 && vl.length() == 32 ? vl : "";
    }

    /**
     * Stores one inbound message out of a PullMessages answer.
     * bs9/gqqx.smali declares field 2 as a repeated Lgqpz, which is the same body type
     * SendMessage carries in Lgqqb field 2, so an inbound message mirrors an outbound one.
     * A sender that is neither an E.164 number nor a 32 hex group id takes no receipt, because
     * a service sender such as prekey_manager answers grpc 3 to one.
     * A live receipt from Bugle can also arrive as a bare message/imdn+xml part with no type
     * field. That part updates the receipt state of the row it names and lands no row (a failed one goes to nack).
     * @param cx any context
     * @param db the local store
     * @param g4 the transport
     * @param tk the auth token
     * @param b4 the serialized Lgqpz
     * @param sb the subscription that received the message, or a value below zero when none is known
     * @return the message id, which the caller acks even when no row landed. A group message
     *     reaches every line of this phone, so a second pull of the same wire id stores no row
     * @throws IOException when the body does not decode / the local retry store of an MLS part fails
     */
    static String inb(Context cx, Db db, Tgm g4, byte[] tk, byte[] b4, int sb) throws IOException {
        String id = "";
        String ad = "";
        String gi = "";
        String tx = "";
        byte[] pb = new byte[0];
        long ity = 0;
        int seen = 0;
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 || r4.fld == 8 || r4.fld == 10 || r4.fld == 12) {
                int bit = 1 << r4.fld;
                if ((seen & bit) != 0 || r4.wt != 2) return null;
                seen |= bit;
            }
            if (r4.fld == 2 && r4.wt == 0) {
                ity = r4.vi();
            } else if (r4.fld == 1 && r4.wt == 2) {
                id = new String(r4.blob(), StandardCharsets.UTF_8);
            } else if (r4.fld == 8 && r4.wt == 2) {
                ad = idn(r4.blob());
            } else if (r4.fld == 10 && r4.wt == 2) {
                gi = gid(r4.blob());
            } else if (r4.fld == 12 && r4.wt == 2) {
                pb = r4.blob();
            } else {
                r4.skip();
            }
        }
        if (!gi.isEmpty() && ad.matches("\\+[1-9][0-9]{1,14}")) db.gadd(gi, false, ad, g4.msis());
        Smc sm;
        try {
            sm = Smc.rd(b4);
        } catch (IOException ex) {
            // Messages (fork): a message that can't ever be read is acknowledged and dropped, so it can't keep
            // coming back and block the queue
            p("pull: " + id + " has invalid inbox framing, dropped: " + ex.getMessage());
            return id;
        }
        if (sm != null) return MlsIn.ctl(cx, db, g4, sm, sb);
        if (ity == GRPN) {
            // Messages (fork): group pushes update the members / name and show "Alex left" style lines
            p("pull: " + id + " " + GroupChat.handleUpdate(cx, db, g4.msis(), gi, pb));
            return id;
        }
        MlsWire mw;
        try {
            mw = MlsWire.read(pb);
        } catch (IOException ex) {
            p("pull: " + id + " has invalid message framing, dropped: " + ex.getMessage());
            return id; // Messages (fork): acknowledged, see above
        }
        if (mw != null && !MlsWire.MT.equals(mw.mime)) {
            p("pull: " + id + " is an MLS message of an unknown kind (" + mw.mime + "), dropped");
            return id; // Messages (fork): acknowledged, see above
        }
        if (mw != null) {
            // Messages (fork): keep the outer headers besides the MLS ones; a phone may name a reaction's target there
            try {
                mw.outer = java.util.Arrays.stream(Tgm.headers(pb))
                        .filter(h -> !h[0].equals(MlsWire.NS) && !h[0].equals(MlsWire.IM) && !h[0].isEmpty())
                        .toArray(String[][]::new);
            } catch (IOException ex) {
                mw.outer = new String[0][];
            }
            return MlsIn.app(cx, db, g4, tk, id, ad, gi, mw, sb);
        }
        if (!gi.isEmpty() && own(cx, ad)) {
            p("pull: " + id + " type " + ity + " in group " + gi + " from own line " + ad + ", not stored");
            return id;
        }
        tx = ptx(pb);
        if (ad.isEmpty()) {
            p("pull: message " + id + " names no sender, skipped");
            return id;
        }
        if (pty(pb) == 2) {
            String rm = rcm(pb);
            int rk = rck(pb);
            boolean off = rk == Db.RDLV && !Tgm.rcon(cx, 3, ad);
            boolean hit = !off && db.ust(rm, rk);
            if (hit && rk >= Db.RDLV) RcsAuto.got(cx, db, rm);
            p("pull: " + id + " from " + ad + ", " + Db.rnm(rk) + " receipt for " + rm
                    + (off ? ", receive delivered is off" : hit ? "" : ", which names no local row"));
            return id;
        }
        byte[] im = pbl(pb, Tgm.IMD);
        if (im.length > 0) {
            String xm = new String(im, StandardCharsets.UTF_8);
            String rm = Tgm.xtag(xm, "message-id");
            java.util.regex.Matcher m4 = java.util.regex.Pattern
                    .compile("<(?:[\\w.-]+:)?(delivered|displayed|failed)\\s*/?>").matcher(xm);
            boolean fnd = m4.find();
            if (fnd && "failed".equals(m4.group(1))) return nack(cx, db, g4, tk, id, ad, gi, rm, xm);
            int rk = !fnd ? Db.RNONE : "displayed".equals(m4.group(1)) ? Db.RDSP : Db.RDLV;
            boolean off = rk == Db.RDLV && !Tgm.rcon(cx, 3, ad);
            boolean hit = rm != null && rk != Db.RNONE && !off && db.ust(rm, rk);
            if (hit) RcsAuto.got(cx, db, rm);
            p("pull: " + id + " from " + ad + ", imdn " + (rk == Db.RNONE ? "with no delivered or displayed status" : Db.rnm(rk))
                    + " for " + rm + (off ? ", receive delivered is off" : hit ? "" : ", which names no local row"));
            return id;
        }
        // Messages (fork): what a blocked person sends 1:1 is acknowledged, so it doesn't come back, and dropped: no
        // message, file, reaction, typing state or receipt. Groups stay as they are, others are in them too.
        if (gi.isEmpty() && Numbers.blocked(cx, ad)) {
            p("pull: " + id + " from a blocked number, dropped");
            return id;
        }
        byte[] ty = pbl(pb, Tgm.TYP);
        if (ty.length > 0) {
            if (own(cx, ad)) {
                p("pull: " + id + " typing state from own line " + ad + ", skipped");
                return id;
            }
            try {
                // Messages (fork): under the chat's own id, so an encrypted (local) chat shows it too
                Tgm.typingIn(cx, db.chatOf(gi.isEmpty() ? db.tid(ad, 0) : db.tid(gi, 1)), ad, ty);
            } catch (IOException e4) {
                err("typing: invalid isComposing from " + ad, e4);
            }
            return id;
        }
        String ci = rcid(pb, id);
        boolean rr = ad.startsWith("+") || ad.length() == 32;
        if (!db.gv("x:" + id).isEmpty()) {
            p("pull: " + id + " from " + ad + " already landed, delivered receipt goes again");
            if (rr) rsnd(cx, g4, tk, ad, Db.RDLV, ci, gi);
            return id;
        }
        if (!rr) {
            p("pull: " + id + " from service sender " + ad + ", " + tx.length() + " chars, not stored");
            return id;
        }
        String[][] hs = Tgm.headers(pb);
        String[] rx = Tgm.reaction(hs, tx);
        if (rx != null) {
            String rk = db.reactIn(rx[0], new String[]{id, ci}, ad, rx[1], "1".equals(rx[2]),
                    System.currentTimeMillis());
            p("pull: " + id + " from " + ad + ", reaction " + ("1".equals(rx[2]) ? "removed" : "added")
                    + (rk.isEmpty() ? ", which names no local row" : " on " + rk));
            Tgm.typingDone(db.chatOf(gi.isEmpty() ? db.tid(ad, 0) : db.tid(gi, 1)), ad); // Messages (fork): a reaction isn't typing
            if (rr) rsnd(cx, g4, tk, ad, Db.RDLV, ci, gi);
            return id;
        }
        int wt = Db.WRCS;
        if (tx.isEmpty()) {
            byte[] eb = pbl(pb, Etf.MT);
            if (eb.length > 0) {
                wt = Db.WETF;
                try {
                    tx = edc(cx, db, ad, eb);
                } catch (IOException e4) {
                    err("etouffee: decrypt failed for " + id + " from " + ad, e4);
                    // Messages (fork): say so in the chat instead of dropping the message without a trace
                    tx = "An encrypted message couldn't be decrypted. Ask them to send it again.";
                }
            }
        }
        // Messages (fork): an RCS file transfer (picture, video, voice message, file) carries only a link to the
        // file. The row is stored with the link, so a slow file server never holds up the messages behind it. A
        // contact's file then downloads by itself, anyone else's waits for a tap (see HeldFile)
        byte[] mfb = null; // Messages (fork): the <mls-file> MLS message of a decrypted encrypted file, for its receipt
        String mfe = null;
        String held = null; // Messages (fork): the link of the file, stored next to the row
        String fileLabel = null; // Messages (fork): what the notification calls a file that downloads by itself
        if (tx.isEmpty() && wt == Db.WRCS) {
            String fd = RcsFt.doc(pb);
            if (!fd.isEmpty()) {
                RcsFt.Info fi = RcsFt.parse(fd);
                if (fi == null) {
                    p("ft: " + id + " from " + ad + " names no file link");
                    tx = "A file was sent, but the message had no download link.";
                } else {
                    try {
                        boolean waits = HeldFile.waits(cx, ad);
                        String mf = RcsFt.encrypted(fi.type) ? Tgm.xtag(fd, "mls-file") : null;
                        if (mf != null && !mf.isEmpty()) {
                            // Messages (fork): an end-to-end encrypted file (RCC.16): <mls-file> is an MLS message w/
                            // the file keys (FileInfo); the download is AES-CTR + HMAC (Annex C)
                            String era = null, eau = null;
                            for (String[] h : hs) {
                                if (h[1].equalsIgnoreCase("Era-ID")) era = h[2];
                                else if (h[1].equalsIgnoreCase("Epoch-Authenticator")) eau = h[2];
                            }
                            try {
                                byte[] mlm = java.util.Base64.getMimeDecoder().decode(mf);
                                mfb = mlm;
                                mfe = era;
                                byte[] sec = MlsIn.fileInfo(cx, db, g4.msis(), id, ad, mlm, era, eau);
                                MlsMedia.FileInfo inf = RcsFt.info(sec);
                                if (inf.file == null) throw new IllegalArgumentException("the file key payload names no file");
                                held = HeldFile.pack(g4.msis(), fi, inf.file.contentType, sec, !waits);
                                tx = HeldFile.note(inf.file.contentType, fi.size);
                                if (!waits) fileLabel = RcsFt.label(inf.file.contentType);
                                wt = Db.WMLS;
                            } catch (java.security.GeneralSecurityException | IllegalArgumentException | IllegalStateException e7) {
                                err("ft: couldn't open the encrypted file " + id, e7);
                                db.del("fk:" + id);
                                tx = "Encrypted picture or file that Messages couldn't open. Ask them to send it again.";
                            }
                        } else if (RcsFt.encrypted(fi.type)) {
                            tx = "Encrypted picture or file. Messages can't open these yet."; // no keys came w/ it
                        } else {
                            held = HeldFile.pack(g4.msis(), fi, fi.type, null, !waits);
                            tx = HeldFile.note(fi.type, fi.size);
                            if (!waits) fileLabel = RcsFt.label(fi.type);
                        }
                    } catch (IOException | RuntimeException | java.security.GeneralSecurityException e4) {
                        int n = (int) pl(db.gv("ftn:" + id), 0L) + 1;
                        err("ft: try " + n + " of 3 to store the file of " + id + " from " + ad, e4);
                        if (n < 3) {
                            db.sv("ftn:" + id, Integer.toString(n));
                            return null;
                        }
                        db.del("ftn:" + id);
                        db.del("fk:" + id);
                        tx = RcsFt.label(fi.type) + " couldn't be downloaded. Ask them to send it again.";
                    }
                }
            }
        }
        if (tx.isEmpty()) p("pull: " + id + " type " + ity + " from " + ad + " has no text, part type " + pct(pb));
        p("pull: " + id + " from " + ad + ", " + tx.length() + " chars"
                + (wt == Db.WETF ? ", etouffee" : "") + (held != null ? ", with a file" : ""));
        long th = gi.isEmpty() ? db.tid(ad, 0) : db.tid(gi, 1);
        if (sb >= 0) {
            db.ssb(th, sb);
        }
        long ts = System.currentTimeMillis();
        String key = db.add(th, 0, tx, ts, wt, 0, null, null, ad);
        if (held != null) {
            db.sv(HeldFile.KEY + key, held);
            db.del("fk:" + id); // the keys are in the held entry now
            db.del("ftn:" + id);
            p("ft: " + id + " from " + ad + (fileLabel != null ? " downloads as " : ", who isn't a contact, waits for a tap as ") + key);
        }
        db.lnk(id, key);
        if (fileLabel != null) HeldFile.downloadWaiting(cx); // only now: the message counts as received, whatever happens here
        // Messages (fork): a reaction that came only as its text (an iPhone's "Reacted 😹 to ...") goes on the
        // quoted message and its text row is hidden, the same as an SMS reaction
        String[] textReaction = held == null && !tx.isEmpty() ? Tgm.smsReaction(tx) : null;
        boolean reactedByText = textReaction != null && !db.reactText(th, key, ad, textReaction[0], textReaction[1],
                "1".equals(textReaction[2]), ts).isEmpty();
        if (reactedByText) p("pull: " + id + " from " + ad + ", reaction read from its words, thread " + th);
        else Notify.message(cx, th, ad, fileLabel != null ? fileLabel : tx.isEmpty() ? Chat.NOSHOW : tx, ts, id);
        db.lnk(ci, key);
        String rp = Tgm.replyId(hs);
        if (!rp.isEmpty()) db.setReplyWire(key, rp);
        Tgm.typingDone(db.chatOf(th), ad); // Messages (fork): also blocks a late "is typing" right after the message
        if (rr && mfb != null) {
            // Messages (fork): an encrypted file gets the MLS-signed delivered receipt like an encrypted text (no
            // read receipt, like MlsIn); a plain receipt here makes Google Messages end the encrypted chat
            MlsIn.fileDlv(cx, g4, tk, gi.isEmpty() ? ad : gi, ci, mfb, mfe); // a group's receipt goes to the group, like dlv()
        } else if (rr) {
            rsnd(cx, g4, tk, ad, Db.RDLV, ci, gi);
            String qk = "rd:" + (gi.isEmpty() ? ad : gi);
            String q4 = db.gv(qk);
            db.sv(qk, (q4.isEmpty() ? "" : q4 + "\n") + ci + (gi.isEmpty() ? "" : " " + ad));
            p("pull: read receipt for " + ci + " queued under " + qk);
        }
        return id;
    }

    /**
     * Sends one receipt for an inbound message when the toggles allow it.
     * A receipt that the toggles refuse logs one line and sends nothing. A receipt that fails on
     * the wire logs the fault and leaves the pull loop running, because the message itself landed.
     * The IMDN datetime is the time of this disposition, not the time of the message it answers,
     * per RFC 5438 section 4.
     * The caller must set the app scope to RCS first. A receipt sent under app Bugle names an
     * entity in the wrong scope and answers grpc 5, proven at #4958 against the same id that the
     * RCS scope carried to grpc 0 at #4960.
     * @param cx  any context
     * @param g4  the transport
     * @param tk  the verified auth token
     * @param ad  the msisdn that sent the message
     * @param knd Db.RDLV for delivered and Db.RDSP for read
     * @param tgt the client message id the receipt answers
     * @param gi  the group id of a group message (which also keys the toggle), empty for a 1:1 message
     */
    static void rsnd(Context cx, Tgm g4, byte[] tk, String ad, int knd, String tgt, String gi) {
        String ck = gi.isEmpty() ? ad : gi;
        if (!Tgm.rcon(cx, knd, ck)) {
            p("receipt: " + Db.rnm(knd) + " is off for " + ck);
            return;
        }
        String ts = Tgm.rfmt(System.currentTimeMillis());
        try {
            Http.Rsp r4 = g4.rcpt(ad, knd, tgt, ts, tk, gi);
            p("receipt: " + Db.rnm(knd) + " for " + tgt + " at " + ts + " to " + ad
                    + (gi.isEmpty() ? "" : " in group " + gi) + " grpc-status " + Tgm.gst(r4));
        } catch (IOException e4) {
            err("receipt send failed", e4);
        }
    }

    /**
     * Picks the read receipt queue of a thread.
     * @param cx any context
     * @param db the local store
     * @param t  the system thread id
     * @return the group id for a group thread, else the peer address, or null for a local, encrypted
     *         or SMS thread, or a thread w/ read receipts off
     */
    static String rdto(Context cx, Db db, long t) {
        if (db.loc(t) || db.seen(t) || db.mode(t) == Db.E2EE || db.fp(t) != Db.PNONE) return null;
        String ad = db.addr(t);
        if (!Tgm.rcon(cx, 2, ad)) return null;
        String gi = gidt(db, t);
        return gi.isEmpty() ? ad : gi;
    }

    /**
     * Sends the queued read receipts of a peer / group and clears the queue.
     * A group read goes to its sender w/ the group Id, and a 1:1 queue never sends a group message's read.
     * @param cx any context
     * @param db the app database
     * @param g4 the transport
     * @param tk the auth token
     * @param ad the peer number or group id
     * @return the count sent
     */
    static int rdop(Context cx, Db db, Tgm g4, byte[] tk, String ad) {
        String q4 = db.gv("rd:" + ad);
        if (q4.isEmpty()) {
            return 0;
        }
        db.sv("rd:" + ad, "");
        boolean gp = ad.matches("[0-9a-f]{32}");
        int n4 = 0;
        for (String s4 : q4.split("\n")) {
            if (gp) {
                int sp = s4.indexOf(' ');
                if (sp < 0) rsnd(cx, g4, tk, ad, Db.RDSP, s4, "");
                else rsnd(cx, g4, tk, s4.substring(sp + 1), Db.RDSP, s4.substring(0, sp), ad);
            } else {
                String k4 = db.gv("x:" + s4);
                long th = k4.isEmpty() ? -1 : db.kth(k4);
                if (th < 0) {
                    p("receipt: queued read " + s4 + " for " + ad + " names no local row, skipped");
                    continue;
                }
                String g6 = gidt(db, th);
                if (!g6.isEmpty()) {
                    p("receipt: queued read " + s4 + " for " + ad + " sits in group " + g6 + ", not sent as 1:1");
                    continue;
                }
                rsnd(cx, g4, tk, ad, Db.RDSP, s4, "");
            }
            n4++;
        }
        return n4;
    }

    /**
     * Arms the read receipt dwell for one thread.
     * The account holder asked for a read receipt just when the chat stays open more than two
     * seconds, so the thread view calls this when it opens and rdou when it closes. The wait
     * runs on a separate thread, because the drain speaks to the network. A later call to rdin or
     * rdou moves the guard, so the earlier wait wakes up, sees a different guard and sends
     * nothing.
     * @param cx any context
     * @param g4 the transport
     * @param tk the verified auth token
     * @param ad the peer msisdn or group id
     */
    static void rdin(Context cx, Tgm g4, byte[] tk, String ad) {
        int g5 = ++RDG;
        new Thread(() -> {
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException e4) {
                Thread.currentThread().interrupt();
                return;
            }
            if (g5 != RDG) {
                return;
            }
            Db db = new Db(cx);
            try {
                synchronized (RcsClient.class) {
                    String oa = Tgm.RAP;
                    String oi = Tgm.RIP;
                    mrc();
                    try {
                        rdop(cx, db, g4, tk, ad);
                    } finally {
                        Tgm.RAP = oa;
                        Tgm.RIP = oi;
                    }
                }
            } finally {
                db.close();
            }
        }).start();
    }

    /**
     * Drops the armed read receipt dwell, so a chat that closes inside two seconds sends none.
     */
    static void rdou() {
        RDG++;
    }

    /**
     * Reads the client message id out of one inbound payload.
     * The live capture at #4084 holds it in payload field 2, and a receipt names that same value
     * in field 104 field 2 field 1.
     * @param pb the serialized payload
     * @param id the server message id, which answers when the payload names no client id
     * @return the id a receipt points at
     * @throws IOException when the payload does not decode
     */
    static String rcid(byte[] pb, String id) throws IOException {
        byte[] d4 = fld(pb, 2);
        if (d4.length == 0) return id;
        String s4 = new String(d4, StandardCharsets.UTF_8);
        // Messages (fork): field 2 can hold a header triple (iPhones put the MLS Epoch-Authenticator there),
        // not an id; a receipt w/ those bytes as the id fails w/ gRPC 3
        return s4.matches("[\\x21-\\x7e]{1,128}") ? s4 : id;
    }

    /**
     * Reads the text body out of one content wrapper.
     * bs7/grcd.smali declares field 1 as a repeated Lgrcc, and bs9/grcc.smali declares
     * Lgrcc as field 1 the content type string plus field 2 the payload bytes. A message that
     * arrives from Bugle nests the same part list one level deeper, under field 101, so this
     * reads a part list at field 1 and descends into field 101.
     * @param b4 the serialized payload
     * @return the first text part, or empty when no part carries text
     * @throws IOException when the body does not decode
     */
    static String ptx(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if ((r4.fld == 1 || r4.fld == 101) && r4.wt == 2) {
                int f4 = r4.fld;
                byte[] c4 = r4.blob();
                String s4 = f4 == 1 ? prt(c4) : ptx(c4);
                if (!s4.isEmpty()) {
                    return s4;
                }
            } else {
                r4.skip();
            }
        }
        return "";
    }

    /**
     * Reads the text out of one content part.
     * Our SendMessage carries the bytes in Lgrcc field 2, and a part that arrives from Bugle
     * carries them in field 3, so this accepts either. A part whose type is not a text type
     * reads as empty, which lets the caller walk on to the next part.
     * @param c4 the serialized Lgrcc
     * @return the text, or empty when the part holds no text
     * @throws IOException when the part does not decode
     */
    static String prt(byte[] c4) throws IOException {
        byte[] t4 = fld(c4, 1);
        if (t4.length == 0 || !new String(t4, StandardCharsets.UTF_8).startsWith("text/")) {
            return "";
        }
        byte[] d4 = fld(c4, 2);
        if (d4.length == 0) {
            d4 = fld(c4, 3);
        }
        return utx(d4, new String(t4, StandardCharsets.UTF_8));
    }

    /**
     * Decodes message text (Messages fork: leniently, see below).
     * @param d4 the bytes
     * @param w4 what the bytes are, for the log
     * @return the text, w/ bad bytes as replacement characters and control characters other than new lines and tabs
     *     dropped
     */
    static String utx(byte[] d4, String w4) {
        // Messages (fork): a stray bad byte or control character no longer hides the whole message: bad bytes show
        // as the replacement character and control characters are dropped. The log gets the sizes only, never the
        // message's bytes (they used to go into app.log as base64).
        String s4;
        try {
            s4 = StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(d4)).toString();
        } catch (java.nio.charset.CharacterCodingException e4) {
            p("text: " + w4 + " part isn't valid UTF-8, " + d4.length + " bytes, showing it w/ replacement characters");
            s4 = new String(d4, StandardCharsets.UTF_8);
        }
        StringBuilder sb4 = null;
        for (int n4 = 0; n4 < s4.length(); n4++) {
            char c4 = s4.charAt(n4);
            boolean drop = Character.isISOControl(c4) && c4 != '\n' && c4 != '\r' && c4 != '\t';
            if (drop && sb4 == null) {
                p("text: " + w4 + " part holds control char " + (int) c4 + ", " + d4.length + " bytes, dropping the control chars");
                sb4 = new StringBuilder(s4.length()).append(s4, 0, n4);
            } else if (!drop && sb4 != null) {
                sb4.append(c4);
            }
        }
        return sb4 == null ? s4 : sb4.toString();
    }

    /**
     * Finds the body of the first part of one inbound payload whose content type matches.
     * The walk mirrors ptx, so it reads a part out of field 1 and a nested payload out of
     * field 101.
     * @param b4 the serialized payload
     * @param mt the content type the caller wants
     * @return the body bytes, or an empty array when no part carries that type
     * @throws IOException when the payload does not decode
     */
    static String pct(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if ((r4.fld == 1 || r4.fld == 101) && r4.wt == 2) {
                byte[] c4 = r4.blob();
                String s4 = r4.fld == 1 ? new String(fld(c4, 1), StandardCharsets.UTF_8) : pct(c4);
                if (!s4.isEmpty()) {
                    return s4;
                }
            } else {
                r4.skip();
            }
        }
        return "";
    }

    /**
     * Finds the body of the first content part of a type, searching nested parts.
     * @param b4 the serialized message
     * @param mt the content type
     * @return the body bytes / an empty array when no part matches
     * @throws IOException when the message doesn't decode
     */
    static byte[] pbl(byte[] b4, String mt) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if ((r4.fld == 1 || r4.fld == 101) && r4.wt == 2) {
                int f4 = r4.fld;
                byte[] c4 = r4.blob();
                byte[] d4 = f4 == 1 ? prw(c4, mt) : pbl(c4, mt);
                if (d4.length > 0) {
                    return d4;
                }
            } else {
                r4.skip();
            }
        }
        return new byte[0];
    }

    /**
     * Reads the body out of one content part when its type matches.
     * Our SendMessage carries the bytes in Lgrcc field 2, and a part that arrives from Bugle
     * carries them in field 3, so this accepts either, the same way prt does.
     * @param c4 the serialized Lgrcc
     * @param mt the content type the caller wants
     * @return the body bytes, or an empty array when the part carries another type
     * @throws IOException when the part does not decode
     */
    static byte[] prw(byte[] c4, String mt) throws IOException {
        byte[] t4 = fld(c4, 1);
        if (t4.length == 0 || !new String(t4, StandardCharsets.UTF_8).equals(mt)) {
            return new byte[0];
        }
        byte[] d4 = fld(c4, 2);
        return d4.length == 0 ? fld(c4, 3) : d4;
    }

    /**
     * Reads the message type out of one inbound payload.
     * A live PullMessages answer from Bugle carries 3 for a chat message and 2 for a receipt.
     * @param b4 the serialized payload
     * @return the type number, or 0 when the payload carries none
     * @throws IOException when the payload does not decode
     */
    static int pty(byte[] b4) throws IOException {
        Pbr r4 = new Pbr(b4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 3 && r4.wt == 0) {
                return (int) r4.vi();
            }
            r4.skip();
        }
        return 0;
    }

    /**
     * Reads the kind of receipt one inbound payload carries.
     * A live receipt from Bugle holds the kind in field 104 field 1, where 1 reads as
     * delivered and 2 reads as read. Those two values equal Db.RDLV and Db.RDSP.
     * @param b4 the serialized payload
     * @return the kind number, or Db.RNONE when the payload carries no field 104
     * @throws IOException when the payload does not decode
     */
    static int rck(byte[] b4) throws IOException {
        byte[] d4 = fld(b4, 104);
        if (d4.length == 0) {
            return Db.RNONE;
        }
        Pbr r4 = new Pbr(d4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 0) {
                return (int) r4.vi();
            }
            r4.skip();
        }
        return Db.RNONE;
    }

    /**
     * Reads the message id one receipt names.
     * A live receipt from Bugle holds it in field 104 field 2 field 1, and the value equals
     * the id the sender put in its request header.
     * @param b4 the serialized payload
     * @return the message id, or an empty string when the payload names none
     * @throws IOException when the payload does not decode
     */
    static String rcm(byte[] b4) throws IOException {
        byte[] d4 = fld(fld(b4, 104), 2);
        if (d4.length == 0) {
            return "";
        }
        Pbr r4 = new Pbr(d4);
        while (r4.more()) {
            r4.next();
            if (r4.fld == 1 && r4.wt == 2) {
                return new String(r4.blob(), StandardCharsets.UTF_8);
            }
            r4.skip();
        }
        return "";
    }

    /**
     * Names the actions that must never enter registration or provisioning.
     * @param ac the action name
     * @return true when the action must stay out of registration
     */
    static boolean mkds(String ac) {
        return "mlstat".equals(ac) || "cert".equals(ac) || "mlsup".equals(ac) || "mlscl".equals(ac) || "mlsgo".equals(ac);
    }

    /**
     * Picks the RCS-scope credential of one line from one snapshot. Never refreshes it.
     * KDS and Tachyon RCS calls just accept RCS-scope tokens. A Bugle-scope token gets gRPC 3 from KDS.
     * @param kv  one snapshot of the rcsc preferences
     * @param ms  the line in E.164
     * @param now the current epoch second
     * @return the raw token bytes for the request header field 6, or null when the RCS token
     *         doesn't live 10 more minutes
     */
    static byte[] atk(java.util.Map<String, ?> kv, String ms, long now) {
        Object xp = kv.get(Tgm.ck("reg_exp", ms, Tgm.APP));
        Object bt = kv.get(Tgm.ck("reg_tok", ms, Tgm.APP));
        if (xp instanceof Long && (Long) xp > now + 600 && bt instanceof String && !((String) bt).isEmpty()) {
            return java.util.Base64.getDecoder().decode((String) bt);
        }
        return null;
    }

    /**
     * Reads the RCS-scope credential for a KDS call. Never refreshes it.
     * @param kv  one snapshot of the rcsc preferences
     * @param ms  the selected line in E.164
     * @param now the current epoch second
     * @return the raw token bytes from atk
     * @throws IOException when the line has no number or atk finds no live token
     */
    static byte[] mreg(java.util.Map<String, ?> kv, String ms, long now) throws IOException {
        if (ms == null || ms.isEmpty()) throw new IOException("No phone number for the selected line");
        byte[] tk = atk(kv, ms, now);
        if (tk == null) throw new IOException("No usable RCS token for this line. No network request");
        return tk;
    }

    /**
     * Runs one explicit KDS action with this subscription's cached credentials.
     * @param cx  any context
     * @param ac  the action name
     * @param arg the action argument
     * @param sub the subscription id as text, or null
     * @return the result text
     */
    static String mrun(Context cx, String ac, String arg, String sub) {
        try {
            android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
            int sb = sub == null || sub.isEmpty() ? Tel.dsub(cx) : pi(sub, -1);
            if (sb < 0) sb = android.telephony.SubscriptionManager.getDefaultSubscriptionId();
            android.telephony.SubscriptionManager sm = cx.getSystemService(android.telephony.SubscriptionManager.class);
            android.telephony.TelephonyManager tm = cx.getSystemService(android.telephony.TelephonyManager.class);
            if (sb < 0 || sm == null || tm == null || sm.getActiveSubscriptionInfo(sb) == null) {
                return "Selected line is inactive. No network request";
            }
            String ms = Tel.line(cx, sm, tm.createForSubscriptionId(sb), sb);
            return mact(cx, sp, ms, ac, arg);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            return ac + " failed: " + ex;
        }
    }

    /**
     * Reads the selected line's local registration status without printing or changing a credential.
     * @param sp  the rcsc preferences
     * @param ms  the line number
     * @param now the current epoch second
     * @param kv  one snapshot of the preferences
     * @return the status text
     * @throws IOException                            when the line has no number
     * @throws java.security.GeneralSecurityException when the stored values can't be read
     */
    static String mst(android.content.SharedPreferences sp, String ms, long now, java.util.Map<String, ?> kv) throws IOException, java.security.GeneralSecurityException {
        if (ms == null || ms.isEmpty()) throw new IOException("No number for the selected line");
        boolean reg = atk(kv, ms, now) != null;
        String ch = sp.getString(Tgm.ck("mls_chain", ms, Tgm.APP), "").trim();
        String pf = sp.getString("acs_proof_" + ms, "");
        String xp = sp.getString("cns_exp:" + ms, "0");
        boolean ct = !sp.getString("cns_tok:" + ms, "").isEmpty() && pl(xp, 0L) > now + 600;
        return "MLS local status: RCS registration " + (reg ? "current" : "missing or expired")
                + ", line Constellation token " + (ct ? "current" : "missing or expired")
                + ", MLS chain " + (ch.isEmpty() ? "missing" : "present")
                + ", ACS proof " + (!pf.isEmpty() && Acs.pex(pf) > now ? "current" : "missing or expired") + ". No network request";
    }

    /**
     * Makes the KDS client of a line.
     * @param sp the rcsc prefs
     * @param ms the line msisdn
     * @return the client on the line's KDS host (acs_kdh_ pref, else the default), w/ the API key
     */
    static Tgm kds(android.content.SharedPreferences sp, String ms) {
        return new Tgm(sp.getString("acs_kdh_" + ms, Tgm.KDSH), "", ms, true).apik(TGKEY);
    }

    /**
     * Checks the KDS certificate chain for a line.
     * @param ch  the certificate chain
     * @param ms  the line number
     * @param ip  the identity public key
     * @param jp  the device public key
     * @param now the check time, epoch seconds
     * @throws IOException when the chain isn't trusted
     */
    static void mown(byte[][] ch, String ms, byte[] ip, byte[] jp, long now) throws IOException {
        RcsTrust.Result rs = RcsTrust.own(ch, new RcsTrust.Peer(ms, ip, new byte[][]{jp}), java.time.Instant.ofEpochSecond(now));
        if (!rs.trusted) throw new IOException("KDS certificate: " + rs.detail);
    }

    /**
     * Reads the validity window from the stored MLS cert chain for a line.
     * @param sp the rcsc prefs
     * @param ms the line in E.164
     * @return the leaf notBefore and the earliest notAfter in the chain, in epoch seconds, or null when the line has no chain
     * @throws java.security.cert.CertificateException when a stored cert doesn't parse
     * @throws IllegalArgumentException                when a chain line isn't base64
     */
    static long[] mage(android.content.SharedPreferences sp, String ms) throws java.security.cert.CertificateException {
        String ch = sp.getString(Tgm.ck("mls_chain", ms, Tgm.APP), "").trim();
        if (ch.isEmpty()) return null;
        java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
        long nb = -1, na = Long.MAX_VALUE;
        for (String ln : ch.split("\n")) {
            java.security.cert.X509Certificate c4 = (java.security.cert.X509Certificate) cf.generateCertificate(
                    new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(ln)));
            if (nb < 0) nb = c4.getNotBefore().getTime() / 1000;
            na = Math.min(na, c4.getNotAfter().getTime() / 1000);
        }
        return new long[]{nb, na};
    }

    /**
     * Tells whether the MLS cert of a line needs a refresh, like Bugle (bs3/ddql.smali L1250-1550).
     * @param ag  the window from {@code mage}, or null when the line has no chain
     * @param now the current epoch second
     * @param ms  the line in E.164, for the log
     * @return true when there's no chain, the cert is stale, or the chain expires soon
     */
    static boolean mrnw(long[] ag, long now, String ms) {
        if (ag == null) {
            p("mls: " + ms + " has no certificate chain, needs a download");
            return true;
        }
        long tg = ag[0] + MRF, jt = tg + java.util.concurrent.ThreadLocalRandom.current().nextLong(MJT + 1) * 60, sn = ag[1] - MXS;
        boolean r4 = now > jt || now > sn;
        p("mls: " + ms + " certificate refresh target " + java.time.Instant.ofEpochSecond(tg) + ", w/ jitter " + java.time.Instant.ofEpochSecond(jt)
                + ", expiring soon after " + java.time.Instant.ofEpochSecond(sn) + ", now " + java.time.Instant.ofEpochSecond(now) + ", needs refresh " + r4);
        return r4;
    }

    /**
     * Tells whether the MLS cert of a line is young enough to publish the MLS caps, like Bugle (bs3/ddql.smali L1890-2200).
     * @param ag  the window from {@code mage}, or null when the line has no chain
     * @param now the current epoch second
     * @return true when the chain exists and its age is valid
     */
    static boolean mcap(long[] ag, long now) {
        return ag != null && now < ag[0] + MAG && now < ag[1] - MCX;
    }

    /**
     * Checks local prerequisites, then sends at most one KDS request.
     * The cert action sends CreateCertificate with the RCS-scope token and the stored registration
     * id. It stores the chain at mls_chain for the line as base64 lines without wrapping and stores
     * the leaf expiry in epoch seconds at mls_exp. A non-empty arg replaces the line for the cert
     * action, so the phone field of the Advanced screen picks the number.
     * @param cx  any context
     * @param sp  the rcsc preferences
     * @param ms  the selected line in E.164
     * @param ac  the action: mlstat, cert, mlsup, mlscl or mlsgo
     * @param arg the phone field text, the peer number for mlscl and mlsgo, or empty
     * @return one line for the result box, with the chain length in bytes and the subject common
     *         name after a cert success
     * @throws IOException                            when a prerequisite is missing, the KDS call fails, the chain fails the
     *         trust check or the store fails, and the caller shows the raw text
     * @throws java.security.GeneralSecurityException when a certificate or a key does not parse
     */
    static String mact(Context cx, android.content.SharedPreferences sp, String ms, String ac, String arg)
            throws IOException, java.security.GeneralSecurityException {
        long now = System.currentTimeMillis() / 1000;
        java.util.Map<String, ?> kv = sp.getAll();
        if ("cert".equals(ac) && arg != null && !arg.trim().isEmpty()) ms = arg.trim();
        if ("mlstat".equals(ac)) return mst(sp, ms, now, kv);
        byte[] tk = mreg(kv, ms, now);
        Tgm g4 = kds(sp, ms);
        String ck = Tgm.ck("mls_chain", ms, Tgm.APP);
        if ("mlsup".equals(ac)) {
            String der = sp.getString(ck, "").trim();
            if (der.isEmpty()) return "No cached MLS certificate for this line. No upload";
            String[] ls = der.split("\n");
            byte[][] ch = new byte[ls.length][];
            for (int ix = 0; ix < ls.length; ix++) ch[ix] = java.util.Base64.getDecoder().decode(ls[ix]);
            Cid c4 = new Cid(cx);
            mown(ch, ms, c4.cpk(), c4.mpk(ms), now);
            byte[][] kp = MlsStore.batch(cx, ms, ch, c4.msk(ms));
            g4.krpc("UploadKeyPackages", g4.ukp(tk, new byte[][]{kp[0]}, kp[1]));
            if (!sp.edit().putBoolean(Tgm.ck("mls_kp", ms, Tgm.APP), true).commit()) throw new IOException("Could not store the upload flag");
            return "KDS accepted the ordinary and last-resort KeyPackages";
        }
        if ("mlscl".equals(ac)) {
            if (arg == null || arg.trim().isEmpty()) return "A claim needs a peer number. No network request";
            String[] pr = {arg.trim()};
            Db d4 = Db.one(cx);
            RcsAuto.caps(d4, ms, pr, tk);
            byte[] rb = g4.krpc("ClaimKeyPackages", g4.ckp(tk, Mtg.khs(d4, pr), pr));
            return "KDS returned " + Tgm.ckps(rb).size() + " package(s). Peer trust unchecked";
        }
        if ("mlsgo".equals(ac)) {
            if (arg == null || arg.trim().isEmpty()) return "An MLS test needs a peer number. No network request";
            return Mtg.trial(cx, g4, tk, ms, arg.trim());
        }
        if (!"cert".equals(ac)) throw new IOException("Unknown MLS action: " + ac);
        String pf = sp.getString("acs_proof_" + ms, "");
        if (pf.isEmpty() || Acs.pex(pf) <= now) return "No current cached MLS identity proof for this line. No certificate request";
        String rd = sp.getString(Tgm.ck("reg_inst", ms, Tgm.APP), "");
        if (rd.isEmpty()) return "No cached RCS registration instance for this line. No certificate request";
        for (String nm : new String[]{"cpub1", "cprv1"}) {
            if (!sp.contains(nm)) return "Missing certificate key material. No certificate request";
        }
        Cid c4 = new Cid(cx);
        byte[] jp = c4.mkey(ms), ip = c4.cpk();
        long nb = now - 43200, na = now + 6480000;
        byte[] tb = g4.tbsp(rd, jp, nb, na, 2);
        byte[] rq = g4.ccert(tk, jp, ip, c4.csg(tb), c4.lsg(ms, tk), nb, na, rd, 2, tb, Acs.prf(pf), Acs.pex(pf));
        byte[] rb = g4.krpc("CreateCertificate", rq);
        byte[][] ch = Tgm.ccrt(rb).toArray(new byte[0][]);
        java.security.cert.X509Certificate lf = Mls.cred(ch, c4.msk(ms));
        mown(ch, ms, ip, jp, now);
        StringBuilder buf = new StringBuilder();
        int len = 0;
        for (byte[] der : ch) {
            buf.append(java.util.Base64.getEncoder().encodeToString(der)).append('\n');
            len += der.length;
        }
        java.util.regex.Matcher cm = java.util.regex.Pattern.compile("(?:^|,)CN=([^,]+)").matcher(lf.getSubjectX500Principal().getName());
        long ex = lf.getNotAfter().getTime() / 1000;
        if (!sp.edit().putString(ck, buf.toString()).putLong(Tgm.ck("mls_exp", ms, Tgm.APP), ex).commit()) throw new IOException("Could not store the certificate chain");
        return "Stored the MLS certificate for this line. Chain " + len + " bytes in " + ch.length
                + " certificate(s), subject CN " + (cm.find() ? cm.group(1) : "absent") + ", expires " + lf.getNotAfter().toInstant() + " (UTC)";
    }

    /**
     * Runs one advanced action by name and reports what happened.
     * Every action drives a path the test harness already proves, so no new protocol
     * work takes place here.
     * @param cx any context
     * @param a4 the action name
     * @param p4 the parameter the action needs, empty when it needs none
     * @return one line naming the result, shown in the user interface
     */
    static String act(Context cx, String a4, String p4) {
        return act(cx, a4, p4, -1);
    }

    /**
     * Runs an advanced action by name on a named line and reports what happened.
     * @param cx any context
     * @param a4 the action name
     * @param p4 the parameter the action needs, empty when it needs none
     * @param sb the subscription id of the line, or a value below zero for the chosen line
     * @return a line naming the result, shown in the user interface
     */
    static String act(Context cx, String a4, String p4, int sb) {
        if (mkds(a4)) return mrun(cx, a4, p4, sb < 0 ? "" : Integer.toString(sb));
        up(cx);
        return act1(cx, a4, p4, sb);
    }

    /**
     * Runs an advanced action under the RcsClient monitor, starting in app Bugle.
     * @param cx any context
     * @param a4 the action name
     * @param p4 the parameter the action needs, empty when it needs none
     * @param sb the subscription id of the line, or a value below zero for the chosen line
     * @return a line naming the result
     */
    private static synchronized String act1(Context cx, String a4, String p4, int sb) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String oa = Tgm.RAP;
        String oi = Tgm.RIP;
        String om = Tgm.MS;
        Tgm.RAP = Tgm.BAP;
        Tgm.RIP = Tgm.BAP;
        try {
            Tel t4 = tsb(cx, sb);
            if (!INST.isEmpty()) {
                String ik = Tgm.ck("inst", t4.msis, Tgm.BAP);
                sp.edit().putString(ik, INST).commit();
                p("regcache: instance id set to " + INST + " at " + ik);
            }
            if ("clear".equals(a4)) {
                sp.edit().remove(Tgm.ck("reg_id", t4.msis, Tgm.BAP)).remove(Tgm.ck("reg_tok", t4.msis, Tgm.BAP))
                        .remove(Tgm.ck("reg_exp", t4.msis, Tgm.BAP)).remove(Tgm.ck("reg_ats", t4.msis, Tgm.BAP)).commit();
                TGM.clear();
                return "registration cache cleared";
            }
            if ("acsclr".equals(a4)) {
                android.content.SharedPreferences.Editor e5 = sp.edit();
                for (String k5 : new String[]{"acs_tok_", "acs_ver_", "acs_proof_", "acs_atk_", "acs_val_", "acs_upd_", "acs_ck_", "acs_pui_"}) e5.remove(k5 + t4.msis);
                e5.remove(Acs.rky(t4.msis));
                e5.remove("acs_try:" + t4.msis).remove("acs_n:" + t4.msis).remove("acs_why:" + t4.msis).commit();
                return "RCS config dropped for " + t4.msis;
            }
            if ("cnsclr".equals(a4)) {
                sp.edit().remove("cns_tok:" + t4.msis).remove("cns_exp:" + t4.msis).commit();
                return "constellation token cleared";
            }
            if ("wipe".equals(a4)) {
                TGM.clear();
                return "wiped " + Cid.wipe(cx) + " stored identity keys";
            }
            if ("rdoff".equals(a4)) {
                rdou();
                return "read receipt dwell dropped";
            }
            if ("cns".equals(a4)) {
                Cns.FRC.add(t4.msis);
                String c4;
                try {
                    c4 = new Cns(cx, new Http(), t4).run(true);
                } finally {
                    Cns.FRC.remove(t4.msis);
                }
                return c4 == null ? "constellation produced no token"
                        : "constellation token " + c4.length() + " chars";
            }
            if ("seed".equals(a4)) {
                Tgm.MS = t4.msis;
                return seed(cx, p4.isEmpty() ? "rpc4_Verify_rsp.bin" : p4);
            }
            if ("acsoff".equals(a4)) {
                Mcfg m4 = Mcfg.get(cx, t4);
                return new Acs(new Http(), t4, m4.aurl(t4), cx, null, m4).off("-4");
            }
            if ("prov".equals(a4)) {
                Cfg c5 = prov(cx, t4, CNSON);
                if (c5 == null) {
                    return "autoconfiguration returned no configuration for " + t4.msis;
                }
                blk("flattened configuration", c5.dump());
                String pf = c5.pick(Cfg.MKEY);
                return "autoconfiguration version " + Cid.nz(c5.pick(Cfg.VKEY))
                        + ", validity " + Cid.nz(c5.pick(Cfg.WKEY))
                        + ", " + c5.m.size() + " values for " + t4.msis
                        + ", kds " + Cid.nz(c5.pick(Cfg.DKEY))
                        + ", acs identity key " + Cid.nz(c5.pick(Cfg.CKEY))
                        + ", mls proof " + (pf == null ? "absent" : pf.length() + " chars");
            }
            if ("keep".equals(a4)) {
                RcsKeep.start(cx);
                StringBuilder kb = new StringBuilder();
                for (Tel l4 : lns(cx)) {
                    if (kb.length() != 0) {
                        kb.append("; ");
                    }
                    kb.append(l4.msis).append(": ").append(RcsKeep.status(cx, l4.sid));
                }
                return kb.toString();
            }
            Tgm g4 = tg(cx, t4);
            if ("reg".equals(a4)) {
                Cns.FRC.add(t4.msis);
                Db d4 = new Db(cx);
                try {
                    return RcsKeep.one(cx, d4, t4, true);
                } finally {
                    d4.close();
                    Cns.FRC.remove(t4.msis);
                }
            }
            if ("rreg".equals(a4)) {
                return "RCS sign-in ok, token " + rrg(cx, g4, t4, Tgm.BAP, false).length + " bytes";
            }
            if ("rregr".equals(a4)) {
                return "RCS record sign-in ok, token " + rrg(cx, g4, t4, Tgm.APP, false).length + " bytes";
            }
            if ("verify".equals(a4)) {
                String vr = vall(cx, t4, p4);
                return vr.isEmpty() ? "no sign-in of " + t4.msis + " waits for a code" : vr;
            }
            if ("renew".equals(a4)) {
                sp.edit().remove(Tgm.ck("reg_tok")).remove(Tgm.ck("reg_exp")).commit();
                return "renew ok, token " + rfo(cx, g4, t4).length + " bytes";
            }
            if ("refresh".equals(a4)) {
                byte[] nt = rfr(cx, g4, t4);
                return "refresh ok, token " + nt.length + " bytes";
            }
            if ("unrg".equals(a4)) {
                return unrg(cx, g4, t4);
            }
            if ("rcset".equals(a4)) {
                if (RCL) {
                    Tgm.rccl(cx, RK, DEST);
                    return "receipt setting cleared for " + DEST + ", kind " + RK;
                }
                Tgm.rcst(cx, RK, DEST, RON);
                return "receipt kind " + RK + " is now " + (RON ? "on" : "off")
                        + (DEST.isEmpty() ? " globally" : " for " + DEST);
            }
            if ("imset".equals(a4)) {
                android.content.SharedPreferences ip = cx.getSharedPreferences(Cid.PRF, 0);
                if (!DID.isEmpty()) {
                    String dk = DID + ":" + t4.msis;
                    if (RCL) {
                        ip.edit().remove(dk).commit();
                        return "device id " + dk + " cleared, back to the real value";
                    }
                    ip.edit().putString(dk, BODY).commit();
                    return "device id " + dk + " is now " + BODY;
                }
                String ky = GLB || t4.msis.isEmpty() ? "cloak" : "cloak:" + t4.msis;
                if (RCL) {
                    ip.edit().remove(ky).remove("imei:" + t4.msis).commit();
                    return "device id spoof cleared for " + ky;
                }
                ip.edit().putBoolean(ky, RON).commit();
                return "device id spoof is now " + (RON ? "on" : "off") + " for " + ky
                        + ", current value " + t4.imei;
            }
            if ("idget".equals(a4)) {
                android.content.SharedPreferences gp = cx.getSharedPreferences(Cid.PRF, 0);
                p("  spoof     " + (Tel.cloak(gp, t4.msis) ? "on" : "off"));
                p("  imei      " + t4.imei);
                p("  vendor    " + t4.vend());
                p("  model     " + t4.modl());
                p("  sw        " + t4.swv());
                for (String nm : new String[] {"imei", "vend", "modl", "swv"}) {
                    String st = gp.getString(nm + ":" + t4.msis, null);
                    if (st != null) {
                        p("  stored " + nm + " " + st);
                    }
                }
                return "device ids read for " + t4.msis;
            }
            if ("send".equals(a4) || "file".equals(a4) || "etf".equals(a4)
                    || "pull".equals(a4) || "look".equals(a4) || "gnew".equals(a4)
                    || "react".equals(a4) || "rcpt".equals(a4) || "rdsnd".equals(a4) || "rdnow".equals(a4)
                    || "spk".equals(a4) || "gpk".equals(a4)) {
                mrc();
            }
            byte[] tk = tok(cx);
            Tgm.WIRE = 2;
            if ("kv".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    String pf = p4.isEmpty() ? "x:" : p4;
                    String rs = d4.kvd(pf);
                    for (String ln : rs.split("\n")) {
                        p("kv: " + ln);
                    }
                    return "kv ok, prefix " + pf;
                } finally {
                    d4.close();
                }
            }
            if ("send".equals(a4)) {
                String ad = p4.isEmpty() ? DEST : p4;
                Http.Rsp r4 = g4.sendTo("SendMessage", ad, BODY, tk);
                int gs = Tgm.gst(r4);
                Db d4 = new Db(cx);
                try {
                    long th = d4.tid(ad, 0);
                    if (t4.sid >= 0) {
                        d4.ssb(th, t4.sid);
                    }
                    d4.lnk(g4.mid(), d4.add(th, 1, BODY,
                            System.currentTimeMillis(), Db.WRCS, gs == 0 ? Db.SSENT : Db.SFAIL, null, null, null));
                } finally {
                    d4.close();
                }
                return "sendmessage grpc-status " + gs
                        + ", " + (r4.body == null ? 0 : r4.body.length) + " bytes";
            }
            if ("file".equals(a4)) {
                String ad = p4.isEmpty() ? DEST : p4;
                Cfg c6 = prov(cx, t4, false);
                String bs = c6 == null ? "" : pick(c6.pick(Cfg.FKEY), "");
                if (bs.isEmpty()) {
                    throw new IOException("no content server for " + t4.msis
                            + ", autoconfiguration returned no ftHTTPCSURI");
                }
                byte[] fb = FPT.isEmpty() ? BODY.getBytes(StandardCharsets.UTF_8)
                        : java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(FPT));
                String[] up = g4.upf(bs, FNM, MIM, fb, tk);
                p("upload: blob " + up[0] + ", until " + up[1]);
                byte[] xm = Tgm.ftx(FNM, MIM, fb.length, up[0], up[1], DUR);
                blk("ft-http xml", new String(xm, StandardCharsets.UTF_8));
                Http.Rsp r4 = g4.sendx(ad, tk, xm);
                int gs = Tgm.gst(r4);
                String fu = FPT.isEmpty()
                        ? null : android.net.Uri.fromFile(new java.io.File(FPT)).toString();
                Db d4 = new Db(cx);
                try {
                    long th = d4.tid(ad, 0);
                    if (t4.sid >= 0) {
                        d4.ssb(th, t4.sid);
                    }
                    d4.lnk(g4.mid(), d4.add(th, 1, FNM,
                            System.currentTimeMillis(), Db.WRCS, gs == 0 ? Db.SSENT : Db.SFAIL,
                            fu, fu == null ? null : MIM, null));
                } finally {
                    d4.close();
                }
                return "sendfile grpc-status " + gs + ", " + fb.length + " byte file, xml "
                        + xm.length + " bytes";
            }
            if ("etf".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    Etf e4 = etf(cx, d4);
                    String ad = p4.isEmpty() ? DEST : p4;
                    if (!e4.has(ad)) {
                        String r5 = x3dh(g4, e4, tk, ad);
                        if (r5 != null) {
                            return r5;
                        }
                    }
                    byte[] pe = Etf.env(Tgm.ginst(cx), "text/plain",
                            BODY.getBytes(StandardCharsets.UTF_8));
                    byte[] ct = e4.enc(ad, pe);
                    Http.Rsp r4 = g4.sende("SendMessage", ad, tk, Etf.MT, ct);
                    return "etouffee grpc-status " + Tgm.gst(r4)
                            + ", envelope " + pe.length + "B, ciphertext " + ct.length + "B";
                } finally {
                    d4.close();
                }
            }
            if ("spk".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    Etf e4 = etf(cx, d4);
                    e4.gen();
                    Http.Rsp r4 = g4.rpc(Tgm.REG, "SetPreKeys", e4.sreq(g4, tk));
                    return "setprekeys grpc-status " + Tgm.gst(r4);
                } finally {
                    d4.close();
                }
            }
            if ("gpk".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    Etf e4 = etf(cx, d4);
                    Http.Rsp r4 = g4.rpc(Tgm.REG, "GetPreKeyBatch",
                            e4.greq(g4, tk, p4, DEV.isEmpty() ? new String[0] : DEV.split(",")));
                    int gs = Tgm.gst(r4);
                    if (gs != 0 || r4.body == null || r4.body.length < 6) {
                        return "getprekeybatch grpc-status " + gs;
                    }
                    return "getprekeybatch ok, " + Etf.bndl(Tgm.dfr5(r4.body)).size()
                            + " bundle(s) for " + p4;
                } finally {
                    d4.close();
                }
            }
            if ("pull".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    return pull(cx, d4);
                } finally {
                    d4.close();
                }
            }
            if ("look".equals(a4)) {
                return tinf(cx, DEST.isEmpty() ? t4.msis : DEST, t4.sid);
            }
            if ("react".equals(a4)) {
                if (RTG.isEmpty()) {
                    return "react needs rtg, the message id the reaction points at";
                }
                Http.Rsp r4 = g4.rct(DEST, RTG, BODY, RTX, REM, tk);
                return "reaction grpc-status " + Tgm.gst(r4) + ", "
                        + (REM ? "remove" : "add") + " on " + RTG;
            }
            if ("rcpt".equals(a4)) {
                if (RTG.isEmpty()) {
                    return "rcpt needs rtg, the message id the receipt answers";
                }
                if (!Tgm.rcon(cx, RK, DEST)) {
                    return "receipt kind " + RK + " is off for " + DEST;
                }
                String ts = RTX.isEmpty() ? Tgm.rfmt(System.currentTimeMillis()) : RTX;
                Http.Rsp r4 = g4.rcpt(DEST, RK, RTG, ts, tk, "");
                return "receipt grpc-status " + Tgm.gst(r4) + ", kind " + RK + " on " + RTG;
            }
            if ("rdsnd".equals(a4)) {
                String ad = p4.isEmpty() ? DEST : p4;
                if (RCL) {
                    rdou();
                    return "read receipt dwell dropped for " + ad;
                }
                rdin(cx, g4, tk, ad);
                return "read receipt dwell armed for " + ad;
            }
            if ("rdnow".equals(a4)) {
                Db d4 = new Db(cx);
                try {
                    return "read receipts sent: " + rdop(cx, d4, g4, tk, p4);
                } finally {
                    d4.close();
                }
            }
            if ("gnew".equals(a4)) {
                String gi = java.util.UUID.randomUUID().toString().replace("-", "");
                java.util.ArrayList<String> mb = new java.util.ArrayList<>();
                mb.add(t4.msis);
                for (String s4 : DEST.split(",")) {
                    if (!s4.trim().isEmpty()) {
                        mb.add(s4.trim());
                    }
                }
                Http.Rsp r4 = g4.gnew(gi, mb.toArray(new String[0]), tk);
                return "creategroup grpc-status " + Tgm.gst(r4) + ", group " + gi
                        + ", " + mb.size() + " member(s), answer "
                        + (r4.body == null ? 0 : r4.body.length) + " bytes";
            }
            return "unknown action " + a4;
        } catch (IOException | RuntimeException e4) {
            err("act " + a4 + " failed", e4);
            return a4 + " failed: " + e4;
        } finally {
            Tgm.RAP = oa;
            Tgm.RIP = oi;
            Tgm.MS = om;
        }
    }

    /**
     * Drops the registration of the current line and app scope on the server.
     * The header carries the stored token of that scope, which names the record, as Bugle
     * sends it from bs6/dglc.smali c. After a pass the local values of that scope go too.
     * @param cx the app context
     * @param g4 the client of the line
     * @param t4 the line
     * @return one line that names the record and the answer size
     * @throws IOException when the scope holds no token, or the call fails, with the raw gRPC text,
     *         and the local values then stay as they are
     */
    static String unrg(Context cx, Tgm g4, Tel t4) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String kn = Tgm.ck("reg_tok");
        String tk = sp.getString(kn, "");
        if (tk.isEmpty()) {
            throw new IOException("No stored token at " + kn + ". No Unregister request");
        }
        p("unregister: header token from " + kn);
        String rd = sp.getString(Tgm.ck("reg_inst"), "");
        byte[] rb = rchk(rgp(cx, "Unregister", g4.ubody(Base64.decode(tk, Base64.NO_WRAP))), "Unregister");
        sp.edit().remove(Tgm.ck("reg_id")).remove(Tgm.ck("reg_tok")).remove(Tgm.ck("reg_exp"))
                .remove(Tgm.ck("reg_ats")).remove(Tgm.ck("reg_inst")).commit();
        return "Unregister ok for record " + rd + " under app " + Tgm.RAP + ", answer " + rb.length + " bytes";
    }

    /**
     * Caches a registration token read from a dumped response body.
     * Tgm.dmp writes every request and response to the dumps folder, so a token that
     * arrived on an earlier run stays recoverable with no network call. A Verify answer holds
     * the record id string in field 8, so just a Register answer gives the auth time.
     * @param cx any context
     * @param nm the dump file name in the dumps folder (app files dir)
     * @return one line naming the result
     * @throws IOException when the file does not open or does not decode
     */
    static String seed(Context cx, String nm) throws IOException {
        File f4 = new File(new File(cx.getFilesDir(), "dumps"), nm);
        FileInputStream in = new FileInputStream(f4);
        byte[] b4;
        try {
            b4 = Http.rest(in);
        } finally {
            in.close();
        }
        if (b4.length > 5 && b4[0] == 0) {
            int ln = ((b4[1] & 255) << 24) | ((b4[2] & 255) << 16)
                    | ((b4[3] & 255) << 8) | (b4[4] & 255);
            if (ln == b4.length - 5) {
                b4 = java.util.Arrays.copyOfRange(b4, 5, b4.length);
            }
        }
        byte[] gq = Tgm.fld(b4, 4);
        if (gq == null) {
            gq = Tgm.fld(b4, 5);
        }
        byte[] tk = gq == null ? null : Tgm.fld(gq, 1);
        if (tk == null) {
            return "seed found no token in field 4 or field 5 of " + nm;
        }
        Tgm.stok(cx, Tgm.rval(b4), tk, Tgm.vexp(gq), Tgm.fld(b4, 4) == null ? Tgm.vats(b4) : Tgm.ATS);
        Tgm.sinst(cx, b4);
        return "seeded a " + tk.length + " byte token from " + nm;
    }

    static final String[] XN = {"Google RCS transport",
            "Long-lived sign-in token", "24 hour sign-in token",
            "Receive on several phones",
            "Standard end-to-end encryption (MLS)"};
    static final long[] XV = {6L, 15L, 16L, 17L, 18L};
    static final String[] FN = {"Empty value", "Older end-to-end encryption",
            "Older group encryption", "MMS group upgrade stats",
            "Several devices", "Google RCS transport"};
    static final long[] FV = {0L, 1L, 2L, 3L, 4L, 5L};
    /**
     * Formats a second count as hours and minutes.
     * @param s4 the seconds left, zero or negative when the deadline passed
     * @return a short duration, or the word expired
     */
    static String hms(long s4) {
        return s4 <= 0 ? "expired" : s4 / 3600 + "h " + s4 % 3600 / 60 + "m";
    }

    /**
     * Shortens a stored base64 key to its leading bytes in hex.
     * @param b4 the stored base64, empty when no key exists
     * @return eight hex characters, or the word none
     */
    static String kfp(String b4) {
        String s4 = Cid.nz(b4);
        return s4.isEmpty() ? "none"
                : Sip.hex(Base64.decode(s4, Base64.NO_WRAP)).substring(0, 8);
    }

    /**
     * Joins a capability list for display.
     * @param v4 the enum numbers
     * @return the numbers separated by spaces, or the word empty
     */
    static String lst(long[] v4) {
        if (v4.length == 0) {
            return "empty";
        }
        StringBuilder sb = new StringBuilder();
        for (long x4 : v4) {
            sb.append(sb.length() == 0 ? "" : " ").append(x4);
        }
        return sb.toString();
    }

    /**
     * Names the registration state of the chosen line in plain words.
     * It reads the stored token length, because an unverified token is 95 bytes and a verified
     * one is 114 or 115, and nothing else records the kind. It makes no network call.
     * @param cx any context
     * @return none, expired, verified, or waiting for the code
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static String rgs(Context cx) {
        return rgs(cx, tel(cx).msis);
    }

    /**
     * Names the registration state of one named line in plain words.
     * A dual sim phone shows one card per line, and each card reads its scoped store.
     * It makes no network call.
     * @param cx any context
     * @param ms the msisdn of the line to read
     * @return none, expired, verified, or waiting for the code
     */
    static String rgs(Context cx, String ms) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String tk = Cid.nz(sp.getString(Tgm.ck("reg_tok", ms, Tgm.BAP), ""));
        int tl = tk.isEmpty() ? 0 : Base64.decode(tk, Base64.NO_WRAP).length;
        if (tl == 0) {
            return "none";
        }
        if (sp.getLong(Tgm.ck("reg_exp", ms, Tgm.BAP), 0L) <= System.currentTimeMillis() / 1000L) {
            return "expired";
        }
        return tl > 100 ? "verified" : "waiting for the code";
    }

    /**
     * States how long the stored registration token of the chosen line still lasts.
     * @param cx any context
     * @return the remaining hours and minutes, or an empty string when the store holds no token
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static String rgxp(Context cx) {
        return rgxp(cx, tel(cx).msis);
    }

    /**
     * States how long the stored registration token of one named line still lasts.
     * @param cx any context
     * @param ms the msisdn of the line to read
     * @return the remaining hours and minutes, or an empty string when the store holds no token
     */
    static String rgxp(Context cx, String ms) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        long xp = sp.getLong(Tgm.ck("reg_exp", ms, Tgm.BAP), 0L);
        return xp == 0L ? "" : hms(xp - System.currentTimeMillis() / 1000L);
    }

    /**
     * Builds the dense state block the advanced panel shows at the top.
     * Every line is one label and one value read from the stored settings, so the
     * reader sees the state itself rather than a description of it.
     * It makes no network call.
     * The registration line reads the stored token length, because an unverified token
     * is 95 bytes and a verified one is 114 or 115, and nothing else records the kind.
     * @param cx any context
     * @return one label and value per line
     */
    static String sum(Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String ms = tel(cx).msis;
        long nw = System.currentTimeMillis() / 1000L;
        long xp = sp.getLong(Tgm.ck("reg_exp", ms, Tgm.BAP), 0L);
        String tk = Cid.nz(sp.getString(Tgm.ck("reg_tok", ms, Tgm.BAP), ""));
        int tl = tk.isEmpty() ? 0 : Base64.decode(tk, Base64.NO_WRAP).length;
        String ct = Cid.nz(sp.getString("cns_tok:" + ms, ""));
        String ce = Cid.nz(sp.getString("cns_exp:" + ms, ""));
        StringBuilder sb = new StringBuilder();
        sb.append("registration   ").append(rgs(cx, ms));
        sb.append("\ntoken          ")
                .append(tl == 0 ? "none" : tl + " B, " + hms(xp - nw));
        sb.append("\nid             ").append(sp.getLong(Tgm.ck("reg_id", ms, Tgm.BAP), 0L));
        sb.append("\nissued         ").append(sp.getLong(Tgm.ck("reg_ats", ms, Tgm.BAP), 0L));
        sb.append("\nandroid id     ").append(Long.toHexString(sp.getLong("aid", 0L)));
        sb.append("\nx25519         ").append(kfp(sp.getString("xpub", "")));
        sb.append("\np-256          ").append(kfp(sp.getString("pub", "")));
        sb.append("\nnumber         ")
                .append(Cid.nz(sp.getString("vmsis:" + ms, "")).isEmpty() ? "-"
                        : sp.getString("vmsis:" + ms, ""));
        sb.append("\nnumber check   ").append(ct.isEmpty() ? "not done"
                : ct.length() + " chars, " + hms(pl(ce, 0L) - nw));
        sb.append("\nfield 16       ").append(lst(Tgm.cvals("cap16", Tgm.C16)));
        sb.append("\nfield 9        ").append(lst(Tgm.cvals("cap09", new long[0])));
        sb.append("\nfield 30       ").append(lst(Tgm.cvals("cap30", Tgm.C30)));
        return sb.toString();
    }

    /**
     * Builds the advanced page text from the same store the protocol code reads.
     * It makes no network call, so it is safe to open at any time.
     * @param cx any context
     * @return a multi line report, one value per line
     */
    static String state(Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String ms = tel(cx).msis;
        long now = System.currentTimeMillis() / 1000L;
        StringBuilder sb = new StringBuilder();
        sb.append("69616D6E657264\n\n");
        sb.append("registration\n");
        sb.append("  line      ").append(ms.isEmpty() ? "unknown" : ms).append('\n');
        sb.append("  id        ").append(sp.getLong(Tgm.ck("reg_id", ms, Tgm.BAP), 0L)).append('\n');
        sb.append("  token     ").append(sp.getString(Tgm.ck("reg_tok", ms, Tgm.BAP), "").length()).append(" base64 chars\n");
        long xp = sp.getLong(Tgm.ck("reg_exp", ms, Tgm.BAP), 0L);
        sb.append("  expiry    ").append(xp).append(xp == 0 ? "  none\n" : "  " + (xp - now) + "s left\n");
        sb.append("  issued at ").append(sp.getLong(Tgm.ck("reg_ats", ms, Tgm.BAP), 0L)).append('\n');
        sb.append("  slop      600s, from tachyon_registration_timeout_slop_ms\n\n");
        sb.append("constellation\n");
        String ct = Cid.nz(sp.getString("cns_tok:" + ms, ""));
        long cx2 = pl(sp.getString("cns_exp:" + ms, ""), 0L);
        sb.append("  token     ").append(ct.length()).append(" chars\n");
        sb.append("  expiry    ").append(cx2).append(cx2 == 0 ? "  none\n" : "  " + (cx2 - now) + "s left\n");
        sb.append("  verified  imsi ").append(Cid.nz(sp.getString("vimsi:" + ms, ""))).append('\n');
        sb.append("            msisdn ").append(Cid.nz(sp.getString("vmsis:" + ms, ""))).append('\n');
        sb.append("            session ").append(Cid.nz(sp.getString("vsid:" + ms, ""))).append("\n\n");
        sb.append("identity\n");
        sb.append("  android id  ").append(sp.getLong("aid", 0L)).append('\n');
        sb.append("  instance    ").append(Cid.nz(sp.getString("iid", "")).length()).append(" chars\n");
        String xpb = Cid.nz(sp.getString("xpub", ""));
        sb.append("  x25519 key  ").append(xpb.isEmpty() ? "none"
                : Sip.hex(Base64.decode(xpb, 2)).substring(0, 16) + " ...").append('\n');
        String spk = Cid.nz(sp.getString("pub", ""));
        sb.append("  p-256 key   ").append(spk.isEmpty() ? "none"
                : Sip.hex(Base64.decode(spk, 2)).substring(0, 16) + " ...").append("\n\n");
        sb.append("capabilities declared at register\n");
        sb.append("  field 16  ").append(lst(Tgm.cvals("cap16", Tgm.C16))).append('\n');
        sb.append("  field 9   dropped, no writer in bugle\n");
        sb.append("  field 30  ").append(lst(Tgm.cvals("cap30", Tgm.C30))).append('\n');
        sb.append('\n');
        sb.append("last grpc-status per method\n");
        if (Tgm.ST.isEmpty()) {
            sb.append("  none yet this run\n");
        } else {
            for (java.util.Map.Entry<String, String> e4 : Tgm.ST.entrySet()) {
                sb.append("  ").append(e4.getKey()).append("  ").append(e4.getValue()).append('\n');
            }
        }
        sb.append("\ndefault transport  ").append(Db.xnm(sp.getInt("defmode", Db.AUTO))).append('\n');
        return sb.toString();
    }

    /**
     * Mints registration attestation with the current time.
     * @param cx the app context
     * @param t4 the selected line
     * @param m4 the phone number to bind
     * @return the URL-safe base64 attestation
     * @throws IOException when the attestation request or VM fails, with no registration update
     */
    static String dgtr(Context cx, Tel t4, String m4) throws IOException {
        return dgtr(cx, t4, m4, System.currentTimeMillis() * 1000L, false);
    }

    /**
     * Mints registration attestation with the supplied signing time.
     * @param context the app context
     * @param tel     the selected line
     * @param m4      the phone number to bind
     * @param ts      the request time in epoch microseconds
     * @return the URL-safe base64 attestation
     * @throws IOException when the attestation request or VM fails, with no registration update
     */
    static String dgtr(Context context, Tel tel, String m4, long ts) throws IOException {
        return dgtr(context, tel, m4, ts, ISSAT);
    }

    /**
     * Mints registration attestation and decides the ISSUED_AT binding.
     * Bugle binds ISSUED_AT on RegisterRefresh and leaves it out of Register, so a Register
     * leaves it out.
     * @param context the app context
     * @param tel     the selected line
     * @param m4      the phone number to bind
     * @param ts      the request time in epoch microseconds
     * @param iss     true to bind ISSUED_AT
     * @return the URL-safe base64 attestation
     * @throws IOException when the attestation request or VM fails, with no registration update
     */
    private static String dgtr(Context context, Tel tel, String m4, long ts, boolean iss)
            throws IOException {
        LinkedHashMap<String, String> bnd = new LinkedHashMap<>();
        if (iss) {
            bnd.put("ISSUED_AT", String.valueOf(ts));
        }
        bnd.put("APP_NAME", Tgm.APP);
        if (BINDID) {
            bnd.put("ID", m4);
        }
        Context cx = context;
        try {
            context.getPackageManager().getPackageInfo(DGPKG, 0);
            cx = new ContextWrapper(context) {
                /**
                 * Reports the DroidGuard package name.
                 * @return the package name
                 */
                @Override
                public String getPackageName() {
                    return DGPKG;
                }
            };
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            p("dgtr: " + DGPKG + " absent, the register dg keeps the real package");
        }
        byte[] b4 = new Dg(cx).flow("tachyon_registration").bind(bnd).run(null, UUID.randomUUID().toString(), null, tel);
        return Base64.encodeToString(b4, 11);
    }

    /**
     * Tells if autoconfiguration needs a Constellation number token first (no stored acs token yet).
     * @param cx the app context
     * @param t4 the selected line
     * @return true when the line has no stored acs token and Constellation is on
     */
    static boolean nacs(Context cx, Tel t4) {
        return CNSON && cx.getSharedPreferences("rcsc", 0).getString("acs_tok_" + t4.msis, "").isEmpty();
    }

    /**
     * Runs the autoconfiguration route for a line.
     * @param context any context
     * @param tel     the line
     * @param z       true to verify the number w/ Constellation first when the carrier has upi on (Bugle calls verifyPhoneNumber in the upi flow at bs7/elqt.smali:2071), false to send the cached unexpired number token (if any)
     * @return the configuration
     * @throws IOException when autoconfiguration fails
     */
    static Cfg prov(Context context, Tel tel, boolean z) throws IOException {
        String strRun;
        String vs = null;
        Http http = new Http();
        String strTmpTok = null;
        Mcfg mc = Mcfg.get(context, tel);
        if (!z || !mc.upi()) {
            Cns cn = new Cns(context, new Http(), tel);
            strRun = cn.ctk();
            if (strRun != null) vs = cn.vsid();
            p("constellation: " + tel.msis + " skips the number verification, "
                    + (z ? "the carrier has upi off, so Bugle sends no verifyPhoneNumber here" : "the caller asked for the cached token")
                    + ", cached token " + (strRun == null ? "none" : strRun.length() + " chars"));
            try {
                new Cid(context).ready(http);
                p("instance id ready for the ts43 path");
            } catch (IOException | RuntimeException e) {
                err("instance id mint stopped", e);
            }
        } else {
            p("=== constellation number verification ===");
            p("constellation: " + tel.msis + " runs the number verification, the carrier has upi on");
            try {
                Cns cn = new Cns(context, new Http(), tel);
                strRun = cn.run();
                vs = cn.vsid();
            } catch (IOException | RuntimeException e) {
                err("constellation route stopped", e);
                strRun = null;
            }
            if (strRun != null) {
                p("constellation verified number token " + strRun.length() + " chars");
                blk("constellation verified number token", strRun);
            } else {
                p("constellation produced no verified number token");
            }
        }
        boolean tsf = !mc.es.isEmpty() && !mc.rlm.isEmpty() && !mc.ev.isEmpty();
        if (mc.ts43 && !tsf && !TSON) {
            p("ts43 skipped: invalid RCS onboarding flags for TS.43 provisioning (ES url \"" + mc.es + "\", realm \"" + mc.rlm + "\", entitlement_version \"" + mc.ev + "\")");
        }
        if (TSON || (mc.ts43 && tsf)) {
            p("=== ts43 entitlement, embedded eap-aka ===");
            try {
                strTmpTok = new Ts43(http, tel, mc.es.isEmpty() ? ES : mc.es,
                        mc.rlm.isEmpty() ? ERLM : mc.rlm, mc.ev.isEmpty() ? EVER : mc.ev).tmpTok();
            } catch (Throwable th) {
                err("ts43 route stopped", th);
            }
            if (strTmpTok != null) {
                p("ts43 temporary token: " + strTmpTok);
            } else {
                p("ts43 produced no temporary token");
            }
        }
        p("=== rcc.14 autoconfiguration ===");
        String strUrl = mc.aurl(tel);
        p("acs url " + strUrl + ", header enrichment " + (mc.he ? "on" : "off"));
        android.net.ConnectivityManager.NetworkCallback cb = mc.he ? cell(context, tel, http) : null;
        try {
            Cfg c4 = new Acs(http, tel, strUrl, context, vs, mc).run(strTmpTok, strRun, DGON);
            if (mc.he && http.net == null && (c4 == null || pick(c4.pick(Cfg.AKEY), "").isEmpty())) {
                String w4 = Acs.WHY.get();
                Acs.WHY.set((w4 == null ? "" : w4 + ", ") + "the carrier reads the number from mobile data and this request went over another network, turn on mobile data for this SIM and try again");
            }
            return c4;
        } finally {
            if (cb != null) {
                context.getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(cb);
                p("acs: mobile network for sub " + tel.sid + " released");
            }
        }
    }

    /**
     * Binds a client to the mobile network of a line, so a header enrichment carrier sees the request come from the SIM.
     * @param cx any context
     * @param t4 the line
     * @param h4 the client to bind
     * @return the callback to unregister once the request is done, or null when mobile data is off / no mobile network comes up in time
     * @throws IllegalStateException when the wait gets interrupted
     */
    static android.net.ConnectivityManager.NetworkCallback cell(Context cx, Tel t4, Http h4) {
        android.telephony.TelephonyManager tm = cx.getSystemService(android.telephony.TelephonyManager.class)
                .createForSubscriptionId(t4.sid);
        if (!tm.isDataEnabled()) {
            p("acs: mobile data is off for sub " + t4.sid + ", the request goes over the default network");
            return null;
        }
        android.net.ConnectivityManager cm = cx.getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkRequest nr = new android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(new android.net.TelephonyNetworkSpecifier.Builder().setSubscriptionId(t4.sid).build())
                .build();
        java.util.concurrent.CompletableFuture<android.net.Network> f4 = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.atomic.AtomicBoolean ua = new java.util.concurrent.atomic.AtomicBoolean();
        android.net.ConnectivityManager.NetworkCallback cb = new android.net.ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(android.net.Network n4) {
                f4.complete(n4);
            }

            @Override
            public void onUnavailable() {
                ua.set(true);
                f4.complete(null);
            }
        };
        long t0 = System.currentTimeMillis();
        p("acs: requesting the mobile network for sub " + t4.sid + ", wait " + CTMO + " ms");
        cm.requestNetwork(nr, cb, CTMO);
        android.net.Network n4;
        try {
            n4 = f4.get(CTMO + 1000L, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
            n4 = null;
            p("acs: mobile network wait ended: " + e);
        } catch (InterruptedException e) {
            cm.unregisterNetworkCallback(cb);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("error waiting for the mobile network: " + e, e);
        }
        if (n4 == null) {
            p("acs: no mobile network for sub " + t4.sid + " after " + (System.currentTimeMillis() - t0) + " ms" + (ua.get() ? " (unavailable)" : "") + ", the request goes over the default network");
            if (!ua.get()) cm.unregisterNetworkCallback(cb);
            return null;
        }
        android.net.LinkProperties lp = cm.getLinkProperties(n4);
        p("acs: mobile network " + n4 + " for sub " + t4.sid + " after " + (System.currentTimeMillis() - t0) + " ms, iface "
                + (lp == null ? "unknown" : lp.getInterfaceName() + ", addresses " + lp.getLinkAddresses() + ", dns " + lp.getDnsServers()));
        h4.net = n4;
        return cb;
    }
}
