// SPDX-License-Identifier: GPL-3.0-or-later
// Messages (fork): a received RCS file that isn't on the phone yet.
package dev.oddbyte.jivingjibe;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Messages (fork): an RCS file comes as a link. The message is stored at once w/ a short text in place of the file, and
 * the link waits under {@code hf:} + the message key. A contact's file then downloads by itself, next to the RCS
 * connection and not in it, so a slow server holds up nothing else. A file from anyone else waits for a tap: fetching it
 * shows this phone's IP address to the server the sender picked, and uses up data.
 */
final class HeldFile {
    /** The stored key, followed by the message's row key. */
    static final String KEY = "hf:";
    /** The messages whose file is downloading right now. */
    static final Set<String> LOADING = ConcurrentHashMap.newKeySet();

    /** How often a contact's file is tried before it waits for a tap. */
    private static final int TRIES = 4;
    private static final int JOB_ID = 7305;
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2);

    private HeldFile() {
    }

    /**
     * Tells if a sender's files wait for a tap.
     * @param cx     any context
     * @param sender the sender's number
     * @return true when the sender isn't a contact, or contacts can't be read
     */
    static boolean waits(Context cx, String sender) {
        if (cx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
        try {
            return Contacts.name(cx, sender) == null;
        } catch (RuntimeException ex) {
            RcsClient.p("ft: contacts didn't answer for " + sender + ", its file waits for a tap: " + ex);
            return true;
        }
    }

    /**
     * Builds what has to be kept to download a file later.
     * @param line the own number that got the message (its RCS token may be needed for the download)
     * @param file the file entry of the message
     * @param type the real type of the file
     * @param keys the opened key payload of an end-to-end encrypted file (stored encrypted), or null
     * @param byItself true when it downloads w/o a tap
     * @return the text to store under {@link #KEY}
     * @throws IOException when the key store doesn't load
     * @throws GeneralSecurityException when the keys can't be encrypted
     */
    static String pack(String line, RcsFt.Info file, String type, byte[] keys, boolean byItself) throws IOException, GeneralSecurityException {
        try {
            JSONObject o = new JSONObject().put("line", line).put("url", file.url).put("until", file.until)
                    .put("name", file.name).put("type", type == null ? "" : type).put("size", file.size).put("tries", byItself ? TRIES : 0);
            if (keys != null) o.put("keys", KeyWrap.wrap(keys));
            return o.toString();
        } catch (JSONException ex) {
            throw new IOException("can't store the file link", ex);
        }
    }

    /** The text that stands in for the file, e.g. in the chat list and the notification. */
    static String note(String type, long size) {
        return RcsFt.label(type) + (size > 0 ? " (" + size(size) + ")" : "") + ". Tap to download.";
    }

    private static String size(long bytes) {
        return bytes < 1000 ? bytes + " B" : bytes < 1000000 ? Math.round(bytes / 1000.0) + " KB"
                : String.format(Locale.getDefault(), "%.1f MB", bytes / 1e6);
    }

    /**
     * Downloads a waiting file, and puts it in its message. A second call while one runs does nothing.
     * @param cx    any context
     * @param key   the message's row key
     * @param ended runs on the main thread w/ a short error text, or null when the file is there
     */
    static void download(Context cx, String key, java.util.function.Consumer<String> ended) {
        Context ap = cx.getApplicationContext();
        if (!LOADING.add(key)) return;
        new Thread(() -> {
            String error = null;
            try {
                fetch(ap, Db.one(ap), key);
            } catch (GeneralSecurityException ex) {
                RcsClient.err("ft: the waiting file of " + key + " didn't open", ex);
                error = "Couldn't open the file. Ask them to send it again.";
            } catch (IOException | RuntimeException ex) {
                RcsClient.err("ft: the waiting file of " + key + " didn't download", ex);
                error = String.valueOf(ex.getMessage()).contains("link expired")
                        ? "The link has expired. Ask them to send it again." : "Couldn't download the file";
            } finally {
                LOADING.remove(key);
                Db.fire(); // whatever screen shows the message now draws it again
            }
            String e2 = error;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> ended.accept(e2));
        }, "held-file").start();
    }

    // ------------------------------------------------------------------ files that download by themselves

    /** Downloads the files that need no tap. The job goes on w/ them when Android ends the app, and after a failed try. */
    static void downloadWaiting(Context cx) {
        Context ap = cx.getApplicationContext();
        JobInfo.Builder job = new JobInfo.Builder(JOB_ID, new ComponentName(ap, Job.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true);
        try {
            JobScheduler jobs = ap.getSystemService(JobScheduler.class);
            if (jobs.schedule(job.setExpedited(true).build()) != JobScheduler.RESULT_SUCCESS
                    && jobs.schedule(job.setExpedited(false).build()) != JobScheduler.RESULT_SUCCESS) {
                RcsClient.p("ft: no job for the waiting files, they only download while the app runs");
            }
        } catch (RuntimeException ex) {
            RcsClient.err("ft: the job for the waiting files was refused", ex);
        }
        for (String key : byThemselves(Db.one(ap))) LOADER.execute(() -> tryOnce(ap, key));
    }

    /** The messages whose file still downloads by itself. */
    private static List<String> byThemselves(Db db) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, String> entry : db.kvm(KEY).entrySet()) {
            if (triesLeft(entry.getValue()) > 0) keys.add(entry.getKey().substring(KEY.length()));
        }
        return keys;
    }

    private static int triesLeft(String kept) {
        try {
            return kept == null || kept.isEmpty() ? 0 : new JSONObject(kept).optInt("tries");
        } catch (JSONException ex) {
            return 0;
        }
    }

    private static void tryOnce(Context cx, String key) {
        if (!LOADING.add(key)) return;
        Db db = Db.one(cx);
        try {
            int left = triesLeft(db.gv(KEY + key));
            if (left <= 0) return;
            setTries(db, key, left - 1); // counted first, so a file that ends the app can't do it forever
            Db.fire();
            fetch(cx, db, key);
        } catch (GeneralSecurityException | IOException | RuntimeException ex) {
            RcsClient.err("ft: the file of " + key + " didn't download by itself", ex);
            String why = String.valueOf(ex.getMessage());
            if (ex instanceof GeneralSecurityException || why.contains("link expired") || why.contains("limit")) setTries(db, key, 0);
        } finally {
            LOADING.remove(key);
            Db.fire();
        }
    }

    private static void setTries(Db db, String key, int tries) {
        String kept = db.gv(KEY + key);
        if (kept.isEmpty()) return;
        try {
            db.sv(KEY + key, new JSONObject(kept).put("tries", tries).toString());
        } catch (JSONException ex) {
            db.del(KEY + key);
        }
    }

    /** Keeps the app awake while files download, and tries the ones that failed again later. */
    public static final class Job extends JobService {
        @Override
        public boolean onStartJob(JobParameters job) {
            Context ap = getApplicationContext();
            new Thread(() -> {
                Db db = Db.one(ap);
                List<String> keys = byThemselves(db);
                keys.addAll(LOADING);
                List<Future<?>> running = new ArrayList<>();
                for (String key : keys) if (!LOADING.contains(key)) running.add(LOADER.submit(() -> tryOnce(ap, key)));
                try {
                    for (Future<?> one : running) one.get();
                    for (String key : keys) while (LOADING.contains(key)) Thread.sleep(300);
                } catch (InterruptedException | ExecutionException ex) {
                    RcsClient.p("ft: waiting for the files ended early: " + ex);
                }
                jobFinished(job, !byThemselves(db).isEmpty());
            }, "file-job").start();
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters job) {
            return true;
        }
    }

    private static void fetch(Context cx, Db db, String key) throws IOException, GeneralSecurityException {
        String kept = db.gv(KEY + key);
        if (kept.isEmpty()) return; // another tap got it already, or the message was deleted
        RcsFt.Info file = new RcsFt.Info();
        String line, keys;
        try {
            JSONObject o = new JSONObject(kept);
            line = o.getString("line");
            file.url = o.getString("url");
            file.until = o.getString("until");
            file.name = o.getString("name");
            file.type = o.getString("type");
            file.size = o.getLong("size");
            keys = o.optString("keys");
        } catch (JSONException ex) {
            throw new IOException("the stored file link doesn't parse", ex);
        }
        byte[] token = RcsClient.areg(cx.getSharedPreferences(Cid.PRF, 0), line);
        RcsFt.Got got = keys.isEmpty() ? RcsFt.fetch(cx, file, token)
                : RcsFt.open(cx, file, RcsFt.info(KeyWrap.unwrap(keys)).file, token);
        if (!db.putFile(key, got.uri, got.type)) {
            Shared.drop(cx, got.uri);
            db.del(KEY + key);
            RcsClient.p("ft: " + key + " was deleted during the download");
            return;
        }
        RcsClient.p("ft: " + key + " got its " + got.type);
    }

    /**
     * The look of a waiting file in a bubble: a download button (a spinner while it loads), what it is, and its size.
     * @param cx      any context
     * @param note    the stand-in text from {@link #note}
     * @param loading true while it downloads
     * @param ink     the bubble's text color
     * @return the view
     */
    static View view(Context cx, String note, boolean loading, int ink) {
        LinearLayout row = new LinearLayout(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(You.dp(cx, 8), You.dp(cx, 8), You.dp(cx, 12), You.dp(cx, 4));
        row.addView(new Button(cx, loading), new LinearLayout.LayoutParams(You.dp(cx, 40), You.dp(cx, 40)));
        LinearLayout texts = new LinearLayout(cx);
        texts.setOrientation(LinearLayout.VERTICAL);
        int cut = note.lastIndexOf(". ");
        texts.addView(line(cx, cut < 0 ? note : note.substring(0, cut), ink, 16));
        texts.addView(line(cx, loading ? "Downloading…" : "Tap to download", (ink & 0x00ffffff) | 0xb3000000, 13));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.setMarginStart(You.dp(cx, 12));
        row.addView(texts, tp);
        row.setContentDescription(loading ? note.substring(0, Math.max(0, cut)) + ", downloading" : note);
        return row;
    }

    private static TextView line(Context cx, String text, int color, float size) {
        TextView t = new TextView(cx);
        t.setText(text);
        t.setTextColor(color);
        You.size(t, size);
        return t;
    }

    /** The round download button, or the Material spinner while the file loads. */
    private static final class Button extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean loading;

        Button(Context cx, boolean loading) {
            super(cx);
            this.loading = loading;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            float side = getWidth();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(You.SEC_C);
            c.drawCircle(side / 2, side / 2, side / 2, paint);
            float scale = side / 40f;
            c.translate(side / 2 - 12 * scale, side / 2 - 12 * scale);
            c.scale(scale, scale);
            if (loading) {
                You.spin(c, paint, You.ON_SEC_C, 255);
                postInvalidateOnAnimation();
                return;
            }
            Path arrow = Icons.get("download");
            paint.setColor(You.ON_SEC_C);
            if (arrow != null) c.drawPath(arrow, paint);
        }
    }
}
