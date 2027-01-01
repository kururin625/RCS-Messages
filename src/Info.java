// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.AppOpsManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PersistableBundle;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.system.ErrnoException;
import android.system.Os;
import android.telephony.TelephonyManager;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds the Advanced info text and the debug dump zip. */
final class Info {
    static final long CAP = 32L << 20;
    static final Ring LOG = new Ring();
    static final Ring DG = new Ring();
    static volatile String ERR;

    /** Not instantiable. */
    private Info() {}

    /**
     * Opens and reserves the app log and the dg log.
     * @param cx any context
     */
    static void open(Context cx) {
        File fd = cx.getApplicationContext().getFilesDir();
        // Messages (fork): older versions wrote whole request and answer bodies (codes, tokens, carrier settings)
        // into the log; the main process clears that old log once
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        if (!sp.getBoolean("logwipe1", false) && cx.getPackageName().equals(android.app.Application.getProcessName())) {
            if (new File(fd, "app.log").delete()) android.util.Log.i("Messages", "old app log cleared");
            sp.edit().putBoolean("logwipe1", true).apply();
        }
        LOG.open(new File(fd, "app.log"));
        DG.open(new File(new File(fd, "dg"), "dg.log"));
    }

    /**
     * Writes a line to the dg log.
     * @param s the text
     */
    static void dg(String s) {
        DG.put(s);
    }

    /** A ring log file with a fixed size, shared by every process of the app. */
    static final class Ring {
        private static final int HDR = 8;
        private File f;
        private RandomAccessFile rf;

        /**
         * Opens the file and reserves {@code CAP} bytes for it.
         * @param f4 the log file
         */
        synchronized void open(File f4) {
            f = f4;
            try {
                File d4 = f4.getParentFile();
                if (!d4.isDirectory() && !d4.mkdirs()) throw new IOException("error creating " + d4);
                RandomAccessFile r4 = new RandomAccessFile(f4, "rw");
                if (r4.length() < CAP) Os.posix_fallocate(r4.getFD(), 0, CAP);
                rf = r4;
            } catch (IOException | ErrnoException e4) {
                ERR = "error reserving " + f4.getName() + ": " + e4;
            }
        }

        /**
         * Writes a line w/ the time and the pid at the ring position.
         * @param s the text
         */
        synchronized void put(String s) {
            if (rf == null) return;
            byte[] b4 = (Instant.now() + " " + android.os.Process.myPid() + " " + s + "\n").getBytes(StandardCharsets.UTF_8);
            try (FileLock lk = rf.getChannel().lock()) {
                rf.seek(0);
                long ps = rf.readLong();
                if (ps < HDR || ps >= CAP) ps = HDR;
                int o = 0;
                while (o < b4.length) {
                    int n = (int) Math.min(b4.length - o, CAP - ps);
                    rf.seek(ps);
                    rf.write(b4, o, n);
                    o += n;
                    ps += n;
                    if (ps >= CAP) ps = HDR;
                }
                rf.seek(0);
                rf.writeLong(ps);
            } catch (IOException e4) {
                ERR = "error writing " + f.getName() + ": " + e4;
            }
        }

        /**
         * Copies the log, oldest line first, into a stream.
         * @param os the stream
         * @throws IOException when the log isn't open / a read or the write fails
         */
        synchronized void copy(OutputStream os) throws IOException {
            if (rf == null) throw new IOException("log " + (f == null ? "" : f.getName()) + " isn't open: " + ERR);
            try (FileLock lk = rf.getChannel().lock()) {
                rf.seek(0);
                long ps = rf.readLong();
                if (ps < HDR || ps >= CAP) ps = HDR;
                span(os, ps, CAP);
                span(os, HDR, ps);
            }
        }

        /**
         * Copies a byte range from the log, minus the unwritten zero bytes.
         * @param os the stream
         * @param a  the start
         * @param z  the end
         * @throws IOException when a read or the write fails
         */
        private void span(OutputStream os, long a, long z) throws IOException {
            byte[] b4 = new byte[1 << 16];
            rf.seek(a);
            long left = z - a;
            while (left > 0) {
                int n = rf.read(b4, 0, (int) Math.min(b4.length, left));
                if (n < 0) throw new IOException("log ended early");
                left -= n;
                int w = 0;
                for (int k = 0; k < n; k++) if (b4[k] != 0) b4[w++] = b4[k];
                os.write(b4, 0, w);
            }
        }
    }

    /**
     * Builds the raw info lines for the app and every active SIM.
     * @param cx any context
     * @return the info text
     * @throws IllegalStateException when the platform carries no telephony service
     */
    static String text(Context cx) {
        Context ap = cx.getApplicationContext();
        SharedPreferences sp = ap.getSharedPreferences(Cid.PRF, 0);
        StringBuilder sb = new StringBuilder();
        sb.append("app ").append(ver(ap)).append('\n');
        sb.append("android ").append(Build.VERSION.RELEASE).append(" sdk ").append(Build.VERSION.SDK_INT)
                .append(' ').append(Build.FINGERPRINT).append('\n');
        sb.append("time ").append(System.currentTimeMillis() / 1000L).append('\n');
        if (ERR != null) sb.append("log ").append(ERR).append('\n');
        sb.append("sms role ").append(ap.getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_SMS)).append('\n');
        sb.append("rcs off ").append(RcsKeep.off(ap)).append('\n');
        sb.append("icc appop ").append(RcsKeep.icc(ap)).append('\n');
        sb.append("dcl memory ").append(Dcl.memoryAllowed(ap)).append(", storage ").append(Dcl.storageAllowed(ap)).append('\n');
        sb.append("default sms sub ").append(SubscriptionManager.getDefaultSmsSubscriptionId())
                .append(", app sub ").append(Tel.dsub(ap)).append('\n');
        List<SubscriptionInfo> ls = ap.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        if (ls == null || ls.isEmpty()) {
            sb.append("\nno active SIM\n");
            return sb.toString();
        }
        TelephonyManager tm0 = ap.getSystemService(TelephonyManager.class);
        for (SubscriptionInfo si : ls) {
            int sub = si.getSubscriptionId();
            TelephonyManager tm = tm0.createForSubscriptionId(sub);
            Tel t4 = RcsClient.tsb(ap, sub);
            String ms = t4.msis;
            sb.append("\nsim slot ").append(si.getSimSlotIndex()).append(" sub ").append(sub).append('\n');
            sb.append("  msisdn ").append(ms.isEmpty() ? "unknown" : ms).append('\n');
            sb.append("  sim plmn ").append(tm.getSimOperator()).append('\n');
            sb.append("  network plmn ").append(tm.getNetworkOperator()).append('\n');
            sb.append("  sim state ").append(tm.getSimState()).append(", carrier id ").append(tm.getSimCarrierId()).append('\n');
            sb.append("  status ").append(RcsKeep.status(ap, sub)).append('\n');
            if (ms.isEmpty()) continue;
            for (Map.Entry<String, ?> e4 : new TreeMap<>(sp.getAll()).entrySet()) {
                if (e4.getKey().contains(ms)) {
                    sb.append("  ").append(e4.getKey()).append(' ').append(e4.getValue()).append('\n');
                }
            }
        }
        return sb.toString();
    }

    /**
     * Writes the debug dump zip: info, prefs, perms, the carrier config, logcat, the app and dg logs, wire and dg dumps, and the app databases.
     * Tokens and keys go in raw.
     * @param cx  any context
     * @param os  the stream the zip goes to, which this closes
     * @param inf the info text
     * @throws IOException when a write / the logcat read fails
     */
    static void dump(Context cx, OutputStream os, String inf) throws IOException {
        Context ap = cx.getApplicationContext();
        try (ZipOutputStream zo = new ZipOutputStream(os)) {
            // Messages (fork): everything goes through the log redaction; no databases, prefs files,
            // DroidGuard files or dumps, since those hold messages, tokens and private keys
            put(zo, "README.txt", "Messages bug report. Message text, phone numbers, tokens and keys are removed "
                    + "as well as the app can. It holds no message database and no keys. Read it before you share it.\n");
            put(zo, "info.txt", LogShare.redact(inf));
            put(zo, "perms.txt", perms(ap));
            StringBuilder pb = new StringBuilder();
            for (Map.Entry<String, ?> e4 : new TreeMap<>(ap.getSharedPreferences(Cid.PRF, 0).getAll()).entrySet()) {
                Object v = e4.getValue();
                boolean ok = v instanceof Boolean || (v instanceof Integer || v instanceof Long) && String.valueOf(v).length() < 6;
                pb.append(e4.getKey()).append(' ').append(ok ? String.valueOf(v)
                        : "[" + (v == null ? 0 : String.valueOf(v).length()) + " chars removed]").append('\n');
            }
            put(zo, "prefs.txt", LogShare.redact(pb.toString()));
            Process pr = new ProcessBuilder("logcat", "-d", "-v", "threadtime").redirectErrorStream(true).start();
            java.io.ByteArrayOutputStream lc = new java.io.ByteArrayOutputStream();
            try (InputStream in = pr.getInputStream()) {
                byte[] buf = new byte[8192]; // Messages (fork): InputStream.transferTo is Android 13+
                for (int n; (n = in.read(buf)) > 0; ) lc.write(buf, 0, n);
            }
            put(zo, "logcat.txt", LogShare.redact(lc.toString("UTF-8")));
            put(zo, "app.log", LogShare.redact(LogShare.text(LOG)));
            put(zo, "dg/dg.log", LogShare.redact(LogShare.text(DG)));
            put(zo, "carrier.txt", LogShare.redact(carr(ap)));
        }
    }

    /**
     * Lists the carrier config and the IMS state of every active SIM.
     * @param ap the app context
     * @return the carrier lines, or the raw error per SIM when a read fails
     */
    static String carr(Context ap) {
        StringBuilder sb = new StringBuilder();
        List<SubscriptionInfo> ls = ap.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        if (ls == null) return "no active SIM\n";
        CarrierConfigManager cc = ap.getSystemService(CarrierConfigManager.class);
        TelephonyManager tm0 = ap.getSystemService(TelephonyManager.class);
        for (SubscriptionInfo si : ls) {
            int sub = si.getSubscriptionId();
            sb.append("sub ").append(sub).append(" carrier ").append(si.getCarrierName()).append('\n');
            try {
                TelephonyManager tm = tm0.createForSubscriptionId(sub);
                sb.append("  carrier id ").append(tm.getSimCarrierId()).append(' ').append(tm.getSimCarrierIdName())
                        .append(", specific ").append(tm.getSimSpecificCarrierId()).append('\n');
                sb.append("  gid1 ").append(tm.getGroupIdLevel1()).append(", data network ").append(tm.getDataNetworkType()).append('\n');
            } catch (RuntimeException e4) {
                sb.append("  error reading telephony: ").append(e4).append('\n');
            }
            try {
                PersistableBundle pb = cc.getConfigForSubId(sub);
                bnd(sb, "  ", pb);
            } catch (RuntimeException e4) {
                sb.append("  error reading the carrier config: ").append(e4).append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Writes every key of a bundle, sorted, w/ arrays and nested bundles spelled out.
     * @param sb the text
     * @param in the indent
     * @param pb the bundle, or null
     */
    @SuppressWarnings("deprecation")
    private static void bnd(StringBuilder sb, String in, PersistableBundle pb) {
        if (pb == null) {
            sb.append(in).append("null\n");
            return;
        }
        for (String k4 : new java.util.TreeSet<>(pb.keySet())) {
            Object v4 = pb.get(k4);
            sb.append(in).append(k4).append(' ');
            if (v4 instanceof PersistableBundle) {
                sb.append('\n');
                bnd(sb, in + "  ", (PersistableBundle) v4);
                continue;
            }
            if (v4 instanceof int[]) sb.append(Arrays.toString((int[]) v4));
            else if (v4 instanceof long[]) sb.append(Arrays.toString((long[]) v4));
            else if (v4 instanceof double[]) sb.append(Arrays.toString((double[]) v4));
            else if (v4 instanceof boolean[]) sb.append(Arrays.toString((boolean[]) v4));
            else if (v4 instanceof Object[]) sb.append(Arrays.toString((Object[]) v4));
            else sb.append(v4);
            sb.append('\n');
        }
    }

    /**
     * Lists every requested perm with its grant state, and the appop behind it.
     * @param cx the app context
     * @return the perm lines
     */
    static String perms(Context cx) {
        StringBuilder sb = new StringBuilder();
        PackageInfo pi;
        try {
            pi = cx.getPackageManager().getPackageInfo(cx.getPackageName(), PackageManager.GET_PERMISSIONS);
        } catch (PackageManager.NameNotFoundException e4) {
            return "error reading the package: " + e4;
        }
        AppOpsManager ao = cx.getSystemService(AppOpsManager.class);
        int uid = android.os.Process.myUid();
        if (pi.requestedPermissions != null) {
            for (int k = 0; k < pi.requestedPermissions.length; k++) {
                String pm = pi.requestedPermissions[k];
                boolean gr = (pi.requestedPermissionsFlags[k] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                sb.append(gr ? "granted " : "missing ").append(pm);
                String op = AppOpsManager.permissionToOp(pm);
                if (op != null) sb.append(" op ").append(op).append(' ').append(ao.unsafeCheckOpNoThrow(op, uid, cx.getPackageName()));
                sb.append('\n');
            }
        }
        sb.append("op android:use_icc_auth_with_device_identifier ").append(RcsKeep.iccMode(cx)).append('\n');
        return sb.toString();
    }

    /**
     * Writes a text entry into the zip.
     * @param zo the zip
     * @param nm the entry name
     * @param s  the text
     * @throws IOException when the write fails
     */
    private static void put(ZipOutputStream zo, String nm, String s) throws IOException {
        zo.putNextEntry(new ZipEntry(nm));
        zo.write(s.getBytes(StandardCharsets.UTF_8));
        zo.closeEntry();
    }

    /**
     * Reads the app version.
     * @param cx the app context
     * @return the version name and code
     */
    static String ver(Context cx) {
        try {
            PackageInfo pi = cx.getPackageManager().getPackageInfo(cx.getPackageName(), 0);
            return pi.versionName + " (" + pi.getLongVersionCode() + ")";
        } catch (PackageManager.NameNotFoundException e4) {
            return "error reading the version: " + e4;
        }
    }
}
