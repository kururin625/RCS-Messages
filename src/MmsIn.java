// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.provider.Telephony;
import android.telephony.PhoneNumberUtils;
import android.telephony.ServiceState;
import android.telephony.SmsManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Carrier MMS receive path: the WAP push notification, the SmsManager download w/ retries, and the download result (the raw push stays in files/mmsin/token.ind until the message is stored).
 */
final class MmsIn {
    static final String ACT = "app.kururin.messages.MMS_DOWNLOADED";
    static final String SUB = "mms_sub_id";
    private static final String TK = "mms_tok";
    private static final String ROW = "mms_row";
    private static final String THR = "mms_thr";
    private static final String TRY = "mms_try";
    private static final String T0 = "mms_t0";
    private static final String LOC = "mms_loc";
    private static final String TID = "mms_tid";
    private static final int JOBM = 0x4d490000;
    private static final long WIN = 20L * 60L * 1000L;
    private static final long BMAX = 2L * 60L * 60L * 1000L;
    private static final int AUTO = 1;
    private static final int MAN = 2;
    private static final int NORT = 3;
    private static final SecureRandom RNG = new SecureRandom();

    /**
     * Not instantiable.
     */
    private MmsIn() {}

    /**
     * Handles a WAP_PUSH_DELIVER broadcast of type application/vnd.wap.mms-message.
     *
     * @param cx the receiver context
     * @param it the WAP_PUSH_DELIVER intent with the data and subscription extras
     * @throws IllegalStateException when the intent has no data extra
     * @throws UncheckedIOException  when the raw push file fails to write
     */
    static void receive(Context cx, Intent it) {
        byte[] raw = it.getByteArrayExtra("data");
        if (raw == null) throw new IllegalStateException("WAP push holds no data extra");
        int sb = it.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        if (sb < 0) {
            int ds = SubscriptionManager.getDefaultSmsSubscriptionId();
            RcsClient.p("mms push subscription " + sb + " is invalid, default SMS subscription " + ds);
            sb = ds;
        }
        String tk = tok();
        File pf = indFile(cx, tk);
        try {
            save(pf, raw);
        } catch (IOException ex) {
            throw new UncheckedIOException("cannot save MMS push " + Sip.hex(raw), ex);
        }
        Mms.Pdu m4;
        try {
            m4 = Mms.ind(raw);
        } catch (IOException | RuntimeException ex) {
            RcsClient.err("mms push decode failed, kept " + pf + " " + Sip.hex(raw), ex);
            return;
        }
        if (m4.ty == Mms.DLV || m4.ty == Mms.RRC || m4.ty == Mms.ROR) {
            RcsClient.p("mms report type=0x" + Integer.toHexString(m4.ty) + " mid=" + m4.mid
                    + " status=0x" + Integer.toHexString(m4.ss) + " to=" + m4.to + " from=" + m4.fr
                    + " date=" + m4.dt + ", no download");
            if (m4.ty == Mms.DLV && m4.ss == 0x81 && m4.mid != null && !m4.mid.isEmpty()) {
                boolean hit = Db.one(cx).mdlv(m4.mid);
                RcsClient.p("mms delivery report m_id " + m4.mid
                        + (hit ? " marked the sent row delivered" : " matched no sent row"));
            }
            MmsPduProvider.drop(pf);
            return;
        }
        if (m4.ty != Mms.NTF) {
            RcsClient.p("mms push type 0x" + Integer.toHexString(m4.ty) + " has no handler, kept " + pf);
            return;
        }
        RcsClient.p("mms notification tid=" + m4.tid + " from=" + m4.fr + " size=" + m4.sz
                + " sub=" + sb + " location=" + m4.cl);
        String loc = m4.cl;
        try {
            if (loc != null && m4.tid != null && loc.endsWith("=")
                    && Tel.smgr(cx, sb).getCarrierConfigValues().getBoolean(SmsManager.MMS_CONFIG_APPEND_TRANSACTION_ID)) {
                loc = loc + m4.tid;
                RcsClient.p("mms carrier sets enabledTransID, location now " + loc);
            }
        } catch (IOException | UnsupportedOperationException ex) {
            RcsClient.err("error reading the MMS carrier config of sub " + sb + ", location stays " + loc, ex);
        }
        if (loc != null) {
            String dp = dups(cx, loc);
            if (!dp.isEmpty()) {
                RcsClient.p("mms WAP push is a dup, rows " + dp + ", location " + loc + ", dropped " + pf);
                MmsPduProvider.drop(pf);
                return;
            }
        }
        PersistableBundle st = new PersistableBundle();
        st.putString(TK, tk);
        st.putInt(SUB, sb);
        st.putInt(TRY, 1);
        st.putLong(T0, System.currentTimeMillis());
        st.putString(LOC, loc);
        st.putString(TID, m4.tid);
        long row = -1L;
        long th = -1L;
        if (m4.fr == null) {
            RcsClient.p("mms notification has no From, download w/o a notification row");
        } else {
            m4.cl = loc;
            m4.sbi = sb;
            if (m4.dt == 0) m4.dt = System.currentTimeMillis() / 1000L;
            try {
                Set<String> pe = peers(cx, m4, sb);
                th = Telephony.Threads.getOrCreateThreadId(cx, pe);
                link(cx, th, pe, sb);
                row = Mms.wr(cx, m4, Telephony.Mms.MESSAGE_BOX_INBOX, 0, pe);
            } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException
                    | android.database.SQLException ex) {
                RcsClient.err("error saving the MMS notification row, no download, kept " + pf, ex);
                return;
            }
            RcsClient.p("mms notification row " + row + " thread " + th);
        }
        st.putLong(ROW, row);
        st.putLong(THR, th);
        dl(cx, st);
    }

    /**
     * Starts an MMS download w/ a mutable result PendingIntent that carries the download state.
     *
     * @param cx app context
     * @param st the download state
     */
    private static void dl(Context cx, PersistableBundle st) {
        String tk = st.getString(TK);
        int sb = st.getInt(SUB);
        File df = MmsPduProvider.dlFile(cx, tk);
        Uri pu = MmsPduProvider.uri(tk);
        boolean gr = false;
        try {
            SmsManager sm = Tel.smgr(cx, sb);
            File dir = df.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("cannot create MMS download directory: " + dir);
            }
            if (df.exists()) {
                RcsClient.p("mms stale download file " + df + " dropped");
                MmsPduProvider.drop(df);
            }
            if (!df.createNewFile()) throw new IOException("MMS download file exists: " + df);
            cx.grantUriPermission("com.android.phone", pu, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            gr = true;
            Intent ri = new Intent(cx, Rx.class)
                    .setAction(ACT)
                    .setData(MmsPduProvider.resultUri(tk))
                    .putExtras(new Bundle(st));
            PendingIntent pi = PendingIntent.getBroadcast(cx, tk.hashCode(), ri,
                    PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            RcsClient.p("mms download try " + st.getInt(TRY) + ", row " + st.getLong(ROW) + ", sub " + sb
                    + ", location " + st.getString(LOC));
            sm.downloadMultimediaMessage(cx, st.getString(LOC), pu, null, pi);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException
                | UnsupportedOperationException ex) {
            if (gr) cx.revokeUriPermission(pu, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            MmsPduProvider.drop(df);
            RcsClient.err("mms download start failed, kept " + indFile(cx, tk), ex);
            fin(cx, st, true, ex.toString());
        }
    }

    /**
     * Handles a download result: stores the message, schedules a retry, or marks the download failed.
     *
     * @param cx app context
     * @param st the download state
     * @param rc the raw result code from SmsManager
     * @param hs the HTTP status from {@code SmsManager.EXTRA_MMS_HTTP_STATUS}, 0 when absent
     * @throws IllegalStateException         when a temporary file stays after deletion / no job id is free
     * @throws android.database.SQLException when a provider write fails
     */
    static void done(Context cx, PersistableBundle st, int rc, int hs) {
        String tk = st.getString(TK);
        long row = st.getLong(ROW, -1L);
        int sb = st.getInt(SUB);
        if (rc != Activity.RESULT_OK) {
            free(cx, tk);
            next(cx, st, rmap(cx, sb, rc, hs), "result code " + rc + ", http status " + hs);
            return;
        }
        Mms.Pdu m4;
        try {
            byte[] pdu;
            try {
                pdu = Files.readAllBytes(MmsPduProvider.dlFile(cx, tk).toPath());
            } finally {
                free(cx, tk);
            }
            if (pdu.length == 0) throw new IOException("MMS download wrote no bytes");
            m4 = Mms.dec(pdu);
            if (m4.ty != Mms.RETR) {
                throw new IOException("download type 0x" + Integer.toHexString(m4.ty) + " is not M-Retrieve.conf");
            }
        } catch (IOException ex) {
            RcsClient.err("mms row " + row + " download holds no usable M-Retrieve.conf", ex);
            next(cx, st, MAN, ex.toString());
            return;
        }
        if (m4.rs != 0) upd(cx, row, "retr_st", m4.rs);
        if (m4.rs != 0 && m4.rs != 0x80) {
            boolean tr = m4.rs >= 0xC0 && m4.rs < 0xE0;
            RcsClient.p("mms row " + row + " failed to retrieve message, retrieveStatus 0x"
                    + Integer.toHexString(m4.rs) + (tr ? ", AUTO_RETRY" : ", NO_RETRY"));
            next(cx, st, tr ? AUTO : NORT, "retr_st 0x" + Integer.toHexString(m4.rs));
            return;
        }
        if (m4.fr == null) {
            next(cx, st, MAN, "M-Retrieve.conf has an invalid From");
            return;
        }
        long th, id;
        try {
            m4.sbi = sb;
            m4.cl = st.getString(LOC);
            if (m4.dt == 0) m4.dt = System.currentTimeMillis() / 1000L;
            Set<String> pe = peers(cx, m4, sb);
            th = Telephony.Threads.getOrCreateThreadId(cx, pe);
            link(cx, th, pe, sb);
            id = Mms.wr(cx, m4, Telephony.Mms.MESSAGE_BOX_INBOX, 0, pe);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException
                | android.database.SQLException ex) {
            // Messages (fork): nothing told the carrier the message arrived yet, so it still has it: download it
            // again (w/ the usual back-off) instead of losing it
            RcsClient.err("mms row " + row + " downloaded but not saved, kept " + indFile(cx, tk), ex);
            next(cx, st, AUTO, "error saving: " + ex);
            return;
        }
        // Messages (fork): the carrier hears "retrieved" only once the message is saved, since it may drop its copy then
        nrsp(cx, st, 0x81);
        try {
            if (row > 0L) {
                int n4 = cx.getContentResolver().delete(
                        ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, row), null, null);
                RcsClient.p("mms row " + id + " stored, notification row " + row + " deleted, " + n4 + " row(s)");
            }
            String bd = body(m4);
            String[] rx = Tgm.smsReaction(bd);
            if (rx != null) {
                try {
                    String tg = Db.one(cx).reactText(th, "n:" + id, m4.fr, rx[0], rx[1], "1".equals(rx[2]),
                            m4.dt * 1000L);
                    RcsClient.p("mms row " + id + " is a reaction " + rx[0] + ("1".equals(rx[2]) ? " removal" : "")
                            + ", target " + (tg.isEmpty() ? "none, row stays visible" : tg));
                } catch (SecurityException | IllegalStateException | android.database.SQLException ex) {
                    RcsClient.err("error applying the reaction of mms row " + id + ", row stays visible", ex);
                }
            }
            Notify.message(cx, th, m4.fr, bd, m4.dt * 1000L, "n:" + id);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException
                | android.database.SQLException ex) {
            // Messages (fork): the message itself is saved, so this is no failed download
            RcsClient.err("mms row " + id + " is saved, but a step after that failed", ex);
        }
        MmsPduProvider.drop(indFile(cx, tk));
    }

    /**
     * Maps a failed download result to a retry kind, w/ Bugle's rules.
     *
     * @param cx app context
     * @param sb the subscription id of the download
     * @param rc the raw result code from SmsManager
     * @param hs the HTTP status, 0 when absent
     * @return {@code AUTO}, {@code MAN}, or {@code NORT}
     */
    private static int rmap(Context cx, int sb, int rc, int hs) {
        if (rc == SmsManager.MMS_ERROR_HTTP_FAILURE) {
            if (hs == 404) {
                RcsClient.p("mms download got http 404, NO_RETRY");
                return NORT;
            }
            RcsClient.p("Platform returned HTTP failure, returning message send status AUTO_RETRY, httpStatusCode " + hs);
            return AUTO;
        }
        if (rc == SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS) {
            int ss = svc(cx, sb);
            if (ss != ServiceState.STATE_OUT_OF_SERVICE && ss != ServiceState.STATE_EMERGENCY_ONLY
                    && ss != ServiceState.STATE_POWER_OFF) {
                RcsClient.p("mms download result " + rc + " w/ service state " + ss + ", MANUAL_RETRY");
                return MAN;
            }
        }
        if (rc == SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS || rc == SmsManager.MMS_ERROR_IO_ERROR) {
            RcsClient.p("Platform returned transient error, returning message send status AUTO_RETRY, resultCode " + rc);
            return AUTO;
        }
        if (rc == 13 || rc == SmsManager.RESULT_RIL_NETWORK_ERR) {
            RcsClient.p("mms download result " + rc + ", AUTO_RETRY");
            return AUTO;
        }
        RcsClient.p("mms download result " + rc + ", MANUAL_RETRY");
        return MAN;
    }

    /**
     * Reads the service state of a SIM.
     *
     * @param cx app context
     * @param sb the subscription id
     * @return the {@code ServiceState} state, -1 when unknown / refused
     */
    private static int svc(Context cx, int sb) {
        TelephonyManager tm = cx.getSystemService(TelephonyManager.class).createForSubscriptionId(sb);
        ServiceState ss;
        try {
            ss = Build.VERSION.SDK_INT >= 33
                    ? tm.getServiceState(TelephonyManager.INCLUDE_LOCATION_DATA_NONE) : tm.getServiceState();
        } catch (SecurityException | UnsupportedOperationException ex) {
            RcsClient.err("error reading the service state of sub " + sb, ex);
            return -1;
        }
        int v = ss == null ? -1 : ss.getState();
        RcsClient.p("mms sub " + sb + " service state " + v);
        return v;
    }

    /**
     * Schedules a retry for an AUTO_RETRY result inside the 20 min window, else marks the download failed.
     *
     * @param cx  app context
     * @param st  the download state, its try count goes up on a retry
     * @param r   the retry kind: {@code AUTO}, {@code MAN}, or {@code NORT}
     * @param why the raw failure text
     * @throws IllegalStateException when no MMS job id is free
     */
    private static void next(Context cx, PersistableBundle st, int r, String why) {
        long row = st.getLong(ROW, -1L);
        int n4 = st.getInt(TRY, 1);
        long age = System.currentTimeMillis() - st.getLong(T0);
        if (r == AUTO && age < WIN) {
            long dly = Math.min(5000L << (n4 - 1), BMAX);
            st.putInt(TRY, n4 + 1);
            JobScheduler js = cx.getSystemService(JobScheduler.class);
            int id = jid(js, st.getString(TK));
            int r4 = js.schedule(new JobInfo.Builder(id, new ComponentName(cx, Job.class))
                    .setMinimumLatency(dly)
                    .setPersisted(true)
                    .setExtras(st)
                    .build());
            if (r4 == JobScheduler.RESULT_SUCCESS) {
                RcsClient.p("mms row " + row + " try " + n4 + " failed (" + why + "), AUTO_RETRY in " + dly
                        + " ms, job " + id);
                return;
            }
            why = why + ", error scheduling job " + id + ": RESULT_FAILURE";
        } else if (r == AUTO) {
            RcsClient.p("mms row " + row + " retry window passed after " + age + " ms, " + n4 + " tries");
        }
        fin(cx, st, r != NORT, why);
    }

    /**
     * Picks the retry job id for a download token.
     *
     * @param js the job scheduler
     * @param tk the download token
     * @return a free job id / the id of the pending job for the same token
     * @throws IllegalStateException when every MMS job id is taken
     */
    private static int jid(JobScheduler js, String tk) {
        for (int n4 = 0; n4 < 0x10000; n4++) {
            int id = JOBM + ((tk.hashCode() + n4) & 0xFFFF);
            JobInfo ji = js.getPendingJob(id);
            if (ji == null || tk.equals(ji.getExtras().getString(TK))) return id;
        }
        throw new IllegalStateException("error picking an MMS job id: all 65536 are taken");
    }

    /**
     * Marks a download failed for good: the notification row gets st 0x87 and the thread gets the raw error.
     *
     * @param cx  app context
     * @param st  the download state
     * @param dfr true to send a deferred M-NotifyResp.ind
     * @param why the raw failure text
     * @throws android.database.SQLException when the row update fails
     */
    private static void fin(Context cx, PersistableBundle st, boolean dfr, String why) {
        long row = st.getLong(ROW, -1L);
        long th = st.getLong(THR, -1L);
        RcsClient.p("mms row " + row + " download failed: " + why + (dfr ? ", deferred" : ""));
        upd(cx, row, "st", 0x87);
        if (th > 0L) Notify.failed(cx, th, "error downloading MMS: " + why);
        if (dfr) {
            RcsClient.p("Auto-download of message failed; sending DEFERRED NotifyRespInd.");
            nrsp(cx, st, 0x83);
        }
    }

    /**
     * Sends an M-NotifyResp.ind for a download.
     *
     * @param cx app context
     * @param st the download state
     * @param ss the X-Mms-Status octet: 0x81 (retrieved) / 0x83 (deferred)
     */
    private static void nrsp(Context cx, PersistableBundle st, int ss) {
        String loc = st.getString(LOC);
        String tid = st.getString(TID);
        if (loc == null) {
            RcsClient.p("Can't send NotifyResp; contentLocation is null");
            return;
        }
        if (tid == null) {
            RcsClient.p("Can't send NotifyResp; transaction id is null");
            return;
        }
        int sb = st.getInt(SUB);
        String tk = tok();
        File pf = MmsPduProvider.file(cx, tk);
        Uri pu = MmsPduProvider.uri(tk);
        boolean gr = false;
        try {
            SmsManager sm = Tel.smgr(cx, sb);
            String url = sm.getCarrierConfigValues().getBoolean(SmsManager.MMS_CONFIG_NOTIFY_WAP_MMSC_ENABLED)
                    ? loc : null;
            save(pf, Mms.nri(tid, ss));
            cx.grantUriPermission("com.android.phone", pu, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            gr = true;
            Intent ri = new Intent(cx, MmsPduProvider.Rx.class)
                    .setAction(MmsPduProvider.ACT)
                    .setData(MmsPduProvider.resultUri(tk));
            PendingIntent pi = PendingIntent.getBroadcast(cx, tk.hashCode(), ri,
                    PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            RcsClient.p("Sending M-NotifyResp.ind for received MMS. status: 0X" + Integer.toHexString(ss)
                    + ", row " + st.getLong(ROW) + ", url " + url);
            sm.sendMultimediaMessage(cx, pu, url, null, pi);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException
                | UnsupportedOperationException ex) {
            if (gr) cx.revokeUriPermission(pu, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            MmsPduProvider.drop(pf);
            RcsClient.err("error sending M-NotifyResp.ind, status 0x" + Integer.toHexString(ss), ex);
        }
    }

    /**
     * Writes an int column on an MMS row, a row id of 0 or less skips the write.
     *
     * @param cx  app context
     * @param row the MMS row id
     * @param col the column name
     * @param v   the value
     * @throws android.database.SQLException when the provider update fails
     */
    private static void upd(Context cx, long row, String col, int v) {
        if (row <= 0L) return;
        ContentValues cv = new ContentValues();
        cv.put(col, v);
        int n4 = cx.getContentResolver().update(ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, row),
                cv, null, null);
        RcsClient.p("mms row " + row + " " + col + " 0x" + Integer.toHexString(v) + ", " + n4 + " row(s)");
    }

    /**
     * Finds MMS rows from the last week that already carry a content location (a repeat WAP push).
     *
     * @param cx  app context
     * @param loc the content location
     * @return up to 32 matching row ids joined w/ commas, empty when none match / the query fails
     */
    private static String dups(Context cx, String loc) {
        long nw = System.currentTimeMillis() / 1000L;
        StringBuilder ids = new StringBuilder();
        try (Cursor c4 = cx.getContentResolver().query(Telephony.Mms.CONTENT_URI, new String[]{"_id"},
                "((m_type<>?) OR (exp>?)) AND (date>?) AND (date<?) AND (ct_l=?)",
                new String[]{"130", Long.toString(nw), Long.toString(nw - 604800L), Long.toString(nw + 604800L), loc},
                null)) {
            for (int n4 = 0; c4 != null && n4 < 32 && c4.moveToNext(); n4++) {
                if (ids.length() > 0) ids.append(',');
                ids.append(c4.getLong(0));
            }
        } catch (android.database.sqlite.SQLiteException | IllegalArgumentException ex) {
            RcsClient.err("error querying MMS rows for location " + loc + ", push counts as new", ex);
        }
        return ids.toString();
    }

    /**
     * Checks that an MMS row is still in the provider.
     *
     * @param cx  app context
     * @param row the MMS row id
     * @return true when the row is there
     */
    private static boolean live(Context cx, long row) {
        try (Cursor c4 = cx.getContentResolver().query(ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, row),
                new String[]{"_id"}, null, null, null)) {
            return c4 != null && c4.moveToFirst();
        }
    }

    /**
     * Drops the write grant and the download PDU file of a token.
     *
     * @param cx app context
     * @param tk the download token
     * @throws IllegalStateException when the file stays after deletion
     */
    private static void free(Context cx, String tk) {
        cx.revokeUriPermission(MmsPduProvider.uri(tk), Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        MmsPduProvider.drop(MmsPduProvider.dlFile(cx, tk));
    }

    /**
     * Links a Telephony thread to its SIM and its address / group flag in the app db.
     *
     * @param cx app context
     * @param th the Telephony thread id
     * @param pe the thread recipients
     * @param sb the subscription id / a negative value for none
     */
    private static void link(Context cx, long th, Set<String> pe, int sb) {
        Db db = new Db(cx);
        try {
            if (sb >= 0) db.ssb(th, sb);
            if (pe.size() > 1) {
                db.sv("gp:" + th, "1");
            } else {
                db.sv("ad:" + th, pe.iterator().next());
            }
        } finally {
            db.close();
        }
    }

    /**
     * Builds the thread recipients like Mms.wr does: From, To, and Cc, minus this line's number.
     *
     * @param cx app context
     * @param m4 the decoded message with a From address
     * @param sb the subscription id / a negative value for none
     * @return the recipients in PDU order, never empty (From stays when the filter removes all)
     */
    static Set<String> peers(Context cx, Mms.Pdu m4, int sb) {
        String me = sb >= 0 ? new Tel(cx, sb).msis : "";
        if (me.isEmpty()) RcsClient.p("mms own number unknown, sub " + sb + ", thread keeps every address");
        Set<String> all = new LinkedHashSet<>();
        all.add(m4.fr);
        all.addAll(m4.to);
        all.addAll(m4.cc);
        Set<String> pe = new LinkedHashSet<>();
        for (String a4 : all) {
            if (me.isEmpty() || !PhoneNumberUtils.compare(cx, a4, me)) pe.add(a4);
        }
        if (pe.isEmpty()) pe.add(m4.fr);
        return pe;
    }

    /**
     * Builds the notification text: the text/plain parts, or the label of the first non-text non-SMIL part (Photo, Video, Audio, File).
     *
     * @param m4 the decoded message
     * @return the text / one of the four labels
     * @throws IOException when a text part has a charset with no mapping
     */
    static String body(Mms.Pdu m4) throws IOException {
        StringBuilder sb = new StringBuilder();
        String fm = null;
        for (Mms.Pt q4 : m4.ps) {
            String ct = q4.ct == null ? "" : q4.ct.toLowerCase(Locale.ROOT);
            if ("text/plain".equals(ct)) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(new String(q4.d, Mms.chs(q4.cs)));
            } else if (fm == null && !ct.startsWith("text/") && !"application/smil".equals(ct)) {
                fm = ct;
            }
        }
        if (sb.length() > 0) return sb.toString();
        if (fm == null) return "File";
        if (fm.startsWith("image/")) return "Photo";
        if (fm.startsWith("video/")) return "Video";
        if (fm.startsWith("audio/")) return "Audio";
        return "File";
    }

    /**
     * Returns the file that keeps the raw push for a token.
     *
     * @param cx app context
     * @param tk the 256-bit lowercase hexadecimal token
     * @return a file below the app files directory
     */
    static File indFile(Context cx, String tk) {
        return new File(new File(cx.getFilesDir(), "mmsin"), tk + ".ind");
    }

    /**
     * Writes bytes to a new file and syncs it.
     *
     * @param pf the target file, its directory gets created when absent
     * @param b  the bytes to write
     * @throws IOException when the directory / the write fails
     */
    private static void save(File pf, byte[] b) throws IOException {
        File dir = pf.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create MMS push directory: " + dir);
        try (FileOutputStream os = new FileOutputStream(pf)) {
            os.write(b);
            os.getFD().sync();
        }
    }

    /**
     * Creates a random 256-bit URI token.
     *
     * @return the lowercase hexadecimal token
     */
    private static String tok() {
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

    /**
     * Copies the download state out of the result intent extras.
     *
     * @param b  the result intent extras
     * @param tk the token from the result URI
     * @return the download state
     */
    private static PersistableBundle pst(Bundle b, String tk) {
        PersistableBundle st = new PersistableBundle();
        st.putString(TK, tk);
        st.putInt(SUB, b.getInt(SUB, SubscriptionManager.INVALID_SUBSCRIPTION_ID));
        st.putLong(ROW, b.getLong(ROW, -1L));
        st.putLong(THR, b.getLong(THR, -1L));
        st.putInt(TRY, b.getInt(TRY, 1));
        st.putLong(T0, b.getLong(T0));
        st.putString(LOC, b.getString(LOC));
        st.putString(TID, b.getString(TID));
        return st;
    }

    /** Receives the download result tied to a mutable, explicit PendingIntent. */
    public static final class Rx extends BroadcastReceiver {
        /**
         * Reads the token, the result code, and the download state, then handles the result on a worker thread.
         *
         * @param cx receiver context
         * @param in the result intent, with the jjmms result URI as data and the download state extras
         * @throws IllegalArgumentException when the data URI isn't a valid result URI
         */
        @Override
        public void onReceive(Context cx, Intent in) {
            if (!ACT.equals(in.getAction())) {
                RcsClient.p("mms download result with action " + in.getAction() + " ignored");
                return;
            }
            String tk = MmsPduProvider.token(in.getData(), MmsPduProvider.SCHEME);
            int rc = getResultCode();
            int hs = in.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0);
            PersistableBundle st = pst(in.getExtras(), tk);
            Context ac = cx.getApplicationContext();
            PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    done(ac, st, rc, hs);
                } catch (RuntimeException ex) {
                    RcsClient.err("mms store failed, result code " + rc + ", kept " + indFile(ac, tk), ex);
                } finally {
                    pr.finish();
                }
            }, "mmsin").start();
        }
    }

    /** Retries an MMS download. */
    public static final class Job extends JobService {
        /**
         * Starts the download again on {@code Chat.WORK}, unless the notification row is gone.
         *
         * @param pr the job parameters, w/ the download state in the extras
         * @return true when a download starts, false when the row is gone
         */
        @Override
        public boolean onStartJob(JobParameters pr) {
            Context ap = getApplicationContext();
            PersistableBundle st = pr.getExtras();
            long row = st.getLong(ROW, -1L);
            if (row > 0L && !live(ap, row)) {
                RcsClient.p("mms retry for row " + row + " dropped, the row is gone");
                return false;
            }
            Chat.WORK.execute(() -> {
                try {
                    dl(ap, st);
                } catch (IllegalStateException | IllegalArgumentException | SecurityException
                        | android.database.SQLException ex) {
                    RcsClient.err("error retrying the MMS download of row " + row, ex);
                } finally {
                    jobFinished(pr, false);
                }
            });
            return true;
        }

        /**
         * Lets a stopped job end, the download result decides what comes next.
         *
         * @param pr the job parameters
         * @return false, so the scheduler doesn't run the job again
         */
        @Override
        public boolean onStopJob(JobParameters pr) {
            return false;
        }
    }
}
