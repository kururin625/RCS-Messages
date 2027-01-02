// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.PersistableBundle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Scheduled sends, w/ an exact alarm per item.
 */
final class Later {
    static final String FIRE = "app.kururin.messages.action.LATER";
    static final int JOBL = 0x4c410000;
    static final int JOBS = 100000;
    static final String ASNT = "Already sent as row ";
    private static final String[] OK = {"MLS sent: ", "sms handed to the radio, ", "MMS queued:",
            "rcs grpc-status 0,", "etouffee grpc-status 0,", "mls grpc-status 0,", ASNT};

    /**
     * Not instantiable.
     */
    private Later() {
    }

    /** One scheduled message. */
    static final class Item {
        final long id;
        final long thread;
        final long when;
        final String text;
        final String uri;

        /**
         * Reads one stored item.
         * @param id  the item id
         * @param raw the stored value: thread, time, uri and text, one per line
         */
        Item(long id, String raw) {
            String[] pt = raw.split("\n", 4);
            this.id = id;
            this.thread = Long.parseLong(pt[0]);
            this.when = Long.parseLong(pt[1]);
            this.uri = pt[2].isEmpty() ? null : pt[2];
            this.text = pt[3];
        }
    }

    /**
     * Opens the item store.
     * @param cx any context
     * @return the "later" preferences
     */
    private static SharedPreferences prefs(Context cx) {
        return cx.getSharedPreferences("later", Context.MODE_PRIVATE);
    }

    /**
     * Tells if a send result means success.
     * @param res the raw result of a send
     * @return true when the result starts with a success prefix
     */
    static boolean sent(String res) {
        if (res == null) return false;
        for (String ok : OK) if (res.startsWith(ok)) return true;
        return false;
    }

    /**
     * Tells if a send result means the message went out / waits in a retry entry of its row.
     * @param res the raw result of a send
     * @return true when the item can go, since its row carries the rest
     */
    static boolean held(String res) {
        return sent(res) || res != null && res.startsWith(RcsAuto.RTRY);
    }

    /**
     * Gets the wire id of an item, and saves a fresh one on the first call.
     * @param cx any context
     * @param id the item id
     * @return the wire id
     * @throws IllegalStateException when the wire id doesn't save
     */
    static String wid(Context cx, long id) {
        SharedPreferences sp = prefs(cx);
        String wi = sp.getString("w" + id, null);
        if (wi != null) return wi;
        wi = RcsMls.mxid(java.util.UUID.randomUUID());
        if (!sp.edit().putString("w" + id, wi).commit()) {
            throw new IllegalStateException("error saving the wire id of scheduled message " + id + ": commit failed");
        }
        RcsClient.p("later: item " + id + " gets wire id " + wi);
        return wi;
    }

    /**
     * Stores one item and arms its alarm.
     * @param cx     any context
     * @param thread the thread id
     * @param when   the send time, epoch ms
     * @param text   the text
     * @param uri    the attachment uri, or null
     * @return the item id
     * @throws SecurityException     when the app may not set exact alarms
     * @throws IllegalStateException when the item does not save
     */
    static long add(Context cx, long thread, long when, String text, String uri) {
        SharedPreferences sp = prefs(cx);
        long id = Math.max(System.currentTimeMillis(), sp.getLong("next", 0));
        arm(cx, id, when);
        boolean ok = sp.edit().putLong("next", id + 1)
                .putString("i" + id, thread + "\n" + when + "\n" + (uri == null ? "" : uri) + "\n" + text).commit();
        if (!ok) throw new IllegalStateException("error saving scheduled message " + id + ": commit failed");
        return id;
    }

    /**
     * Reads one item.
     * @param cx any context
     * @param id the item id
     * @return the item, or null when it was sent or deleted
     */
    static Item item(Context cx, long id) {
        String raw = prefs(cx).getString("i" + id, null);
        return raw == null ? null : new Item(id, raw);
    }

    /**
     * Lists the items of one thread, the first to send first.
     * @param cx     any context
     * @param thread the thread id, or -1 for all threads
     * @return the items
     */
    static List<Item> items(Context cx, long thread) {
        List<Item> ls = new ArrayList<>();
        for (Map.Entry<String, ?> en : prefs(cx).getAll().entrySet()) {
            if (!en.getKey().startsWith("i")) continue;
            Item it = new Item(Long.parseLong(en.getKey().substring(1)), (String) en.getValue());
            if (thread == -1 || it.thread == thread) ls.add(it); // Messages (fork): chats made here have a negative id too
        }
        ls.sort((a, b) -> Long.compare(a.when, b.when));
        return ls;
    }

    /**
     * Deletes one item and its alarm.
     * @param cx any context
     * @param id the item id
     * @throws IllegalStateException when the delete doesn't save
     */
    static void cancel(Context cx, long id) {
        cx.getSystemService(AlarmManager.class).cancel(pending(cx, id));
        SENDING.remove(id);
        if (!prefs(cx).edit().remove("i" + id).remove("f" + id).remove("w" + id).commit()) {
            throw new IllegalStateException("error deleting scheduled message " + id + ": commit failed");
        }
    }

    /**
     * Marks an item as sending, so its alarm skips it.
     * @param cx any context
     * @param id the item id
     * @return false when a send for the item already runs
     * @throws IllegalStateException when the mark doesn't save
     */
    static boolean take(Context cx, long id) {
        SharedPreferences sp = prefs(cx);
        if (sp.contains("f" + id)) return false;
        if (!sp.edit().putBoolean("f" + id, true).commit()) {
            throw new IllegalStateException("error saving the send state of scheduled message " + id + ": commit failed");
        }
        SENDING.add(id); // Messages (fork): see clearStale
        return true;
    }

    /** Messages (fork): the items this process is sending right now (from a job, or from Send now in the chat). */
    static final java.util.Set<Long> SENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Messages (fork): clears the sending mark of items whose send job is gone, e.g. after a force stop killed the
     * app mid-send (Android drops the app's jobs then). Before, such an item stayed marked and never went out until
     * a reboot. An item w/ a job still waiting or running keeps its mark, so nothing is sent twice.
     * @param ap the app context
     */
    private static void clearStale(Context ap) {
        java.util.Set<Long> queued = new java.util.HashSet<>();
        for (JobInfo ji : ap.getSystemService(JobScheduler.class).getAllPendingJobs()) {
            if (ji.getId() >= JOBL && ji.getId() < JOBL + JOBS) queued.add(ji.getExtras().getLong("id", -1L));
        }
        SharedPreferences sp = prefs(ap);
        SharedPreferences.Editor ed = sp.edit();
        for (String k4 : sp.getAll().keySet()) {
            if (!k4.startsWith("f")) continue;
            long id;
            try {
                id = Long.parseLong(k4.substring(1));
            } catch (NumberFormatException ex) {
                continue;
            }
            if (queued.contains(id) || SENDING.contains(id)) continue;
            RcsClient.p("later: item " + id + " was marked as sending but has no send job, it goes out again");
            ed.remove(k4);
        }
        ed.apply();
    }

    /**
     * Clears the sending mark of an item.
     * @param cx any context
     * @param id the item id
     */
    static void free(Context cx, long id) {
        SENDING.remove(id);
        prefs(cx).edit().remove("f" + id).apply();
    }

    /**
     * Builds the alarm intent of one item.
     * @param cx any context
     * @param id the item id
     * @return an immutable broadcast to the receiver
     */
    private static PendingIntent pending(Context cx, long id) {
        Intent in = new Intent(cx, Rx.class).setAction(FIRE).setData(Uri.fromParts("later", Long.toString(id), null));
        return PendingIntent.getBroadcast(cx, 0, in, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /**
     * Arms the exact alarm of one item.
     * @param cx   any context
     * @param id   the item id
     * @param when the send time, epoch ms
     * @throws SecurityException when the app may not set exact alarms
     */
    private static void arm(Context cx, long id, long when) {
        cx.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending(cx, id));
    }

    /**
     * Arms the alarm of every item again, w/ a past due time moved to now.
     * @param cx any context
     */
    static void rearm(Context cx) {
        Context ap = cx.getApplicationContext();
        long now = System.currentTimeMillis();
        clearStale(ap);
        for (Item it : items(ap, -1)) {
            try {
                arm(ap, it.id, Math.max(it.when, now));
            } catch (SecurityException ex) {
                Notify.failed(ap, it.thread, "error arming scheduled message: " + ex.getMessage());
            }
        }
    }

    /** Hands a due item to a send job, and arms all items again after a boot. */
    public static final class Rx extends BroadcastReceiver {
        /**
         * Starts the send job for a due item, or arms all items again after a boot.
         * @param cx the receiver context
         * @param in the broadcast intent
         */
        @Override
        public void onReceive(Context cx, Intent in) {
            Context ap = cx.getApplicationContext();
            SharedPreferences sp = prefs(ap);
            if (Intent.ACTION_BOOT_COMPLETED.equals(in.getAction())) {
                SharedPreferences.Editor ed = sp.edit();
                for (String k4 : sp.getAll().keySet()) if (k4.startsWith("f")) ed.remove(k4);
                ed.apply();
                rearm(ap);
                return;
            }
            if (!FIRE.equals(in.getAction()) || in.getData() == null) return;
            Item it = item(ap, Long.parseLong(in.getData().getSchemeSpecificPart()));
            if (it == null || sp.contains("f" + it.id)) return;
            int n4 = sp.getInt("jn", 0);
            if (!sp.edit().putBoolean("f" + it.id, true).putInt("jn", (n4 + 1) % JOBS).commit()) {
                Notify.failed(ap, it.thread, "error saving the send state of scheduled message " + it.id + ": commit failed");
                return;
            }
            PersistableBundle pb = new PersistableBundle();
            pb.putLong("id", it.id);
            int r4 = ap.getSystemService(JobScheduler.class).schedule(
                    RcsKeep.fast(new JobInfo.Builder(JOBL + n4, new ComponentName(ap, Job.class)))
                            .setExtras(pb)
                            .build());
            if (r4 != JobScheduler.RESULT_SUCCESS) {
                free(ap, it.id);
                Notify.failed(ap, it.thread, "error scheduling the send job " + (JOBL + n4) + ": RESULT_FAILURE");
            }
        }
    }

    /** Sends a due item, and keeps it when the send fails. */
    public static final class Job extends JobService {
        /**
         * Sends the item on {@code Chat.WORK} under its wire id, and deletes it after a send that worked / got queued for a retry.
         * @param pr the job parameters, w/ the item id in the extras
         * @return true when a send runs, false when the item is gone
         */
        @Override
        public boolean onStartJob(JobParameters pr) {
            Context ap = getApplicationContext();
            long id = pr.getExtras().getLong("id");
            Item it = item(ap, id);
            if (it == null) {
                free(ap, id);
                return false;
            }
            SENDING.add(id); // Messages (fork): see clearStale
            Chat.WORK.execute(() -> {
                try {
                    String res = RcsClient.send(ap, Db.one(ap), it.thread, it.text, it.uri, "", wid(ap, it.id));
                    RcsClient.p("later: item " + it.id + (held(res) ? " leaves the list after " : " stays in the list after ") + res);
                    if (held(res)) cancel(ap, it.id);
                    else free(ap, it.id);
                    if (!held(res)) Notify.failed(ap, it.thread, res);
                } catch (RuntimeException e4) {
                    free(ap, it.id);
                    Notify.failed(ap, it.thread, e4.toString());
                } finally {
                    SENDING.remove(id);
                    jobFinished(pr, false);
                }
            });
            return true;
        }

        /**
         * Lets a stopped job end, the item stays until a send works.
         * @param pr the job parameters
         * @return false, so the scheduler doesn't run the job again
         */
        @Override
        public boolean onStopJob(JobParameters pr) {
            return false;
        }
    }
}
