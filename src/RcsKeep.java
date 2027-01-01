// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.role.RoleManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the Tachyon registration of every active line alive.
 * A periodic job, an exact alarm before the token expires, and a default network callback each
 * wake one pass. A pass renews the registration of every active line and then drains its queue,
 * so an external lookup of the number keeps answering registered. No path here deregisters.
 */
public final class RcsKeep {
    static final String KEEP = "app.kururin.messages.KEEP";
    static final String KERR = "keep_err";
    static final String KCODE = "keep_code";
    static final String KFRC = "keep_frc";
    static final String KRCS = "keep_rcs";
    static final String KLINE = "keep_line";
    static final long LGAP = 60L;
    static final String NONUM = "Waiting for the phone number";
    static final String FAIL = "Registration failed: ";
    static final int JOBP = 7301;
    static final int JOBN = 7302;
    static final int JOBR = 7303;
    static final int JOBT = 7304;
    static final long TICK = 15L * 60L * 1000L;
    static final long SLOP = 600L;
    static final long LEAD = 7200L;
    static final long FORCE = 6L * 3600L;
    static final long WAIT = 1800L;
    static final Pattern OTP = Pattern.compile(
            "^(\\d{6})\\sis\\syour\\sMessages\\sverification\\scode(?:$|\\s(?s).*$)");
    private static final java.util.concurrent.ScheduledExecutorService EX =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
    private static final java.util.Set<String> RUN =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static volatile boolean NET;
    private static volatile Runnable LSN;

    /**
     * Sets the listener that runs each time a line's RCS pass ends.
     * @param r the listener (it runs on the keep thread), or null to drop it
     */
    static void lsn(Runnable r) {
        LSN = r;
    }

    /**
     * Marks a line's RCS pass as done and runs the listener.
     * @param ms the line number
     */
    private static void done(String ms) {
        RUN.remove(ms);
        Runnable r = LSN;
        if (r != null) r.run();
    }
    private static final java.util.concurrent.atomic.AtomicBoolean QD =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Not instantiable.
     */
    private RcsKeep() {}

    /**
     * Starts the keep alive work of this process.
     * @param cx any context
     * @throws IllegalArgumentException when the manifest declares no RcsKeep$Job service, or
     *     declares it without android.permission.BIND_JOB_SERVICE, which JobScheduler reports
     *     from schedule
     * @throws IllegalStateException    when the scheduler refuses the retry / tracker job
     */
    public static void start(Context cx) {
        Context ap = cx.getApplicationContext();
        cnt(ap);
        Db db = new Db(ap);
        try {
            RcsAuto.plan(ap, db);
        } finally {
            db.close();
        }
        if (off(ap)) {
            stop(ap);
            if (!role(ap)) {
                EX.execute(() -> unreg(ap));
            }
            return;
        }
        job(ap);
        net(ap);
        wake(ap);
    }

    /**
     * Drops the Register and ACS failure counts left by builds that counted setup failures, once.
     * @param ap the app context
     */
    static void cnt(Context ap) {
        SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
        if (sp.getBoolean("cnt2", false)) {
            return;
        }
        SharedPreferences.Editor e4 = sp.edit().putBoolean("cnt2", true);
        int n4 = 0;
        for (String k4 : sp.getAll().keySet()) {
            if (k4.startsWith("reg_n") || k4.startsWith("reg_try") || k4.startsWith("acs_n:") || k4.startsWith("acs_try:")) {
                e4.remove(k4);
                n4++;
            }
        }
        e4.commit();
        RcsClient.p("keep: dropped " + n4 + " stale failure counts");
    }

    /**
     * Clears every error and pending code of every line, and asks for one pass now.
     * It returns at once, and each line reads back Registering until its pass ends. The caller
     * clears the norcs flag first, because every path stops while that flag is true.
     * @param cx any context
     * @throws IllegalStateException when the platform carries no telephony service
     */
    public static void register(Context cx) {
        Context ap = cx.getApplicationContext();
        if (off(ap)) {
            stop(ap);
            return;
        }
        SharedPreferences.Editor ed = ap.getSharedPreferences(Cid.PRF, 0).edit();
        for (Tel t4 : RcsClient.lns(ap)) {
            String ms = t4.msis;
            ed.remove(Tgm.ck(KERR, ms, Tgm.BAP))
                    .remove(Tgm.ck(KCODE, ms, Tgm.BAP));
            RUN.add(ms);
        }
        ed.commit();
        start(ap);
    }

    /**
     * Registers one line now, w/o the Register and Constellation waits (the Register button).
     * It returns at once, and the line reads back Registering until its pass ends.
     * @param cx any context
     * @param sb the subscription id of the line
     * @throws IllegalStateException when the platform carries no telephony service
     */
    public static void register(Context cx, int sb) {
        Context ap = cx.getApplicationContext();
        if (off(ap)) {
            stop(ap);
            return;
        }
        Tel t4 = RcsClient.tsb(ap, sb);
        String ms = t4.msis;
        ap.getSharedPreferences(Cid.PRF, 0).edit()
                .remove(Tgm.ck(KERR, ms, Tgm.BAP))
                .remove(Tgm.ck(KCODE, ms, Tgm.BAP))
                .remove(Tgm.ck("mset", ms, Tgm.BAP)).commit();
        RUN.add(ms);
        EX.execute(() -> {
            Db db = new Db(ap);
            Cns.FRC.add(ms);
            try {
                RcsClient.up(ap);
                RcsClient.p("keep: " + ms + " " + one(ap, db, t4, true));
            } finally {
                Cns.FRC.remove(ms);
                db.close();
                done(ms);
            }
            Push.poke(ap);
        });
    }

    /**
     * Reads the registration state of one line out of the stored values.
     * It makes no network call and changes no registration. It reads the SIM check appop and
     * the dynamic code loading state, so call it off the main thread.
     * @param cx    any context
     * @param subId the subscription id, or a value below zero for the chosen line
     * @return Registered, Registering, Waiting for SIM check access, Waiting for DCL,
     *     Waiting for the phone number, Not registered, or
     *     Registration failed: and the raw error text
     * @throws IllegalStateException when the platform carries no telephony service
     */
    public static String status(Context cx, int subId) {
        Context ap = cx.getApplicationContext();
        String ms = RcsClient.tsb(ap, subId).msis;
        if (ms.isEmpty()) {
            return NONUM;
        }
        SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
        if (blk(ap, ms)) {
            return "Waiting for SIM check access";
        }
        if (Dcl.blocked(ap)) {
            return "Waiting for DCL";
        }
        if (RUN.contains(ms) || sp.getLong(Tgm.ck(KCODE, ms, Tgm.BAP), 0L) != 0L) {
            return "Registering";
        }
        String er = Cid.nz(sp.getString(Tgm.ck(KERR, ms, Tgm.BAP), ""));
        if (!er.isEmpty()) {
            return FAIL + Tgm.fe(ap, er);
        }
        String tk = Cid.nz(sp.getString(Tgm.ck("reg_tok", ms, Tgm.BAP), ""));
        boolean ok = !tk.isEmpty()
                && sp.getLong(Tgm.ck("reg_exp", ms, Tgm.BAP), 0L) > System.currentTimeMillis() / 1000L;
        return ok ? "Registered" : "Not registered";
    }

    /**
     * Finishes the registration of a line that waits for its verification code.
     * It returns at once and runs Verify on the keep thread. A body that doesn't match the
     * Messages verification text / a carrier code pattern changes nothing, and a code that got used in the last 30 min gets skipped.
     * @param cx   any context
     * @param from the sender address, which the match ignores
     * @param body the message text, null for none
     * @param sb   the subscription id the SMS came in on, -1 when it isn't known
     * @return true when the body is a Messages verification code (no notification gets posted for it)
     */
    public static boolean onSms(Context cx, String from, String body, int sb) {
        if (body == null) {
            return false;
        }
        Context ap = cx.getApplicationContext();
        SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
        String cd = otp(sp, body);
        if (cd == null) {
            return false;
        }
        // Messages (fork): anyone can send a text that looks like a code, so it only counts as one while this
        // phone is actually waiting for an RCS sign-in code; otherwise it's an ordinary text
        if (!waitingForCode(sp)) {
            RcsClient.p("keep: a text from " + from + " looks like a sign-in code, but no sign-in waits for one");
            return false;
        }
        long nw = System.currentTimeMillis() / 1000L;
        synchronized (RUN) {
            if (nw - sp.getLong("vc_used:" + cd, 0L) < WAIT) {
                RcsClient.p("keep: verification code from " + from + " already used, skipping it");
                return true;
            }
            sp.edit().putLong("vc_used:" + cd, nw).commit();
        }
        RcsClient.p("keep: a verification code arrived from " + from);
        EX.execute(() -> {
            // Messages (fork): a code whose Verify failed (e.g. a network blip) may be used again
            if (!vrf(ap, cd, sb)) {
                sp.edit().remove("vc_used:" + cd).commit();
                RcsClient.p("keep: verify didn't go through, the code may be tried again");
            }
        });
        return true;
    }

    /**
     * Messages (fork): tells if an RCS sign-in is waiting for a texted code: a Register that wasn't verified yet
     * (a pending registration token), or a carrier autoconfiguration that asked for a code in the last 15 minutes.
     * @param sp the app prefs
     * @return true while a code is expected
     */
    static boolean waitingForCode(SharedPreferences sp) {
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String, ?> e4 : sp.getAll().entrySet()) {
            String k = e4.getKey();
            Object v = e4.getValue();
            if (k.startsWith("reg_pend") && v instanceof String && !((String) v).isEmpty()) return true;
            if (k.startsWith("acs_otpw_") && v instanceof Long && now - (Long) v < 15 * 60 * 1000L) return true;
        }
        return false;
    }

    /**
     * Pulls the sign-in code out of an SMS body.
     * @param sp   the app prefs, which hold the cached carrier settings w/ the code patterns (mcfg field 5)
     * @param body the message text
     * @return the six digit code, or null when no pattern matches
     */
    static String otp(SharedPreferences sp, String body) {
        Matcher m4 = OTP.matcher(body);
        if (m4.matches()) {
            return m4.group(1);
        }
        for (java.util.Map.Entry<String, ?> e4 : sp.getAll().entrySet()) {
            if (!e4.getKey().startsWith("mcfg:") || !(e4.getValue() instanceof String) || ((String) e4.getValue()).isEmpty()) {
                continue;
            }
            Matcher m5;
            try {
                String r5 = Mcfg.rx((String) e4.getValue());
                if (r5.isEmpty()) {
                    continue;
                }
                m5 = Pattern.compile(r5).matcher(body);
            } catch (IOException | java.util.regex.PatternSyntaxException e5) {
                RcsClient.err("keep: carrier code pattern at " + e4.getKey() + " doesn't compile", e5);
                continue;
            }
            if (!m5.find()) {
                continue;
            }
            for (int g4 = 1; g4 <= m5.groupCount(); g4++) {
                if (m5.group(g4) != null) {
                    RcsClient.p("keep: carrier code pattern at " + e4.getKey() + " matched an SMS");
                    return m5.group(g4);
                }
            }
        }
        return null;
    }

    /**
     * Runs Verify on the line that got the code, in every scope that holds a pending Register token.
     * A line w/ no pending Register token sends the code to its ACS otp step instead (fallback).
     * A failure leaves the stored error on that line and the next wake tries again.
     * @param cx the app context
     * @param cd the six digit code
     * @param sb the subscription id the code came in on, -1 to try every line
     */
    static boolean vrf(Context cx, String cd, int sb) {
        boolean ok = false;
        RcsClient.up(cx);
        SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        for (Tel t4 : RcsClient.lns(cx)) {
            String ms = t4.msis;
            if (ms.isEmpty() || (sb >= 0 && t4.sid != sb)) continue;
            RUN.add(ms);
            try {
                String r4 = RcsClient.vall(cx, t4, cd);
                if (r4.isEmpty()) {
                    Mcfg m4 = Mcfg.get(cx, t4);
                    RcsClient.p("keep: FALLBACK, no Register waits on " + ms + " for this code, sending it to the ACS otp step (Bugle VerifyOtpState, owner choice)");
                    RcsClient.p("keep: " + ms + " " + new Acs(new Http(), t4, m4.aurl(t4), cx, null, m4).vot(cd));
                    ok = true;
                    continue;
                }
                RcsClient.p("keep: " + ms + " " + r4);
                ok = true;
                sp.edit().remove(Tgm.ck(KCODE, ms, Tgm.BAP))
                        .remove(Tgm.ck(KERR, ms, Tgm.BAP))
                        .remove(Tgm.ck("mset", ms, Tgm.BAP)).commit();
            } catch (IOException | RuntimeException e4) {
                RcsClient.err("keep: verify failed for " + ms, e4);
                sp.edit().putString(Tgm.ck(KERR, ms, Tgm.BAP), String.valueOf(e4)).commit();
            } finally {
                done(ms);
            }
        }
        wake(cx);
        return ok;
    }

    /**
     * Runs one keep pass over every active line, re-arms the expiry wake, and pokes the push
     * streams so a stream that waits for a token reads the new one.
     * The alarm lands 600 seconds before the first token of any line expires, which is the
     * slop Bugle reads from tachyon_registration_timeout_slop_ms. The app RCS token of a line
     * with MLS packages counts too. A token already inside the slop arms no alarm. The periodic job holds the retry, so the pass does not repeat
     * every minute.
     * @param cx the app context
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static void pass(Context cx) {
        if (off(cx)) {
            return;
        }
        RcsClient.up(cx);
        SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        Db db = new Db(cx);
        long at = 0L;
        try {
            for (Tel t4 : RcsClient.lns(cx)) {
                RUN.add(t4.msis);
                try {
                    RcsClient.p("keep: " + t4.msis + " " + one(cx, db, t4, false));
                } finally {
                    done(t4.msis);
                }
                long xr = sp.getLong(Tgm.ck("reg_exp", t4.msis, Tgm.APP), 0L) - LEAD + SLOP;
                for (long xp : new long[] {sp.getLong(Tgm.ck("reg_exp", t4.msis, Tgm.BAP), 0L), xr}) {
                    if ((xp - SLOP) * 1000L > System.currentTimeMillis() + 60000L && (at == 0L || xp < at)) {
                        at = xp;
                    }
                }
            }
        } finally {
            db.close();
        }
        if (at != 0L) {
            arm(cx, (at - SLOP) * 1000L);
        }
        Push.poke(cx);
    }

    /**
     * Keeps one line registered and drains its queue.
     * It renews the Bugle scope first, because a LookupRegistered of the line answers with the
     * record that scope holds. Then rcs signs the app RCS scope in again for a line with MLS
     * packages.
     * A denied SIM check appop or blocked dynamic code loading ends the pass with no network
     * call. A line with no phone number ends it with no network call as well, because each
     * store key and each sign-in names the number. A code wait that timed out or a pending code skips the renewal and still drains the queue,
     * because the pull runs on the token the autoconfiguration answer carries.
     * It holds the RcsClient monitor over the renewal, because the scope, the line and the
     * wire format live in static fields that every caller of RcsClient shares.
     * @param cx the app context
     * @param db the local store, for the messages the pull returns
     * @param t4 the line to keep
     * @param frc true to skip the Register and Constellation waits (the Register button)
     * @return the state of that line, in the words status returns
     */
    static String one(Context cx, Db db, Tel t4, boolean frc) {
        String ms = t4.msis;
        if (ms.isEmpty()) {
            return NONUM;
        }
        SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String ek = Tgm.ck(KERR, ms, Tgm.BAP);
        String ok = Tgm.ck(KCODE, ms, Tgm.BAP);
        String fk = Tgm.ck(KFRC, ms, Tgm.BAP);
        if (blk(cx, ms)) {
            return "Waiting for SIM check access";
        }
        if (Dcl.blocked(cx)) {
            return "Waiting for DCL";
        }
        long nw = System.currentTimeMillis() / 1000L;
        long cd = sp.getLong(ok, 0L);
        if (cd != 0L && nw - cd < WAIT) {
            return "Registering";
        }
        String st = "";
        if (cd != 0L) {
            st = "no verification code arrived within " + WAIT + " seconds";
            RcsClient.p("keep: " + ms + " " + st + ", the Register back-off picks the next try");
            sp.edit().remove(ok).putString(ek, st).commit();
        }
        boolean lv = false;
        try {
            simc(cx, sp, t4);
            if (st.isEmpty()) {
                synchronized (RcsClient.class) {
                    Tgm.RAP = Tgm.BAP;
                    Tgm.RIP = Tgm.BAP;
                    Tgm.MS = ms;
                    Tgm g4 = RcsClient.tg(cx, t4);
                    if (frc || Tgm.ctok(cx) == null || nw - sp.getLong(fk, 0L) >= FORCE) {
                        RcsClient.rfo(cx, g4, t4, frc);
                        sp.edit().putLong(fk, nw).commit();
                    }
                    Cns.FRC.remove(ms);
                    if (!Cid.nz(sp.getString(ek, "")).startsWith("RCS sign-in: ")) {
                        sp.edit().remove(ek).commit();
                    }
                    mset(cx, sp, g4, t4, nw);
                    // Messages: the Register button also forces the RCS sign-in below, so it skips the number check
                    // wait and the setup retry wait there too, as the app says it does (the callers clear it after)
                    if (frc) Cns.FRC.add(ms);
                    rcs(cx, sp, g4, t4, nw, frc);
                    Cns.FRC.remove(ms);
                    Tgm.RAP = Tgm.BAP;
                    lv = Tgm.ctok(cx) != null;
                }
                if (wait(sp, ms) && !lv) {
                    sp.edit().putLong(ok, nw).commit();
                    String pr = RcsClient.pul1(cx, db, t4);
                    RcsClient.p("keep: " + ms + " pull " + pr);
                    return "Registering";
                }
            }
            String pr = RcsClient.pul1(cx, db, t4);
            RcsClient.p("keep: " + ms + " pull " + pr);
            if (!st.isEmpty()) {
                return FAIL + Tgm.fe(cx, st);
            }
            if (pr.startsWith("pull failed") || pr.startsWith("pull grpc-status")
                    || pr.startsWith("no usable")) {
                String se = Cid.nz(sp.getString(ek, ""));
                if (se.startsWith("RCS sign-in: ")) {
                    return FAIL + Tgm.fe(cx, se);
                }
                sp.edit().putString(ek, pr).commit();
                return FAIL + Tgm.fe(cx, pr);
            }
            return "Registered";
        } catch (RcsClient.RegFail e4) {
            RcsClient.err("keep: " + ms, e4);
            String tx = Cid.nz(e4.getMessage());
            sp.edit().putString(ek, tx).commit();
            return FAIL + Tgm.fe(cx, tx);
        } catch (IOException | RuntimeException e4) {
            RcsClient.err("keep: " + ms, e4);
            String tx = String.valueOf(e4);
            sp.edit().putString(ek, tx).commit();
            return FAIL + Tgm.fe(cx, tx);
        }
    }

    /**
     * Drops a line's ACS and Constellation state when the SIM behind its number changed (Bugle keys its config by SIM id).
     * An empty stored / current IMSI or ICCID skips that compare, since the platform hides both w/o identifier access.
     * @param cx the app context
     * @param sp the stored values
     * @param t4 the line
     * @throws SecurityException when the app lacks READ_PHONE_STATE
     */
    static void simc(Context cx, SharedPreferences sp, Tel t4) {
        String ms = t4.msis;
        SubscriptionManager sm = cx.getSystemService(SubscriptionManager.class);
        android.telephony.SubscriptionInfo si = sm == null ? null : sm.getActiveSubscriptionInfo(t4.sid);
        String ic = si == null ? "" : Cid.nz(si.getIccId());
        String im = t4.imsi;
        String oi = Cid.nz(sp.getString("simi:" + ms, ""));
        String oc = Cid.nz(sp.getString("simc:" + ms, ""));
        boolean ci = !oi.isEmpty() && !im.isEmpty() && !oi.equals(im);
        boolean cc = !oc.isEmpty() && !ic.isEmpty() && !oc.equals(ic);
        SharedPreferences.Editor ed = sp.edit();
        if (!im.isEmpty()) ed.putString("simi:" + ms, im);
        if (!ic.isEmpty()) ed.putString("simc:" + ms, ic);
        if (im.isEmpty() && ic.isEmpty()) {
            RcsClient.p("keep: " + ms + " SIM change check skipped, no IMSI / ICCID readable");
        }
        if (ci || cc) {
            for (String k4 : new String[] {"acs_tok_", "acs_ver_", "acs_proof_", "acs_imh_", "acs_kdh_", "acs_fts_", "acs_val_", "acs_upd_", "acs_atk_",
                    "acs_try:", "acs_n:", "acs_why:", "cns_tok:", "cns_exp:", "cns_wt:", "vimsi:", "vmsis:", "vsid:"}) {
                ed.remove(k4 + ms);
            }
            ed.remove(Acs.rky(ms));
            RcsClient.p("keep: " + ms + " SIM changed (" + (ci ? "IMSI" : "") + (ci && cc ? " and " : "") + (cc ? "ICCID" : "")
                    + " differ from the stored SIM), dropped the ACS and Constellation state of the old SIM");
        }
        ed.commit();
    }

    /**
     * Sets up MLS for a line, or renews its MLS cert when it's due (bs3/ddru.smali L1283), retrying once per {@code WAIT}: RCS sign-in, config refresh, cert, and packages.
     * @param cx the app context
     * @param sp the stored values
     * @param g4 the client of the line
     * @param t4 the line
     * @param nw the current epoch second
     */
    static void mset(Context cx, SharedPreferences sp, Tgm g4, Tel t4, long nw) {
        String ms = t4.msis;
        String mk = Tgm.ck("mset", ms, Tgm.BAP);
        boolean up = sp.getBoolean(Tgm.ck("mls_kp", ms, Tgm.APP), false);
        if (nw - sp.getLong(mk, 0L) < WAIT) {
            RcsClient.p("keep: " + ms + " MLS setup waits " + (WAIT - nw + sp.getLong(mk, 0L)) + "s");
            return;
        }
        try {
            RcsClient.p("keep: " + ms + " checking if the MLS certificate needs a refresh");
            long[] ag = RcsClient.mage(sp, ms);
            boolean rn = RcsClient.mrnw(ag, nw, ms);
            if (up && !rn) {
                RcsClient.p("keep: " + ms + " MLS certificate needs no refresh");
                return;
            }
            if (!Cid.nz(sp.getString(Tgm.ck("reg_pend", ms, Tgm.APP), "")).isEmpty()) {
                RcsClient.p("keep: " + ms + " MLS setup waits for the RCS verification code");
                return;
            }
            if (sp.getString(Tgm.ck("reg_inst", ms, Tgm.APP), "").isEmpty()) {
                RcsClient.p("keep: " + ms + " RCS sign-in, token " + RcsClient.rrg(cx, g4, t4, Tgm.APP, false).length + " bytes");
                if (!Cid.nz(sp.getString(Tgm.ck("reg_pend", ms, Tgm.APP), "")).isEmpty()) {
                    sp.edit().putLong(mk, nw).commit();
                    RcsClient.p("keep: " + ms + " MLS setup waits for the RCS verification code");
                    return;
                }
            }
            if (rn) {
                String pf = sp.getString("acs_proof_" + ms, "");
                if (ag == null || pf.isEmpty() || Acs.pex(pf) - RcsClient.MPF <= nw) {
                    RcsClient.p("keep: " + ms + " ACS signature " + (pf.isEmpty() ? "missing" : "expires " + java.time.Instant.ofEpochSecond(Acs.pex(pf)))
                            + ", running a config refresh w/ the ACS back-off before the certificate request");
                    if (RcsClient.pacs(cx, t4) == null) {
                        throw new IOException("autoconfiguration returned no configuration for " + ms);
                    }
                }
                String old = sp.getString(Tgm.ck("mls_chain", ms, Tgm.APP), "");
                RcsClient.p("keep: " + ms + " proceeding w/ certificate chain refresh");
                String rs = RcsClient.mact(cx, sp, ms, "cert", "");
                RcsClient.p("keep: " + ms + " " + rs);
                if (old.equals(sp.getString(Tgm.ck("mls_chain", ms, Tgm.APP), ""))) {
                    throw new IOException("error refreshing the MLS certificate of " + ms + ": " + rs);
                }
            }
            RcsClient.p("keep: " + ms + " " + RcsClient.mact(cx, sp, ms, "mlsup", ""));
        } catch (java.net.UnknownHostException e4) {
            RcsClient.err("keep: MLS setup of " + ms, e4);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException e4) {
            sp.edit().putLong(mk, nw).commit();
            RcsClient.err("keep: MLS setup of " + ms, e4);
        }
    }

    /**
     * Signs a line in again under app RCS once its token of that scope is inside {@code LEAD}.
     * It tries once per {@code WAIT}, since each try costs Constellation calls. A failure lands in {@code keep_err} so the status line shows it.
     * The caller holds the RcsClient monitor and set Tgm.MS to the line.
     * @param cx the app context
     * @param sp the stored values
     * @param g4 the client of the line
     * @param t4 the line
     * @param nw the current epoch second
     * @param frc true to skip the try gap and the Register back-off (the Register button)
     */
    static void rcs(Context cx, SharedPreferences sp, Tgm g4, Tel t4, long nw, boolean frc) {
        String ms = t4.msis;
        String rk = Tgm.ck(KRCS, ms, Tgm.BAP);
        String ek = Tgm.ck(KERR, ms, Tgm.BAP);
        if (sp.getLong(Tgm.ck("reg_exp", ms, Tgm.APP), 0L) - nw > LEAD) {
            if (Cid.nz(sp.getString(ek, "")).startsWith("RCS sign-in: ")) {
                sp.edit().remove(ek).commit();
            }
            return;
        }
        if (!frc && nw - sp.getLong(rk, 0L) < WAIT) {
            RcsClient.p("keep: " + ms + " RCS sign-in waits " + (WAIT - (nw - sp.getLong(rk, 0L)))
                    + " s more, because each try costs Constellation calls. The Register button skips this gap");
            return;
        }
        Tgm.RAP = Tgm.APP;
        try {
            sp.edit().putLong(rk, nw).commit();
            RcsClient.p("keep: " + ms + " RCS sign-in, token "
                    + RcsClient.rrg(cx, g4, t4, Tgm.APP, frc).length + " bytes");
            sp.edit().remove(ek).commit();
        } catch (IOException | RuntimeException e4) {
            RcsClient.err("keep: RCS sign-in of " + ms, e4);
            sp.edit().putString(ek, "RCS sign-in: " + e4).commit();
        } finally {
            Tgm.RAP = Tgm.BAP;
        }
    }

    /**
     * States whether a Register of one line in the Bugle scope still waits for its code.
     * @param sp the stored values
     * @param ms the msisdn of the line
     * @return true when the pending token of a Register answer waits for Verify
     */
    static boolean wait(SharedPreferences sp, String ms) {
        return !Cid.nz(sp.getString(Tgm.ck("reg_pend", ms, Tgm.BAP), "")).isEmpty();
    }

    /**
     * States whether the SIM check appop allows the number check of a registration.
     * The platform hides the name of the appop from the sdk, and declares it as
     * android:use_icc_auth_with_device_identifier at core/java/android/app/AppOpsManager.java
     * lines 2414 to 2421 of android17-security-release. TelephonyPermissions reads the same
     * appop and takes the allowed and the foreground mode, at
     * telephony/common/com/android/internal/telephony/TelephonyPermissions.java lines 484 to
     * 489 of the same branch.
     * @param cx any context
     * @return true when the number check may run
     */
    static boolean icc(Context cx) {
        int md = iccMode(cx);
        return md == AppOpsManager.MODE_ALLOWED || md == AppOpsManager.MODE_FOREGROUND;
    }

    /**
     * Messages (fork): the raw mode of the SIM check appop. Android 11 doesn't have that appop and throws on its name,
     * which crashed the app on every start there.
     * @param cx any context
     * @return the AppOpsManager mode, MODE_ERRORED when this Android has no such appop
     */
    static int iccMode(Context cx) {
        if (Build.VERSION.SDK_INT < 31) return AppOpsManager.MODE_ERRORED;
        return cx.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(
                "android:use_icc_auth_with_device_identifier",
                android.os.Process.myUid(), cx.getPackageName());
    }

    /**
     * States whether a line waits for the SIM check appop.
     * A line needs the appop once a SIM check on it (TS.43 / a Constellation TS.43 challenge) hit a
     * {@code SecurityException}. The carrier settings drop the flag on SIMs that don't use TS.43.
     * @param cx any context
     * @param ms the msisdn of the line
     * @return true when the line needs the appop and the appop is off
     */
    static boolean blk(Context cx, String ms) {
        // Messages (fork): nobody can turn on an appop that Android 11 doesn't have, so no page asks for it there
        return Build.VERSION.SDK_INT >= 31 && cx.getSharedPreferences(Cid.PRF, 0).getBoolean(Tel.ICCN + ms, false) && !icc(cx);
    }

    /**
     * States whether any active line waits for the SIM check appop.
     * @param cx any context
     * @return true when the pairing page has to show
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static boolean need(Context cx) {
        if (icc(cx)) return false;
        for (Tel t4 : RcsClient.lns(cx)) {
            if (!t4.msis.isEmpty() && blk(cx, t4.msis)) return true;
        }
        return false;
    }

    /**
     * States whether RCS work must stay off: the account holder turned RCS off / this app isn't the default SMS app.
     * @param cx any context
     * @return true while no path may register
     */
    static boolean off(Context cx) {
        return cx.getSharedPreferences(Cid.PRF, 0).getBoolean("norcs", false) || !role(cx);
    }

    /**
     * Checks whether this app holds the SMS role.
     * @param cx any context
     * @return true while this app is the default SMS app
     */
    static boolean role(Context cx) {
        return cx.getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_SMS);
    }

    /**
     * Drops every registration this app stored on the server, so Google Messages gets the line back after a role loss.
     * Failures get logged and the stored token stays, so the next start tries again.
     * @param cx the app context
     */
    static synchronized void unreg(Context cx) {
        SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        long nw = System.currentTimeMillis() / 1000L;
        java.util.TreeSet<String> ks = new java.util.TreeSet<>();
        for (java.util.Map.Entry<String, ?> e4 : sp.getAll().entrySet()) {
            String k4 = e4.getKey();
            if (k4.startsWith("reg_tok:") && e4.getValue() instanceof String && !((String) e4.getValue()).isEmpty()
                    && sp.getLong("reg_exp" + k4.substring(7), 0L) > nw) {
                ks.add(k4);
            }
        }
        for (String k4 : ks) {
            String[] pt = k4.split(":");
            String ms = pt[1];
            String ap = pt.length > 2 ? pt[2] : Tgm.BAP;
            sp.edit().remove(Tgm.ck(KRCS, ms, Tgm.BAP)).commit();
            synchronized (RcsClient.class) {
                String oa = Tgm.RAP;
                String oi = Tgm.RIP;
                String om = Tgm.MS;
                try {
                    Tel t4 = RcsClient.tms(cx, ms);
                    Tgm g4 = RcsClient.tg(cx, t4);
                    Tgm.MS = ms;
                    Tgm.RAP = ap;
                    Tgm.RIP = ap;
                    RcsClient.p("keep: SMS role lost, " + RcsClient.unrg(cx, g4, t4));
                } catch (IOException | RuntimeException e4) {
                    RcsClient.err("keep: SMS role lost, Unregister of " + ms + " under " + ap, e4);
                } finally {
                    Tgm.RAP = oa;
                    Tgm.RIP = oi;
                    Tgm.MS = om;
                }
            }
        }
    }

    /**
     * Queues Bugle's DisableRcs work for each line (the RCS chats switch going off).
     * @param cx any context
     */
    static void disr(Context cx) {
        Context ap = cx.getApplicationContext();
        EX.execute(() -> {
            try {
                for (Tel t4 : RcsClient.lns(ap)) {
                    disl(ap, t4);
                }
            } catch (RuntimeException e4) {
                RcsClient.err("listing the lines for rcs off", e4);
            }
        });
    }

    /**
     * Runs Bugle's DisableRcs steps for a line (bs3/doer.smali c), logging each step.
     * A failure gets logged w/o a retry, since Bugle's retry stops at its config check once the validity is 0.
     * @param ap the app context
     * @param t4 the line
     */
    private static void disl(Context ap, Tel t4) {
        String ms = t4.msis;
        SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
        RcsClient.p("rcs off: disable request for " + ms);
        try {
            if (!Acs.cfok(sp, ms)) {
                return;
            }
            boolean pf = sp.getBoolean("norcs", false);
            RcsClient.p("rcs off: " + ms + " availability " + (pf ? "DISABLED_FROM_PREFERENCES" : "RCS chats switch on"));
            if (!pf) {
                RcsClient.p("rcs off: " + ms + " can't send the disable request, availability mismatch");
                return;
            }
            if (ms.isEmpty()) {
                RcsClient.p("rcs off: skip clearing the auth token, the line has no number");
            } else {
                RcsClient.p("rcs off: " + ms + " clearing the RCS auth token, the user turned RCS off");
                sp.edit().remove(Tgm.ck("reg_tok", ms, Tgm.APP)).remove(Tgm.ck("reg_exp", ms, Tgm.APP))
                        .remove(Tgm.ck("reg_pend", ms, Tgm.APP)).commit();
            }
            sp.edit().putString("acs_val_" + ms, "0").commit();
            RcsClient.p("rcs off: " + ms + " stored validity 0, sending rcs_state -4");
            synchronized (RcsClient.class) {
                Mcfg m4 = Mcfg.get(ap, t4);
                RcsClient.p("rcs off: " + ms + " " + new Acs(new Http(), t4, m4.aurl(t4), ap, null, m4).off("-4"));
            }
        } catch (IOException | RuntimeException e4) {
            RcsClient.err("sending the rcs off request for " + ms, e4);
        }
    }

    /**
     * Cancels the periodic job, any pending pass and the expiry alarm, and pokes the push
     * streams, which stop because the line list reads empty while RCS is off.
     * @param cx the app context
     */
    static void stop(Context cx) {
        JobScheduler js = cx.getSystemService(JobScheduler.class);
        js.cancel(JOBP);
        js.cancel(JOBN);
        cx.getSystemService(AlarmManager.class).cancel(pin(cx));
        Push.poke(cx);
    }

    /**
     * Schedules the 15 minute periodic job when the scheduler holds none.
     * JobInfo.getMinPeriodMillis of android17-security-release is 15 minutes, at
     * apex/jobscheduler/framework/java/android/app/job/JobInfo.java line 210.
     * @param cx the app context
     * @throws IllegalArgumentException when the manifest declares no RcsKeep$Job service
     */
    static void job(Context cx) {
        JobScheduler js = cx.getSystemService(JobScheduler.class);
        if (js.getPendingJob(JOBP) != null) {
            return;
        }
        js.schedule(new JobInfo.Builder(JOBP, new ComponentName(cx, Job.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(TICK)
                .build());
    }

    /**
     * Schedules a one-shot job for a due time, or cancels it when nothing is due.
     * Builder calls per android17-security-release
     * apex/jobscheduler/framework/java/android/app/job/JobInfo.java: setRequiredNetworkType
     * (line 1524), setMinimumLatency (line 1900), and setPersisted (line 2187).
     * @param cx  any context
     * @param id  the job id, {@code JOBR} / {@code JOBT}
     * @param due the due time in ms since the epoch, or {@code Long.MAX_VALUE} for nothing due
     * @param net true to wait for any network
     * @throws IllegalStateException    when the scheduler refuses the job
     * @throws IllegalArgumentException when the manifest declares no RcsKeep$Job service
     */
    static void at(Context cx, int id, long due, boolean net) {
        JobScheduler js = cx.getSystemService(JobScheduler.class);
        if (due == Long.MAX_VALUE) {
            js.cancel(id);
            return;
        }
        JobInfo.Builder b4 = new JobInfo.Builder(id, new ComponentName(cx, Job.class))
                .setMinimumLatency(Math.max(0L, due - System.currentTimeMillis()))
                .setPersisted(true);
        if (net) {
            b4.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        }
        if (js.schedule(b4.build()) != JobScheduler.RESULT_SUCCESS) {
            throw new IllegalStateException("error scheduling job " + id + ": RESULT_FAILURE");
        }
    }

    /**
     * Marks a job as expedited where the platform has it (Android 12+).
     * @param jb the job builder
     * @return the same builder
     */
    static JobInfo.Builder fast(JobInfo.Builder jb) {
        return Build.VERSION.SDK_INT >= 31 ? jb.setExpedited(true) : jb;
    }

    /**
     * Asks for one pass as soon as the scheduler allows it.
     * The pass runs as an expedited job, which JobStatus.canRunInDoze allows to run while the
     * device sleeps, at apex/jobscheduler/service/java/com/android/server/job/controllers/
     * JobStatus.java lines 2111 to 2117 of android17-security-release.
     * @param cx the app context
     * @throws IllegalArgumentException when the manifest declares no RcsKeep$Job service
     * @throws IllegalStateException    when the scheduler refuses the job
     */
    static void wake(Context cx) {
        int r4 = cx.getSystemService(JobScheduler.class).schedule(
                fast(new JobInfo.Builder(JOBN, new ComponentName(cx, Job.class)))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build());
        if (r4 != JobScheduler.RESULT_SUCCESS) {
            throw new IllegalStateException("error scheduling job " + JOBN + ": RESULT_FAILURE");
        }
    }

    /**
     * Registers one default network callback for this process.
     * A second call changes nothing, because one callback per process is enough.
     * @param cx the app context
     */
    static void net(Context cx) {
        if (NET) {
            return;
        }
        NET = true;
        cx.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(
                new ConnectivityManager.NetworkCallback() {
                    /**
                     * Wakes one pass when a network comes up.
                     * @param nw the network that came up
                     */
                    @Override
                    public void onAvailable(Network nw) {
                        if (!off(cx)) {
                            wake(cx);
                        }
                    }
                });
    }

    /**
     * Sets the exact wake that renews a token before it expires.
     * USE_EXACT_ALARM grants this with no step for the account holder, which
     * AlarmManagerService.hasUseExactAlarmInternal reads at
     * apex/jobscheduler/service/java/com/android/server/alarm/AlarmManagerService.java lines
     * 2742 to 2745 of android17-security-release.
     * @param cx the app context
     * @param at the wake time, in milliseconds since the epoch
     */
    static void arm(Context cx, long at) {
        cx.getSystemService(AlarmManager.class)
                .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pin(cx));
    }

    /**
     * Builds the alarm target of the expiry wake.
     * @param cx the app context
     * @return the broadcast that reaches Wake with the keep action
     */
    static PendingIntent pin(Context cx) {
        return PendingIntent.getBroadcast(cx, 0,
                new Intent(cx, Wake.class).setAction(KEEP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Runs a keep pass for the periodic job and every wake, and a RcsAuto pass for the retry / tracker job. */
    public static final class Job extends JobService {
        /**
         * Starts a RcsAuto pass for the retry / tracker job. For any other job, it starts one
         * pass on the keep thread one second from now, or joins the pass that waits
         * there already. A wake that arrives while a pass waits adds no second pass, because the
         * waiting pass reads the newest state when it starts. The delay covers the periodic job
         * and a wake that the scheduler starts in the same moment. A pass that throws leaves the job
         * finished, because the scheduler runs the periodic job again and every wake source
         * asks for another pass.
         * @param pr the job parameters, which jobFinished names
         * @return true when this job queued a pass, false when a queued keep pass covers it
         */
        @Override
        public boolean onStartJob(JobParameters pr) {
            int id = pr.getJobId();
            if (id == JOBR || id == JOBT) {
                RcsAuto.pass(getApplicationContext(), id == JOBR, () -> jobFinished(pr, false));
                return true;
            }
            if (!QD.compareAndSet(false, true)) {
                return false;
            }
            EX.schedule(() -> {
                QD.set(false);
                try {
                    pass(getApplicationContext());
                } finally {
                    jobFinished(pr, false);
                }
            }, 1L, java.util.concurrent.TimeUnit.SECONDS);
            return true;
        }

        /**
         * Reports that the pass wants another run after the scheduler stopped it.
         * @param pr the job parameters
         * @return true, so the scheduler runs this job again
         */
        @Override
        public boolean onStopJob(JobParameters pr) {
            return true;
        }
    }

    /** Wakes the keep work on the expiry alarm, on boot and after an update of this app. */
    public static final class Wake extends BroadcastReceiver {
        /**
         * Starts the keep work for one of the three actions this receiver declares.
         * Any other action changes nothing.
         * @param cx the receiver context
         * @param it the broadcast, whose action names the work
         */
        @Override
        public void onReceive(Context cx, Intent it) {
            String a4 = it.getAction();
            Context ap = cx.getApplicationContext();
            if (KEEP.equals(a4)) {
                if (!off(ap)) {
                    wake(ap);
                }
            } else if (Intent.ACTION_BOOT_COMPLETED.equals(a4)
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a4)) {
                Later.rearm(ap);
                start(ap);
            }
        }
    }

    /** Wakes the keep work when the SIM setup or the default messaging app changes. */
    public static final class Line extends BroadcastReceiver {
        /**
         * Starts the keep work for one of the three actions this receiver declares, at most once per {@code LGAP} seconds.
         * Losing the SMS role stops all RCS work and drops the registrations right away.
         * @param cx the receiver context
         * @param it the broadcast, whose action names the work
         */
        @Override
        public void onReceive(Context cx, Intent it) {
            String a4 = it.getAction();
            if (CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED.equals(a4)
                    || SubscriptionManager.ACTION_DEFAULT_SMS_SUBSCRIPTION_CHANGED.equals(a4)
                    || Telephony.Sms.Intents.ACTION_DEFAULT_SMS_PACKAGE_CHANGED.equals(a4)) {
                Context ap = cx.getApplicationContext();
                if (Telephony.Sms.Intents.ACTION_DEFAULT_SMS_PACKAGE_CHANGED.equals(a4)
                        && !it.getBooleanExtra(Telephony.Sms.Intents.EXTRA_IS_DEFAULT_SMS_APP, true)) {
                    stop(ap);
                    PendingResult pr = goAsync();
                    EX.execute(() -> {
                        try {
                            unreg(ap);
                        } finally {
                            pr.finish();
                        }
                    });
                    return;
                }
                SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
                long nw = System.currentTimeMillis() / 1000L;
                if (off(ap) || Math.abs(nw - sp.getLong(KLINE, 0L)) < LGAP) {
                    return;
                }
                sp.edit().putLong(KLINE, nw).commit();
                PendingResult pr = goAsync();
                EX.execute(() -> {
                    try {
                        start(ap);
                    } finally {
                        pr.finish();
                    }
                });
            }
        }
    }
}
