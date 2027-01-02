// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.ContentInfo;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Reference;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The thread screen of one conversation. It shows the bar, the message list and the
 * composer. It also runs the hold menu, drag to reply / react, the attach, emoji and sticker
 * panels, the Reactions screen, voice messages and scheduled sends. The layout follows Google Messages, drawn in
 * pixel art.
 */
final class Chat {
    /** What the thread screen needs from the app. Blocking calls run on a worker thread. */
    interface Host {
        /**
         * Reads a page of messages from one thread, oldest first.
         * @param tid the thread id
         * @param lo  the oldest bound as {@code {ts, src, id}} (inclusive), or null for none
         * @param hi  the newest bound as {@code {ts, src, id}} (inclusive), or null for none
         * @param n   the most rows to read
         * @param nw  true to keep the newest {@code n} rows in range, false to keep the oldest
         * @return the rows w/ the {@code Db.msgs} columns (col 14 ex is 1 for a reply target outside the page)
         */
        Cursor messages(long tid, long[] lo, long[] hi, int n, boolean nw);

        /**
         * Messages (fork): reads which chat actions apply (Mute / Unmute, Archive / Unarchive, Block / Unblock,
         * Move to trash) on a worker, then hands them over on the main thread.
         * @param tid  the thread id
         * @param show gets the item labels and their actions, in menu order
         */
        void chatActions(long tid, java.util.function.Consumer<java.util.LinkedHashMap<String, Runnable>> show);

        /**
         * Messages (fork): opens the Verify encryption page of a 1:1 chat.
         * @param tid the thread id
         */
        void verify(long tid);

        /**
         * Finds the messages of a thread whose text holds a query. Blocking, worker thread.
         * @param tid the thread id
         * @param q   the text to find
         * @return the bounds of the matches as {@code {ts, src, id}}, newest first
         */
        List<long[]> find(long tid, String q);

        /**
         * Sends one message. Blocking, worker thread.
         * @param tid  the thread id
         * @param text the text, or empty
         * @param uri  the attachment uri, or null
         * @param rq   the row key this one answers, or an empty string
         * @param wi   the wire id for an RCS row, or an empty string for a fresh one
         * @return the raw send result
         */
        String send(long tid, String text, String uri, String rq, String wi);

        /**
         * Sends a failed RCS message again under its saved wire id, in the same row. Blocking, worker thread.
         * @param tid the thread id
         * @param key the row key
         * @return the raw send result
         */
        String resend(long tid, String key);

        /**
         * Sends a sent RCS message as SMS / MMS. Blocking, worker thread.
         * @param tid the thread id
         * @param key the row key
         * @return the raw send result
         */
        String text(long tid, String key);

        /**
         * Tells if the not delivered tracker waits on a message.
         * @param key the row key
         * @return true while the tracker waits for its delivered receipt
         */
        boolean late(String key);

        /**
         * Adds or removes a reaction. Blocking, worker thread.
         * @param tid    the thread id
         * @param key    the row key, col 10
         * @param wire   the wire id, col 8
         * @param emoji  the emoji
         * @param body   the text of the target message
         * @param remove true to remove
         * @return the raw result
         */
        String react(long tid, String key, String wire, String emoji, String body, boolean remove);

        /**
         * Names the line the thread uses.
         * @param tid the thread id
         * @return a hint such as "MLS encrypted RCS"
         */
        String hint(long tid);

        /**
         * Tells if the thread sends as SMS or MMS.
         * @param tid the thread id
         * @return true for SMS or MMS
         */
        boolean texting(long tid);

        /**
         * Tells if the thread has more than one other member.
         * @param tid the thread id
         * @return true for a group
         */
        boolean group(long tid);

        /**
         * Gives the thread title.
         * @param tid the thread id
         * @return the title
         */
        String title(long tid);

        /**
         * Gives the display name of one number.
         * @param number the address
         * @return the name, or the number
         */
        String name(String number);

        /**
         * Gives the contact photo of one number.
         * @param number the address
         * @return the photo uri, or null
         */
        android.net.Uri photo(String number);

        /**
         * Gets the avatar color of a number.
         * @param number the number
         * @param name   the display name
         * @return the fill color
         */
        int color(String number, String name);

        /**
         * Opens the profile of a person.
         * @param number the person's number
         */
        void person(String number);

        /**
         * Gives the addresses of the thread members.
         * @param tid the thread id
         * @return the addresses
         */
        String[] members(long tid);

        /**
         * Gives the line that sends in this thread.
         * @param tid the thread id
         * @return the line, or -1 when no line can send
         */
        int line(long tid);

        /**
         * Reads the saved draft.
         * @param tid the thread id
         * @return {text, uri or null}
         */
        String[] draft(long tid);

        /**
         * Saves the draft.
         * @param tid  the thread id
         * @param text the text
         * @param uri  the attachment uri, or null
         */
        void draft(long tid, String text, String uri);

        /**
         * Reads the saved reply target.
         * @param tid the thread id
         * @return the row key, or "" for none
         */
        String replyDraft(long tid);

        /**
         * Saves the reply target.
         * @param tid the thread id
         * @param key the row key, or "" for none
         */
        void replyDraft(long tid, String key);

        /**
         * Tells if a thread reaches a single contact whose birthday is today.
         * @param tid the thread id
         * @return true when that contact has a birthday today
         */
        boolean birthday(long tid);

        /**
         * Tells if a message is starred.
         * @param key the message row key
         * @return true when the message is starred
         */
        boolean starred(String key);

        /**
         * Stars or unstars a message.
         * @param key the message row key
         * @param on  true to star, false to unstar
         */
        void star(String key, boolean on);

        /**
         * Reads the saved colour choice of a thread.
         * @param tid the thread id
         * @return the colour index as text, or "" for the default
         */
        String tint(long tid);

        /**
         * Builds the Key Verifier code of a 1:1 thread (network call, keep it off the main thread).
         * @param tid the thread id
         * @return 60 digits, in 12 groups of 5 separated by a space
         * @throws IOException when the thread isn't 1:1 / the key lookup fails / a side has no keys
         */
        String safety(long tid) throws IOException;

        /**
         * Reads the saved background choice of a thread.
         * @param tid the thread id
         * @return the stored choice, or "" when the thread keeps the theme ground
         */
        String wall(long tid);

        /**
         * Saves the background choice of a thread.
         * @param tid the thread id
         * @param w4  the choice, or "" to go back to the theme ground
         */
        void wall(long tid, String w4);

        /**
         * Saves the colour choice of a thread.
         * @param tid the thread id
         * @param hex the colour index as text, or "" for the default
         */
        void tint(long tid, String hex);

        /**
         * Reads the saved MMS subject.
         * @param tid the thread id
         * @return the subject, or "" for none
         */
        String subjDraft(long tid);

        /**
         * Saves the MMS subject.
         * @param tid the thread id
         * @param s   the subject, or "" for none
         */
        void subjDraft(long tid, String s);

        /**
         * Counts the reactions on a set of messages.
         * @param keys the row keys
         * @return each row key w/ reactions and its emoji counts, oldest emoji first
         */
        Map<String, ? extends Map<String, Integer>> reactions(java.util.Collection<String> keys);

        /**
         * Gives my reaction on one message.
         * @param key the row key
         * @return the emoji, or "" for none
         */
        String myReaction(String key);

        /**
         * Gives the members that type now.
         * @param tid the thread id
         * @return the addresses
         */
        String[] typing(long tid);

        /**
         * Tells the other side that I type.
         * @param tid the thread id
         */
        void typed(long tid);

        /**
         * Tells the other side that I stopped typing.
         * @param tid the thread id
         */
        void typingStop(long tid);

        /**
         * Sets the listener for typing changes. Main thread.
         * @param on runs with the thread id, or null to clear
         */
        void typingListen(java.util.function.LongConsumer on);

        /**
         * Marks the thread read on this phone. Blocking, worker thread.
         * @param tid the thread id
         */
        void markRead(long tid);

        /**
         * Sends the read receipt. Blocking, worker thread.
         * @param tid the thread id
         */
        void readReceipt(long tid);

        /**
         * Deletes one message. Blocking, worker thread.
         * @param key the row key
         * @return the row count
         */
        int delete(String key);

        /**
         * Finds a one time code in a message.
         * @param body the message text
         * @return the code, or null
         */
        String otp(String body);

        /**
         * Opens the thread details.
         * @param tid the thread id
         */
        void details(long tid);

        /**
         * Opens the forward picker.
         * @param text the text
         * @param uri  the attachment uri, or null
         */
        void forward(String text, String uri);

        /** Closes the thread screen. */
        void close();

        /**
         * Shows an app notice.
         * @param text the notice text
         */
        void notice(String text);

        /**
         * Lets a thread send w/o MLS for a day after an MLS setup error.
         * @param tid the thread id
         */
        void mpln(long tid);

        /**
         * Messages (fork): lets the next picture/file of an encrypted thread go as plain RCS.
         * @param tid the thread id
         */
        void fplain(long tid);

        /**
         * Messages (fork): switches a chat that's set to Encrypted RCS over to unencrypted RCS.
         * @param tid the thread id
         */
        void switchToUnencrypted(long tid);

        /**
         * Messages (fork): reads what happened in a group chat ("Alex left"), oldest first. Blocking, worker thread.
         * @param tid the thread id
         * @return the events; none for a chat that isn't an RCS group
         */
        java.util.List<GroupChat.Event> groupEvents(long tid);

        /**
         * Messages (fork): tells if this phone left / was removed from a group thread.
         * @param tid the thread id
         * @return true when this phone isn't in the group
         */
        boolean notInGroup(long tid);
    }

    static final ExecutorService WORK = Executors.newFixedThreadPool(8);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int NTINT = 4;
    private boolean photoBg;
    private View tbar;
    private static final int SENDING = 1, SENT = 2, DELIVERED = 3, READ = 4, FAILED = 5;
    static final String NOSHOW = "Can't show this message";
    private static final long SLOW = 300000L;
    private static final String[] IMGS = {"image/*"};
    private static final String[] REACT = {cp(0x2764, 0xFE0F), cp(0x1F44D), cp(0x1F44E), cp(0x1F602), cp(0x1F62E),
            cp(0x1F622)};
    private static final String[] FACES = {cp(0x2764, 0xFE0F), cp(0x1F44D), cp(0x1F44E), cp(0x1F62E), cp(0x1F622),
            cp(0x1F600), cp(0x1F603), cp(0x1F604), cp(0x1F601), cp(0x1F606), cp(0x1F605), cp(0x1F602), cp(0x1F923),
            cp(0x1F60A), cp(0x1F607), cp(0x1F642), cp(0x1F643), cp(0x1F609), cp(0x1F60C), cp(0x1F60D), cp(0x1F970),
            cp(0x1F618), cp(0x1F617), cp(0x1F619), cp(0x1F61A), cp(0x1F60B), cp(0x1F61B), cp(0x1F61D), cp(0x1F61C),
            cp(0x1F92A), cp(0x1F928), cp(0x1F9D0), cp(0x1F913), cp(0x1F60E), cp(0x1F929), cp(0x1F973), cp(0x1F60F),
            cp(0x1F612), cp(0x1F61E), cp(0x1F614), cp(0x1F61F), cp(0x1F615), cp(0x1F641), cp(0x1F623), cp(0x1F616)};

    private final Activity ac;
    private final Host host;
    private final long tid;
    private final int unit;
    private final List<Msg> msgs = new ArrayList<>();
    private final Map<String, Msg> keys = new HashMap<>();
    private final LruCache<String, Att> atts = new LruCache<String, Att>(
            (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 8)) {
        /**
         * Sizes an entry by its picture bytes.
         * @param ck the cache key
         * @param at the entry
         * @return the bitmap byte count (three frame buffers for an animation), or 1 for an entry w/ no picture
         */
        @Override
        protected int sizeOf(String ck, Att at) {
            if (at.an != null) return at.an.getIntrinsicWidth() * at.an.getIntrinsicHeight() * 12;
            Bitmap bm = at.image != null ? at.image : at.still;
            return bm == null ? 1 : bm.getAllocationByteCount();
        }
    };
    private final Map<String, Bitmap> photos = new HashMap<>();
    private final Map<String, List<Consumer<Bitmap>>> faces = new HashMap<>();
    private final Set<String> gone = new HashSet<>();
    private final Set<String> busy = new HashSet<>();
    private final Set<String> late = new HashSet<>();
    private final float[] dwn = new float[2];
    private final Runnable receipt = this::receipt;
    private final Runnable saver = this::save;
    private final Runnable ticker = this::tick;
    private final Runnable lag = this::refresh;
    private FrameLayout root, notes, slot, bav;
    private Lsv list;
    private LinearLayout rows, bars, recBar;
    private TextView recText, typingText, btl;
    private View typingRow, packs, pop, rpg, vly, ily;
    private EditText field;
    private UiHelper.Press plus, smile, sendButton, playing;
    private Hold hold;
    private MediaRecorder rec;
    private MediaPlayer player;
    private VideoView vvw;
    private File recFile, shotFile;
    private Uri shot;
    private Consumer<String> pickEmoji;
    /** Messages (fork): true while the compose hint shows the lock. */
    private boolean hintLock;
    private String attach, reply = "", newKey, lastMine = "", playUri, ttl = "", hnt, subject = "";
    private boolean on, rcs, group, stick = true, stale, reading, wtop, wend = true, pbsy, fix, subOn, bdy;
    private int panel, sending, pack, ano, lvo, vspn = -1;
    private String ank, lvk, fkey;
    private float vel;
    private long lst;
    private long[] wlo, whi;
    private int aq = -1, jnw;
    private boolean jpl;
    private long[] nwb;
    private UiHelper.Press jmp;
    private UiHelper.Glyph jgl;
    private final List<Msg> win = new ArrayList<>();
    private final Map<String, Msg> refs = new HashMap<>();
    private final Map<String, View> ivw = new HashMap<>();
    /** Messages (fork): each shown message's sending / status / reactions, to spot what changed. */
    private final Map<String, String> shownState = new HashMap<>();
    /** Messages (fork): true when the next scroll to the end comes from a new row and should glide. */
    private boolean glide;
    private final Map<String, int[]> asz = new HashMap<>();
    private final Set<String> abad = new HashSet<>();
    private final List<long[]> hits = new ArrayList<>();
    private final Runnable srun = this::sfire;
    private View hbr, sbr;
    private EditText sfd;
    private TextView scn;
    private UiHelper.Press sup, sdn;
    private String hk;
    private long[] jb;
    private int hix = -1, sseq;
    private static final int OPEN = 30, STEP = 20, KEEP = 20, SLK = 10;
    private long recStart;

    /**
     * Creates the screen. It builds no view yet.
     * @param ac   the activity
     * @param host the app side
     * @param tid  the thread id
     */
    Chat(Activity ac, Host host, long tid) {
        this.ac = ac;
        this.host = host;
        this.tid = tid;
        this.unit = UiHelper.unit(ac);
    }

    /** Messages (fork): the message to show first, or null for the newest. */
    private long[] startPlace;
    /** Messages (fork): the glow around the current match, or null. */
    private MatchGlow glow;
    /** Messages (fork): true while the glow is for a tapped search result, which ends by itself. */
    private boolean glowEnds;
    /** Messages (fork): how long a tapped search result glows, in ms. */
    private static final long GLOW_TIME = 2400;

    /**
     * Messages (fork): makes the chat open at one message. Call it before {@link #view}.
     * @param place the message as {@link Db#mkey} gives it, or null for the newest
     */
    void startAt(long[] place) {
        startPlace = place;
    }

    /**
     * Builds the screen, loads the draft, marks the thread read and arms the read receipt.
     * @return the root view
     */
    View view() {
        on = true;
        rcs = !host.texting(tid);
        group = host.group(tid);
        bdy = !group && host.birthday(tid);
        root = new FrameLayout(ac);
        wset();
        LinearLayout col = UiHelper.column(ac);
        tbar = bar();
        wtop();
        col.addView(tbar, new LinearLayout.LayoutParams(-1, -2));
        col.addView(sbar(), new LinearLayout.LayoutParams(-1, -2));
        rows = UiHelper.column(ac);
        rows.setGravity(Gravity.BOTTOM);
        rows.setClipChildren(false);
        rows.setPadding(12 * unit, 0, 12 * unit, 8 * unit);
        if (You.on) rows.setPadding(You.dp(ac, 16), 0, You.dp(ac, 16), You.dp(ac, 16));
        if (BubbleStyle.timeInside(ac)) rows.setPadding(You.dp(ac, 12), 0, You.dp(ac, 12), You.dp(ac, 16)); // Messages (fork)
        list = new Lsv(ac, rows);
        // Messages (fork): swipe left for times (not needed when every bubble shows its time)
        if (You.on && !BubbleStyle.timeInside(ac)) list.times = new TimeSwipe(ac, () -> hold == null);
        list.setFillViewport(true);
        list.setOnScrollChangeListener((vw, sx, sy, ox, oy) -> {
            if (!fix) {
                long tnow = AnimationUtils.currentAnimationTimeMillis();
                if (list.dn) vel = 0;
                else if (tnow > lst) vel = (sy - oy) * 1000f / (tnow - lst);
                lst = tnow;
            }
            stick = wend && !list.canScrollVertically(1);
            if (!fix) {
                if (rows.isLayoutRequested()) {
                    ano -= sy - oy;
                    lvo -= sy - oy;
                } else anc();
            }
            jvis();
            egr();
        });
        View.OnLayoutChangeListener ll = (vw, lf, tp, rt, bt, ol, ot, or, ob) -> {
            if (stick) {
                int bmax = Math.max(0, rows.getHeight() - list.getHeight());
                if (bmax != list.getScrollY()) {
                    vel = 0;
                    int gdy = bmax - list.getScrollY();
                    shf(gdy);
                    if (glide && gdy > 0 && !list.dn) You.glide(rows, gdy);
                    glide = false;
                }
            } else {
                View av = ank == null ? null : ivw.get(ank);
                int aoff = ano;
                if (av == null && lvk != null) {
                    av = ivw.get(lvk);
                    aoff = lvo;
                }
                if (av != null) {
                    int want = av.getTop() - aoff;
                    if (want != list.getScrollY()) shf(want - list.getScrollY());
                    stick = wend && !list.canScrollVertically(1);
                    jvis();
                }
            }
            anc();
            fback();
            egr();
        };
        rows.addOnLayoutChangeListener(ll);
        list.addOnLayoutChangeListener(ll);
        FrameLayout lf = new FrameLayout(ac);
        lf.addView(list, new FrameLayout.LayoutParams(-1, -1));
        jmp = UiHelper.chip(ac, "", UiHelper.PRIMARY, UiHelper.LINK, () -> pull(3));
        jgl = new UiHelper.Glyph(ac, "chevron-down", UiHelper.TEXT, 1);
        jmp.glyph(jgl, UiHelper.TEXT, UiHelper.TEXT);
        jmp.setPadding(0, 8 * unit, 2 * unit, 8 * unit + 2 * unit);
        jmp.setMinWidth(32 * unit + 2 * unit);
        jmp.setMinimumWidth(32 * unit + 2 * unit);
        jmp.setFontFeatureSettings("tnum");
        jmp.setTooltipText("Go to bottom");
        jmp.setContentDescription("Go to bottom");
        jmp.setVisibility(View.GONE);
        jlab();
        if (You.on) You.jump(jmp, jgl, false);
        FrameLayout.LayoutParams jp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        jp.rightMargin = 12 * unit;
        jp.bottomMargin = 8 * unit;
        lf.addView(jmp, jp);
        col.addView(lf, new LinearLayout.LayoutParams(-1, 0, 1f));
        View cmp = composer();
        col.addView(cmp, new LinearLayout.LayoutParams(-1, -2));
        if (host.wall(tid).isEmpty()) You.chatSheet(lf, cmp);
        slot = new FrameLayout(ac);
        slot.setVisibility(View.GONE);
        col.addView(slot, new LinearLayout.LayoutParams(-1, -2));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        notes = new FrameLayout(ac);
        root.addView(notes, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.END));
        String[] dr = host.draft(tid);
        field.setText(dr[0]);
        attach = dr[1];
        reply = host.replyDraft(tid);
        subject = host.subjDraft(tid);
        subOn = !subject.isEmpty();
        field.addTextChangedListener(new TextWatcher() {
            /**
             * Does nothing.
             * @param cs the text
             * @param st the start of the change
             * @param ct the count of replaced characters
             * @param af the count of new characters
             */
            @Override
            public void beforeTextChanged(CharSequence cs, int st, int ct, int af) {
            }

            /**
             * Does nothing.
             * @param cs the text
             * @param st the start of the change
             * @param bf the count of replaced characters
             * @param ct the count of new characters
             */
            @Override
            public void onTextChanged(CharSequence cs, int st, int bf, int ct) {
            }

            /**
             * Updates the send state and typing status, and schedules a draft save.
             * @param ed the edited text
             */
            @Override
            public void afterTextChanged(Editable ed) {
                sendState();
                if (ed.length() > 0) host.typed(tid);
                else host.typingStop(tid);
                root.removeCallbacks(saver);
                root.postDelayed(saver, 500);
            }
        });
        if (startPlace == null) refresh();
        else {
            // Messages (fork): a search result opens at its message, which glows for a moment
            glowEnds = true;
            jb = startPlace;
            hk = Db.bkey(startPlace);
            pull(4);
        }
        host.typingListen(id -> {
            if (id == tid) typing();
        });
        root.removeCallbacks(receipt);
        root.postDelayed(receipt, 5000);
        return root;
    }

    /**
     * Builds the top bar: back, avatar, title, search, call for a 1:1 thread and the more menu.
     * A tap on the title opens the thread details.
     * @return the bar
     */
    private View bar() {
        String tt = host.title(tid);
        ttl = tt;
        String[] mb = host.members(tid);
        String one = group || mb.length == 0 ? null : mb[0];
        bav = new FrameLayout(ac);
        face(bav, one, tt, You.on ? 36 : 24);
        UiHelper.Press mr = UiHelper.iconButton(ac, "more", "More options", 0, UiHelper.TEXT, this::more);
        UiHelper.Press sb = UiHelper.iconButton(ac, "search", "Search in chat", 0, UiHelper.TEXT, this::sopn);
        LinearLayout br = one == null ? UiHelper.bar(ac, host::close, "Back", bav, tt, sb, mr)
                : UiHelper.bar(ac, host::close, "Back", bav, tt, sb, UiHelper.iconButton(ac, "call", "Call", 0, UiHelper.TEXT,
                        () -> go(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", one, null)), -1)), mr);
        TextView tl = (TextView) br.getChildAt(2);
        btl = tl;
        tl.setMinHeight(44 * unit);
        tl.setGravity(Gravity.CENTER_VERTICAL);
        tl.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {}},
                new int[]{UiHelper.LINK, UiHelper.TEXT}));
        tl.setOnClickListener(vw -> host.details(tid));
        hbr = br;
        return br;
    }

    /**
     * Builds the search bar that takes the place of the top bar: close, the field, the match count, and older / newer.
     * @return the bar, hidden
     */
    private View sbar() {
        sfd = UiHelper.field(ac, "Search this chat");
        sfd.setSingleLine(true);
        sfd.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        sfd.setContentDescription("Search this chat");
        sfd.setOnEditorActionListener((vw, a4, ev) -> {
            if (a4 != EditorInfo.IME_ACTION_SEARCH) return false;
            root.removeCallbacks(srun);
            sfire();
            return true;
        });
        sfd.addTextChangedListener(new TextWatcher() {
            /**
             * Does nothing.
             * @param cs the text
             * @param st the start of the change
             * @param ct the count of replaced characters
             * @param af the count of new characters
             */
            @Override
            public void beforeTextChanged(CharSequence cs, int st, int ct, int af) {
            }

            /**
             * Does nothing.
             * @param cs the text
             * @param st the start of the change
             * @param bf the count of replaced characters
             * @param ct the count of new characters
             */
            @Override
            public void onTextChanged(CharSequence cs, int st, int bf, int ct) {
            }

            /**
             * Runs the search 300 ms after the last edit.
             * @param ed the edited text
             */
            @Override
            public void afterTextChanged(Editable ed) {
                root.removeCallbacks(srun);
                root.postDelayed(srun, 300);
            }
        });
        scn = UiHelper.line(ac, "", UiHelper.DIM, false);
        scn.setFontFeatureSettings("tnum");
        sup = UiHelper.iconButton(ac, "up", "Older match", 0, UiHelper.TEXT, () -> sjmp(1));
        sdn = UiHelper.iconButton(ac, "down", "Newer match", 0, UiHelper.TEXT, () -> sjmp(-1));
        LinearLayout br = UiHelper.across(ac);
        br.setMinimumHeight(56 * unit);
        br.setPadding(0, 0, 4 * unit, 0);
        br.addView(UiHelper.iconButton(ac, "back", "Close search", 0, UiHelper.TEXT, this::sshut));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginEnd(8 * unit);
        br.addView(sfd, lp);
        br.addView(scn);
        br.addView(sup);
        br.addView(sdn);
        br.setVisibility(View.GONE);
        sbr = br;
        return br;
    }

    /** Shows the search bar in place of the top bar and opens the keyboard on its field. */
    private void sopn() {
        if (panel != 0) open(0);
        hbr.setVisibility(View.GONE);
        sbr.setVisibility(View.VISIBLE);
        slab();
        sfd.requestFocus();
        sfd.post(() -> ac.getSystemService(InputMethodManager.class).showSoftInput(sfd, 0));
    }

    /** Hides the search bar, drops the matches and the frame, and shows the top bar again. */
    private void sshut() {
        sfd.setText("");
        root.removeCallbacks(srun);
        sseq++;
        hits.clear();
        hix = -1;
        hoff();
        ac.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(sfd.getWindowToken(), 0);
        sbr.setVisibility(View.GONE);
        hbr.setVisibility(View.VISIBLE);
    }

    /** Runs the search for the field text on a worker, then jumps to the newest match. */
    private void sfire() {
        String q = sfd.getText().toString().trim();
        int sq = ++sseq;
        if (q.isEmpty()) {
            sset(Collections.<long[]>emptyList());
            return;
        }
        WORK.execute(() -> {
            List<long[]> rs;
            try {
                rs = host.find(tid, q);
            } catch (SecurityException | android.database.SQLException | IllegalArgumentException
                    | IllegalStateException ex) {
                MAIN.post(() -> {
                    if (on && sq == sseq) host.notice("error searching thread " + tid + ": " + ex);
                });
                return;
            }
            MAIN.post(() -> {
                if (on && sq == sseq) sset(rs);
            });
        });
    }

    /**
     * Takes a search result and jumps to the newest match.
     * @param rs the match bounds, newest first
     */
    private void sset(List<long[]> rs) {
        hits.clear();
        for (long[] b4 : rs) if (!gone.contains(Db.bkey(b4))) hits.add(b4);
        hix = hits.isEmpty() ? -1 : 0;
        if (hix < 0) hoff();
        else sto();
        slab();
    }

    /**
     * Moves to the next older or newer match.
     * @param d 1 for older, -1 for newer
     */
    private void sjmp(int d) {
        hix += d;
        sto();
        slab();
    }

    /** Frames the row of the current match and scrolls to it, or reads the window around it. */
    private void sto() {
        long[] b4 = hits.get(hix);
        String ok = hk;
        hk = Db.bkey(b4);
        if (hold != null || !ivw.containsKey(hk)) {
            jb = b4;
            pull(4);
            return;
        }
        stick = false;
        ank = hk;
        ano = list.getHeight() / 3;
        vel = 0;
        hlit(ok);
    }

    /** Drops the match frame. */
    private void hoff() {
        String ok = hk;
        hk = null;
        hlit(ok);
    }

    /**
     * Builds the rows of the last and the current match again, so the frame moves.
     * @param ok the row key of the last match, or null for none
     */
    private void hlit(String ok) {
        if (hold != null) {
            stale = true;
            return;
        }
        if (You.on) { // Messages (fork): a glow instead of the frame, the message stays as it is
            moveGlow();
            return;
        }
        for (String k4 : Objects.equals(ok, hk) ? new String[]{hk} : new String[]{ok, hk}) {
            View vw = k4 == null ? null : ivw.get(k4);
            if (vw == null) continue;
            int at = rows.indexOfChild(vw), cidx = kix(msgs, k4);
            rows.removeViewAt(at);
            View nv = item(cidx);
            nv.setTag(rsig(cidx));
            ivw.put(k4, nv);
            rows.addView(nv, at);
        }
    }

    /** Messages (fork): puts the glow around the current match, and lets it leave the last one. */
    private void moveGlow() {
        if (!You.on) return;
        if (glow != null && !glow.message.equals(hk)) {
            glow.leave();
            glow = null;
        }
        View row = hk == null ? null : ivw.get(hk);
        View line = row == null ? null : Motion.findTagged(row, Motion.BUBBLE_TAG);
        if (!(line instanceof ViewGroup) || ((ViewGroup) line).getChildCount() == 0) return;
        View frame = ((ViewGroup) line).getChildAt(((ViewGroup) line).getChildCount() - 1); // the last one, after the picture of who sent it
        if (!(frame instanceof ViewGroup)) return;
        if (glow == null) glow = new MatchGlow(ac, hk);
        glow.putOn((ViewGroup) frame);
        if (!glowEnds) return;
        glowEnds = false;
        String tapped = hk;
        root.postDelayed(() -> {
            if (on && tapped.equals(hk) && hits.isEmpty()) hoff(); // not while the search in the chat shows it
        }, GLOW_TIME);
    }

    /** Shows the match count and turns off older / newer at the ends of the matches. */
    private void slab() {
        String s = hits.isEmpty() ? sfd.getText().toString().trim().isEmpty() ? "" : "No matches"
                : (hix + 1) + " of " + hits.size();
        scn.setText(s);
        scn.setContentDescription(hits.isEmpty() ? s : "Match " + s);
        sup.setEnabled(hix < hits.size() - 1);
        sdn.setEnabled(hix > 0);
    }

    /** Opens the more menu at the top right. */
    private void more() {
        // Messages (fork): Mute, Archive, Block and Move to trash come from the app (it reads their state first)
        if (You.on) host.chatActions(tid, this::more);
        else more(null);
    }

    /**
     * Opens the more menu w/ extra items.
     * @param extra more items and their actions, or null
     */
    private void more(java.util.LinkedHashMap<String, Runnable> extra) {
        if (!on) return;
        FrameLayout ly = new FrameLayout(ac);
        ly.setClickable(true);
        ly.setOnClickListener(vw -> unpop());
        String[] it = rcs ? new String[]{"Details", "Colour", "Background", "Safety code"}
                : new String[]{"Details", subOn || !subject.isEmpty() ? "Edit subject" : "Add subject", "Colour",
                        "Background"};
        // Messages (fork): group chats have no safety code until they get end-to-end encryption
        if (group) it = java.util.Arrays.stream(it).filter(item -> !item.equals("Safety code")).toArray(String[]::new);
        if (You.on) it = java.util.Arrays.stream(it).filter(x -> !x.equals("Colour") && !x.equals("Background"))
                .toArray(String[]::new);
        if (You.on) { // Messages (fork): Chat theme (bubble colors) right after Details
            java.util.List<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(it));
            items.add(1, "Chat theme");
            int verify = items.indexOf("Safety code");
            if (verify >= 0) items.set(verify, "Verify encryption");
            if (extra != null) items.addAll(extra.keySet());
            it = items.toArray(new String[0]);
        }
        String[] its = it;
        View mn = UiHelper.menu(ac, it, ix -> {
            unpop();
            String lb = its[ix];
            if (extra != null && extra.containsKey(lb)) {
                root.post(extra.get(lb));
            } else if (lb.equals("Verify encryption")) {
                host.verify(tid);
            } else if (lb.equals("Colour")) {
                root.post(this::colourPick);
            } else if (lb.equals("Background")) {
                root.post(this::wallPick);
            } else if (lb.equals("Safety code")) {
                root.post(this::safety);
            } else if (lb.equals("Details") || lb.equals("Chat theme")) {
                host.details(tid);
            } else {
                subject = host.subjDraft(tid);
                subOn = true;
                strips();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = 48 * unit;
        lp.rightMargin = 8 * unit;
        ly.addView(mn, lp);
        pop = ly;
        root.addView(ly, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
        Motion.menuIn(mn, true, true); // Messages (fork): grows from the top right corner, like the chat list menu
    }

    /** Closes the more menu. */
    private void unpop() {
        if (pop != null) Motion.menuOut(pop); // Messages (fork): fades out
        pop = null;
    }

    /** Opens the safety code panel for this thread. */
    private void safety() {
        if (You.on) {
            materialSafetyCode();
            return;
        }
        FrameLayout ly = new FrameLayout(ac);
        ly.setClickable(true);
        ly.setOnClickListener(vw -> unpop());
        LinearLayout cl = UiHelper.column(ac);
        cl.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, true));
        cl.setPadding(12 * unit, 12 * unit, 12 * unit, 12 * unit);
        cl.addView(UiHelper.line(ac, "Safety code", UiHelper.TEXT, true));
        View ld = UiHelper.loader(ac, 5, UiHelper.TEXT, UiHelper.DIVIDER);
        cl.addView(ld, gap(-2, 10));
        WORK.execute(() -> {
            String cd = null;
            String er = null;
            try {
                cd = host.safety(tid);
            } catch (IOException ex) {
                er = String.valueOf(ex.getMessage());
            }
            String c4 = cd;
            String e4 = er;
            ac.runOnUiThread(() -> {
                if (pop != ly) return;
                cl.removeView(ld);
                if (e4 != null) {
                    cl.addView(UiHelper.text(ac, e4, UiHelper.ERROR, false), gap(-1, 10));
                    return;
                }
                String[] cn4 = c4.split("\n", 2);
                String[] gp = cn4[0].split(" ");
                for (int rw = 0; rw < 3; rw++) {
                    StringBuilder sb = new StringBuilder();
                    for (int cn = 0; cn < 4; cn++) sb.append(cn == 0 ? "" : "  ").append(gp[rw * 4 + cn]);
                    TextView tv = UiHelper.line(ac, sb.toString(), UiHelper.TEXT, false);
                    tv.setTypeface(UiHelper.mono());
                    cl.addView(tv, gap(-2, rw == 0 ? 10 : 4));
                }
                if (cn4.length > 1) cl.addView(UiHelper.text(ac, cn4[1], UiHelper.WARNING, false), gap(-1, 10));
                cl.addView(UiHelper.text(ac, "Compare with Verify encryption in Google Messages on the other phone. "
                        + "Matching digits mean no one sits in the middle.", UiHelper.DIM, false), gap(-1, 10));
            });
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = 48 * unit;
        lp.rightMargin = 8 * unit;
        lp.leftMargin = 8 * unit;
        ly.addView(cl, lp);
        pop = ly;
        root.addView(ly, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /**
     * Messages (fork): shows the safety code as a Material dialog: a shield, the code in a rounded card
     * (3 rows of 4 groups of digits, in a fixed-width font), a short explanation, and Copy / Done.
     */
    private void materialSafetyCode() {
        LinearLayout body = UiHelper.column(ac);
        body.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout codeCard = UiHelper.column(ac);
        codeCard.setGravity(Gravity.CENTER_HORIZONTAL);
        codeCard.setBackground(You.round(ac, You.SURF_TOP, 16));
        codeCard.setPadding(You.dp(ac, 12), You.dp(ac, 16), You.dp(ac, 12), You.dp(ac, 16));
        View shield = UiHelper.glyphView(ac, "shield", UiHelper.PRIMARY, 1);
        LinearLayout.LayoutParams shieldParams = new LinearLayout.LayoutParams(You.dp(ac, 24), You.dp(ac, 24));
        shieldParams.bottomMargin = You.dp(ac, 12);
        codeCard.addView(shield, shieldParams);
        View loading = UiHelper.loader(ac, 5, UiHelper.TEXT, UiHelper.DIVIDER);
        codeCard.addView(loading);
        body.addView(codeCard, new LinearLayout.LayoutParams(-1, -2));

        TextView explanation = UiHelper.text(ac, "Compare these numbers with the ones on " + ttl + "'s phone "
                + "(in Google Messages: Verify encryption). If they match, no one can read your messages in between.",
                UiHelper.DIM, false);
        You.size(explanation, 14);
        LinearLayout.LayoutParams explanationParams = new LinearLayout.LayoutParams(-1, -2);
        explanationParams.topMargin = You.dp(ac, 16);
        body.addView(explanation, explanationParams);

        String[] codeForCopy = {null};
        android.app.Dialog dialog = UiHelper.panel(ac, "Safety code", body, new String[]{"Copy", "Done"}, button -> {
            if (button == 0 && codeForCopy[0] != null) {
                android.content.ClipboardManager clipboard = ac.getSystemService(android.content.ClipboardManager.class);
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Safety code", codeForCopy[0]));
                return false; // keep the dialog open after Copy
            }
            return true;
        });

        // Working out the code talks to the encryption store, so it runs in the background.
        WORK.execute(() -> {
            String code = null, error = null;
            try {
                code = host.safety(tid);
            } catch (IOException ex) {
                error = String.valueOf(ex.getMessage());
            }
            String foundCode = code, foundError = error;
            ac.runOnUiThread(() -> {
                if (!dialog.isShowing()) return;
                codeCard.removeView(loading);
                if (foundError != null) {
                    TextView errorText = UiHelper.text(ac, foundError, UiHelper.ERROR, false);
                    You.size(errorText, 14);
                    codeCard.addView(errorText);
                    return;
                }
                // The first line is the code as digit groups; a second line, if any, is a warning.
                String[] lines = foundCode.split("\n", 2);
                String[] groups = lines[0].trim().split("\\s+");
                codeForCopy[0] = lines[0].trim();
                for (int row = 0; row < 3 && row * 4 < groups.length; row++) {
                    StringBuilder rowText = new StringBuilder();
                    for (int column = 0; column < 4 && row * 4 + column < groups.length; column++) {
                        if (column > 0) rowText.append("  ");
                        rowText.append(groups[row * 4 + column]);
                    }
                    TextView rowView = UiHelper.text(ac, rowText.toString(), UiHelper.TEXT, false);
                    rowView.setTypeface(android.graphics.Typeface.MONOSPACE);
                    rowView.setFontFeatureSettings("tnum");
                    You.size(rowView, 17);
                    rowView.setMaxLines(1);
                    rowView.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-2, -2);
                    if (row > 0) rowParams.topMargin = You.dp(ac, 6);
                    codeCard.addView(rowView, rowParams);
                }
                if (lines.length > 1 && !lines[1].trim().isEmpty()) {
                    TextView warning = UiHelper.text(ac, lines[1].trim(), UiHelper.WARNING, false);
                    You.size(warning, 14);
                    LinearLayout.LayoutParams warningParams = new LinearLayout.LayoutParams(-1, -2);
                    warningParams.topMargin = You.dp(ac, 12);
                    codeCard.addView(warning, warningParams);
                }
            });
        });
    }

    /** Opens the background picker for this thread. */
    private void wallPick() {
        FrameLayout ly = new FrameLayout(ac);
        ly.setClickable(true);
        ly.setOnClickListener(vw -> unpop());
        LinearLayout cl = UiHelper.column(ac);
        cl.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, true));
        cl.setPadding(8 * unit, 8 * unit, 8 * unit, 8 * unit);
        String cur = host.wall(tid);
        int[] wl = walls();
        cl.addView(UiHelper.line(ac, "Colour", UiHelper.DIM, false));
        cl.addView(wrow(wl, "c", cur), gap(-2, 6));
        cl.addView(UiHelper.line(ac, "Pattern", UiHelper.DIM, false), gap(-2, 10));
        cl.addView(wrow(wl, "p", cur), gap(-2, 6));
        cl.addView(UiHelper.button(ac, "Pick a photo", null, UiHelper.PRIMARY, UiHelper.LINK, () -> {
            unpop();
            go(new Intent(MediaStore.ACTION_PICK_IMAGES), 45);
        }), gap(-1, 10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = 48 * unit;
        lp.rightMargin = 8 * unit;
        ly.addView(cl, lp);
        pop = ly;
        root.addView(ly, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /**
     * Builds a row of ground swatches.
     * @param wl   the fills
     * @param kind "c" for a plain colour, "p" for the pattern
     * @param cur  the stored choice of the thread
     * @return the row
     */
    private View wrow(int[] wl, String kind, String cur) {
        LinearLayout row = UiHelper.across(ac);
        for (int d = 0; d < wl.length; d++) {
            String key = d == 0 && kind.equals("c") ? "" : kind + d;
            View sw = new View(ac);
            sw.setBackground(kind.equals("p") ? new Dots(wl[d], UiHelper.BORDER, unit)
                    : new UiHelper.Box(ac, wl[d], UiHelper.DIVIDER, UiHelper.GROUND, !key.equals(cur)));
            sw.setContentDescription(kind.equals("p") ? "Pattern " + (d + 1)
                    : d == 0 ? "Theme ground" : "Colour " + d);
            sw.setOnClickListener(vw -> {
                host.wall(tid, key);
                unpop();
                wset();
                refresh();
            });
            FrameLayout rg = new FrameLayout(ac);
            rg.setBackground(new UiHelper.Box(ac, UiHelper.BORDER, 0, 0, false));
            rg.setPadding(unit, unit, unit, unit);
            rg.addView(sw, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(44 * unit, 44 * unit);
            sp.setMarginStart(d == 0 ? 0 : 8 * unit);
            row.addView(rg, sp);
        }
        return row;
    }

    /** Opens the colour picker for the outgoing bubbles of this thread. */
    private void colourPick() {
        FrameLayout ly = new FrameLayout(ac);
        ly.setClickable(true);
        ly.setOnClickListener(vw -> unpop());
        LinearLayout row = UiHelper.across(ac);
        row.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, true));
        row.setPadding(8 * unit, 8 * unit, 8 * unit, 8 * unit);
        int cur = tdx();
        int[][] tb = tints();
        for (int d = 0; d < tb.length; d++) {
            View sw = new View(ac);
            sw.setBackground(new UiHelper.Box(ac, tb[d][0], tb[d][1], UiHelper.GROUND, d != cur));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(44 * unit, 44 * unit);
            sp.setMarginStart(d == 0 ? 0 : 8 * unit);
            int fd = d;
            sw.setOnClickListener(vw -> {
                host.tint(tid, fd == 0 ? "" : Integer.toString(fd));
                unpop();
                refresh();
            });
            row.addView(sw, sp);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = 48 * unit;
        lp.rightMargin = 8 * unit;
        ly.addView(row, lp);
        pop = ly;
        root.addView(ly, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /** Messages (fork): the compose row, and the note that replaces it in a group this phone isn't in. */
    private View composeRow;
    private TextView notInGroupNote;

    /**
     * Builds the composer: the reply and attachment strips, the field with the attach and
     * emoji glyphs inside, the recording strip and the send button.
     * @return the composer
     */
    private View composer() {
        bars = UiHelper.column(ac);
        bars.setPadding(12 * unit, 0, 12 * unit, 0);
        field = UiHelper.field(new Rich(ac), hint().toString());
        if (Build.VERSION.SDK_INT >= 31) field.setOnReceiveContentListener(IMGS, this::rcv);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setMaxLines(5);
        field.setPadding(44 * unit, 10 * unit, 44 * unit, 10 * unit);
        if (You.on) field.setMinHeight(48 * unit);
        field.setOnClickListener(vw -> {
            if (panel != 0) open(0);
        });
        field.setOnFocusChangeListener((vw, fc) -> {
            if (fc && panel != 0) open(0);
        });
        FrameLayout fb = new FrameLayout(ac);
        fb.addView(field, new FrameLayout.LayoutParams(-1, -2));
        plus = UiHelper.iconButton(ac, "plus", "Attach", 0, UiHelper.DIM, this::plusTap);
        fb.addView(plus, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.BOTTOM));
        smile = UiHelper.iconButton(ac, "emoji", "Emoji", 0, UiHelper.DIM, () -> open(panel == 2 ? 0 : 2));
        fb.addView(smile, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM));
        View dot = new View(ac);
        dot.setBackgroundColor(UiHelper.ERROR);
        recText = UiHelper.text(ac, "", UiHelper.TEXT, false);
        recText.setFontFeatureSettings("tnum");
        recBar = UiHelper.across(ac);
        recBar.addView(dot, new LinearLayout.LayoutParams(8 * unit, 8 * unit));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.setMarginStart(8 * unit);
        recBar.addView(recText, tp);
        recBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        rp.leftMargin = 44 * unit;
        fb.addView(recBar, rp);
        // Messages (fork): w/ voice messages off the button starts as the dimmed send arrow, so the mic never flashes
        boolean voiceOff = noVoice();
        sendButton = UiHelper.iconButton(ac, voiceOff ? "send" : "mic", voiceOff ? "Send" : "Record voice message",
                rcs ? UiHelper.MINE : UiHelper.MSMS, rcs ? UiHelper.MINL : UiHelper.MSML, this::sendTap);
        if (voiceOff) sendButton.setAlpha(.38f);
        You.send(sendButton, rcs);
        LinearLayout rw = UiHelper.across(ac);
        rw.setGravity(Gravity.BOTTOM);
        rw.setPadding(12 * unit, 8 * unit, 12 * unit, 8 * unit);
        rw.addView(fb, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.setMarginStart(8 * unit);
        rw.addView(sendButton, sp);
        You.composer(field, plus, smile, rw);
        if (You.on) UiHelper.swap(plus, "add-circle");
        // Messages (fork): a group this phone isn't in anymore shows a note instead of the compose row
        composeRow = rw;
        notInGroupNote = UiHelper.text(ac, "You're not in this group anymore", UiHelper.DIM, false);
        You.size(notInGroupNote, 14);
        notInGroupNote.setGravity(Gravity.CENTER);
        notInGroupNote.setPadding(16 * unit, 16 * unit, 16 * unit, 20 * unit);
        notInGroupNote.setVisibility(View.GONE);
        return UiHelper.column(ac, bars, notInGroupNote, rw);
    }

    /** Runs the plus glyph: it cancels a recording, closes an open panel or opens attach. */
    private void plusTap() {
        if (rec != null) stopRec(false);
        else if (You.on && panel == 0) amenu();
        else open(panel == 0 ? 1 : 0);
    }

    /** Messages (fork): the attach menu over the compose field. */
    private void amenu() {
        String[] it = {"Choose media", "Take a photo", "Record audio", "Choose a contact", "Choose a file", "Stickers",
                "Send later"};
        int[] ix = {0, 1, -1, 4, 3, 2, 5};
        if (noVoice()) {
            it = new String[]{"Choose media", "Take a photo", "Choose a contact", "Choose a file", "Stickers", "Send later"};
            ix = new int[]{0, 1, 4, 3, 2, 5};
        }
        int[] fx = ix;
        You.popup(plus, it, k -> {
            if (fx[k] < 0) record();
            else tileTap(fx[k]);
        });
    }

    /**
     * Shows one panel under the composer and hides the keyboard, or closes the panel.
     * @param pn 0 for none, 1 attach, 2 emoji, 3 stickers
     */
    private void open(int pn) {
        panel = pn;
        slot.removeAllViews();
        slot.setVisibility(pn == 0 ? View.GONE : View.VISIBLE);
        if (pn != 2) pickEmoji = null;
        if (pn != 0) {
            ac.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
            View pv = pn == 1 ? attachPanel() : pn == 2 ? emojiPanel() : stickerPanel();
            slot.addView(pv, new FrameLayout.LayoutParams(-1, (pn == 1 ? 196 : pn == 2 ? 216 : 284) * unit));
        }
        mark(plus, pn == 0 ? (You.on ? "add-circle" : "plus") : "close", pn == 0 ? "Attach" : "Close panel");
    }

    /**
     * Changes the glyph of a control with the scan band and renames it.
     * @param pb the control
     * @param gl the glyph name
     * @param nm the tooltip and accessible name
     */
    private static void mark(UiHelper.Press pb, String gl, String nm) {
        UiHelper.swap(pb, gl);
        pb.setTooltipText(nm);
        pb.setContentDescription(nm);
    }

    /** Reads the thread window again and redraws the list. */
    void refresh() {
        pull(0);
    }

    /**
     * Picks the RCS / text look again from the transport of the thread and redraws.
     */
    void retx() {
        if (!on) return;
        rcs = !host.texting(tid);
        if (rec == null) field.setHint(hint());
        hintLock = You.on && rcs && confirmedEncrypted(); // Messages (fork)
        sendButton.setBackground(new UiHelper.Box(ac, rcs ? UiHelper.MINE : UiHelper.MSMS,
                rcs ? UiHelper.MINL : UiHelper.MSML, UiHelper.GROUND, true));
        You.send(sendButton, rcs);
        refresh();
    }

    /**
     * Reads a part of the thread on a worker and redraws the list.
     * While the hold layer is open, a refresh / a jump to a match waits for it to close.
     * @param md 0 to read the window again, 1 to add older rows, 2 to add newer rows, 3 to read the newest rows, 4 to read the rows around the search match
     */
    private void pull(int md) {
        if (!on) return;
        if (hold != null) {
            if (md == 0 || md == 4) stale = true;
            if (md == 4) aq = 4;
            return;
        }
        if (pbsy) {
            if (md >= 3) aq = md;
            else if (md == 0) aq = Math.max(aq, 0);
            return;
        }
        pbsy = true;
        int sz = win.size();
        long[] lo = md == 4 ? jb : wlo, hi = whi, nb = stick ? null : nwb;
        boolean tp = wtop, en = wend;
        WORK.execute(() -> {
            Page pg;
            try {
                pg = load(md, lo, hi, tp, en, sz, nb);
            } catch (SecurityException | android.database.SQLException | IllegalArgumentException
                    | IllegalStateException ex) {
                MAIN.post(() -> {
                    pbsy = false;
                    if (on) host.notice("error reading thread " + tid + ": " + ex);
                });
                return;
            }
            MAIN.post(() -> {
                pbsy = false;
                if (!on) return;
                if (hold != null) {
                    stale = true;
                    if (md == 4) aq = 4;
                    return;
                }
                show(pg);
                if (aq >= 0) {
                    int q = aq;
                    aq = -1;
                    pull(q);
                }
            });
        });
    }

    /**
     * Reads the rows for a pull, the scheduled items, the title, and the hint.
     * @param md the pull mode, as {@link #pull} says
     * @param lo the oldest window bound (the match bound for mode 4), or null for an empty window
     * @param hi the newest window bound, or null for an empty window
     * @param tp true when the window starts at the first message
     * @param en true when the window ends at the newest message
     * @param sz the window row count
     * @param nb the newest bound seen at the end of the list, or null to skip the new row count
     * @return the page
     */
    private Page load(int md, long[] lo, long[] hi, boolean tp, boolean en, int sz, long[] nb) {
        Page pg = new Page();
        pg.md = md;
        if (md == 3) {
            pg.top = read(pg, null, null, OPEN, true) < OPEN;
            pg.end = true;
        } else if (md == 1) {
            pg.top = read(pg, null, lo, STEP + 1, true) < STEP + 1;
            pg.end = en;
        } else if (md == 2) {
            pg.end = read(pg, hi, null, STEP + 1, false) < STEP + 1;
            pg.top = tp;
        } else if (md == 4) {
            pg.top = read(pg, null, lo, STEP, true) < STEP;
            pg.end = read(pg, new long[]{lo[0], lo[1], lo[2] + 1}, null, STEP, false) < STEP;
        } else {
            int n = en ? sz + OPEN : Integer.MAX_VALUE;
            int ct = lo == null ? 0 : read(pg, lo, en ? null : hi, n, true);
            if (ct == 0) {
                pg.refs.clear();
                pg.top = read(pg, null, null, OPEN, true) < OPEN;
                pg.end = true;
            } else {
                pg.top = tp && ct < n;
                pg.end = en;
            }
            if (nb != null) jcnt(pg, nb);
        }
        pg.lat = Later.items(ac, tid);
        for (String k4 : Db.one(ac).kvm(HeldFile.KEY).keySet()) pg.held.add(k4.substring(HeldFile.KEY.length())); // Messages (fork)
        pg.title = host.title(tid);
        pg.hint = host.hint(tid);
        if (group) {
            // Messages (fork): what happened in the group, worded here on the worker since names need contacts
            for (GroupChat.Event event : host.groupEvents(tid)) {
                String sentence = GroupChat.describe(event, host::name);
                if (sentence.isEmpty()) continue;
                pg.groupEvents.add(event);
                pg.groupEventSentences.add(sentence);
            }
            pg.notInGroup = host.notInGroup(tid);
        }
        return pg;
    }

    /**
     * Reads a range of thread rows into a page, w/ a batch read for the reactions.
     * @param pg the page to fill
     * @param lo the oldest bound (inclusive), or null for none
     * @param hi the newest bound (inclusive), or null for none
     * @param n  the most rows to read
     * @param nw true to keep the newest {@code n} rows in range, false to keep the oldest
     * @return the count of rows in range, reaction rows included
     */
    private int read(Page pg, long[] lo, long[] hi, int n, boolean nw) {
        int ct = 0;
        try (Cursor cr = host.messages(tid, lo, hi, n, nw)) {
            List<String> ks = new ArrayList<>();
            while (cr.moveToNext()) if (cr.isNull(12)) ks.add(cr.getString(10));
            Map<String, ? extends Map<String, Integer>> rm = host.reactions(ks);
            cr.moveToPosition(-1);
            while (cr.moveToNext()) {
                boolean ex = cr.getInt(14) == 1;
                if (!ex) {
                    long[] bk = Db.mkey(cr.getString(10), cr.getLong(3));
                    if (pg.lo == null) pg.lo = bk;
                    pg.hi = bk;
                    ct++;
                    pg.ur |= cr.getInt(1) == 0 && !cr.isNull(13) && cr.getInt(13) == 0;
                }
                if (!cr.isNull(12)) continue;
                Map<String, Integer> rc = rm.get(cr.getString(10));
                Msg mg = new Msg(cr, rc == null ? Collections.<String, Integer>emptyMap() : rc);
                if (ex) {
                    pg.refs.put(mg.key, mg);
                    continue;
                }
                pg.all.add(mg);
                if (mg.mine && mg.st == SENT && (mg.xp == Db.WRCS || mg.xp == Db.WETF || mg.xp == Db.WMLS)
                        && host.late(mg.key)) pg.late.add(mg.key);
            }
        }
        return ct;
    }

    /**
     * Merges a page into the window, drops the rows far from the view, and redraws the rows that changed.
     * @param pg the page
     */
    private void show(Page pg) {
        boolean al = pg.md == 0 || pg.md >= 3;
        if (pg.md == 3) {
            stick = true;
            jnw = 0;
            jpl = false;
        }
        if (pg.md == 4) stick = false;
        if (pg.nw >= 0 && !stick) {
            jnw = pg.nw;
            jpl = pg.np;
        }
        if (pg.md == 4) {
            ank = hk;
            if (!You.on && sbr.getVisibility() != View.VISIBLE) hk = null; // Messages (fork): only the search in a chat frames its match
            ano = list.getHeight() / 3;
            lvk = null;
            vel = 0;
        }
        Set<String> had = new HashSet<>();
        for (Msg mg : win) had.add(mg.key);
        List<Msg> nl = new ArrayList<>();
        if (pg.md == 2) nl.addAll(win);
        for (Msg mg : pg.all) if (al || !had.contains(mg.key)) nl.add(mg);
        if (pg.md == 1) nl.addAll(win);
        if (al) {
            wlo = pg.lo;
            whi = pg.hi;
            late.clear();
        }
        if (pg.md == 1 && pg.lo != null) wlo = pg.lo;
        if (pg.md == 2 && pg.hi != null) whi = pg.hi;
        wtop = pg.top;
        wend = pg.end;
        int fi = stick ? -1 : kix(nl, ank), li = stick ? -1 : kix(nl, lvk);
        if (stick && vspn >= 0) {
            li = nl.size() - 1;
            fi = Math.max(0, li - vspn);
        }
        if (li >= 0 && nl.size() - 1 - li > KEEP + SLK) {
            nl.subList(li + KEEP + 1, nl.size()).clear();
            wend = false;
            whi = nl.get(nl.size() - 1).bk;
        }
        if (fi > KEEP + SLK) {
            nl.subList(0, fi - KEEP).clear();
            wtop = false;
            wlo = nl.get(0).bk;
        }
        Map<String, Msg> pl = new HashMap<>(refs);
        pl.putAll(keys);
        pl.putAll(pg.refs);
        win.clear();
        win.addAll(nl);
        keys.clear();
        for (Msg mg : win) keys.put(mg.key, mg);
        refs.clear();
        for (Msg mg : win) if (mg.rp != null && !keys.containsKey(mg.rp) && pl.containsKey(mg.rp)) refs.put(mg.rp, pl.get(mg.rp));
        if (!reply.isEmpty() && !keys.containsKey(reply) && pl.containsKey(reply)) refs.put(reply, pl.get(reply));
        keys.putAll(refs);
        late.addAll(pg.late);
        late.retainAll(keys.keySet());
        msgs.clear();
        heldKeys = pg.held;
        lastMine = "";
        ttl = pg.title;
        hnt = pg.hint;
        for (Msg mg : win) {
            if (gone.contains(mg.key)) continue;
            msgs.add(mg);
            if (mg.mine && wend) lastMine = mg.key;
        }
        boolean lockNow = You.on && rcs && confirmedEncrypted(); // Messages (fork): the compose lock follows the chat
        if (lockNow != hintLock && rec == null && field != null) field.setHint(hint());
        hintLock = lockNow;
        long now = System.currentTimeMillis(), wt = Long.MAX_VALUE;
        for (Msg mg : msgs) if (rcsd(mg) && now - mg.ts < SLOW && late.contains(mg.key)) wt = Math.min(wt, mg.ts + SLOW - now);
        root.removeCallbacks(lag);
        if (wt != Long.MAX_VALUE) root.postDelayed(lag, wt);
        if (pg.ur && !reading) {
            reading = true;
            job(() -> {
                host.markRead(tid);
                return null;
            }, res -> {
                reading = false;
                shown(res);
            });
            root.removeCallbacks(receipt);
            root.postDelayed(receipt, 5000);
        }
        if (newKey == null) {
            newKey = "";
            for (Msg mg : msgs) {
                if (!mg.mine && mg.unread) {
                    newKey = mg.key;
                    break;
                }
            }
        }
        named();
        Map<Object, View> prev = new HashMap<>();
        for (int cpos = 0; cpos < rows.getChildCount(); cpos++) prev.put(rows.getChildAt(cpos).getTag(), rows.getChildAt(cpos));
        List<View> want = new ArrayList<>();
        Map<String, View> kmap = new HashMap<>();
        if (wtop) want.add(rget(prev, Arrays.asList("t", rcs, ttl, hnt, msgs.isEmpty() ? 0 : msgs.get(0).xp), this::topLine));
        LocalDate dy = null, tday = LocalDate.now();
        int ptk = 0;
        // Messages (fork): group events ("Alex left") go between the messages, by time. Events older than the
        // first loaded message wait until the window reaches the top of the chat.
        List<GroupChat.Event> events = pg.groupEvents;
        int nextEvent = 0;
        if (!wtop && !msgs.isEmpty()) {
            while (nextEvent < events.size() && events.get(nextEvent).time < msgs.get(0).ts) nextEvent++;
        }
        for (int ix = 0; ix < msgs.size(); ix++) {
            Msg mg = msgs.get(ix);
            while (nextEvent < events.size() && events.get(nextEvent).time <= mg.ts) {
                dy = addGroupEventRow(want, prev, pg, nextEvent++, dy, tday);
            }
            LocalDate dd = day(mg.ts);
            if (!dd.equals(dy)) want.add(rget(prev, Arrays.asList("d", dd, tday), () -> dayLine(dd)));
            dy = dd;
            int tk = You.on && !group ? You.wire(mg.xp) : 0;
            if (tk != 0 && ptk != 0 && tk != ptk) want.add(rget(prev, Arrays.asList("x", mg.key, tk, ttl), () -> You.wireLine(ac, tk, ttl)));
            if (tk != 0) ptk = tk;
            if (!newKey.isEmpty() && newKey.equals(mg.key)) want.add(rget(prev, Arrays.asList("n", newKey), this::newLine));
            int cidx = ix;
            View vw = rget(prev, rsig(ix), () -> item(cidx));
            kmap.put(mg.key, vw);
            want.add(vw);
        }
        if (wend) {
            while (nextEvent < events.size()) {
                dy = addGroupEventRow(want, prev, pg, nextEvent++, dy, tday);
            }
            for (Later.Item it : pg.lat) {
                if (gone.contains("later" + it.id)) continue;
                want.add(rget(prev, Arrays.asList("l", it.id, it.when, it.uri, it.text, when(it.when)), () -> pending(it)));
            }
            want.add(rget(prev, Collections.singletonList("y"), this::typingRow));
        } else {
            typingRow = null;
        }
        Set<String> oldk = new HashSet<>(ivw.keySet());
        Set<View> keep = new HashSet<>(want);
        View fcvw = rows.getFocusedChild();
        if (fcvw != null && !keep.contains(fcvw)) fpark();
        for (int cpos = rows.getChildCount() - 1; cpos >= 0; cpos--) if (!keep.contains(rows.getChildAt(cpos))) rows.removeViewAt(cpos);
        for (int cpos = 0; cpos < want.size(); cpos++) {
            View rowv = want.get(cpos);
            if (rows.getChildAt(cpos) == rowv) continue;
            if (rowv.getParent() == rows) {
                if (rowv.hasFocus()) fpark();
                rows.removeView(rowv);
            }
            rows.addView(rowv, cpos);
        }
        // Messages (fork): a message that changed in place (sent, delivered / read, a reaction) gets a small motion
        Map<String, String> nowState = new HashMap<>();
        for (Msg mg : msgs) {
            boolean sendingNow = mg.mine && mg.st != FAILED
                    && (busy.contains(mg.key) || mg.st == SENDING || slow(mg));
            String state = sendingNow + "|" + mg.st + "|" + new java.util.TreeMap<>(mg.rc);
            nowState.put(mg.key, state);
            String before = shownState.get(mg.key);
            View oldRow = ivw.get(mg.key), newRow = kmap.get(mg.key);
            if (before == null || before.equals(state) || oldRow == null || newRow == null || oldRow == newRow) continue;
            String[] was = before.split("\\|", 3), is = state.split("\\|", 3);
            Motion.messageChanged(newRow, "true".equals(was[0]), sendingNow, !was[1].equals(is[1]),
                    !was[2].equals(is[2]) && !mg.rc.isEmpty());
        }
        shownState.clear();
        shownState.putAll(nowState);
        ivw.clear();
        ivw.putAll(kmap);
        moveGlow();
        if (!oldk.isEmpty()) for (Map.Entry<String, View> en : kmap.entrySet()) {
            if (!oldk.contains(en.getKey()) && want.indexOf(en.getValue()) >= want.size() - 4) {
                You.enterRow(en.getValue());
                glide = You.on;
            }
        }
        rows.requestLayout();
        if (composeRow != null) {
            composeRow.setVisibility(pg.notInGroup ? View.GONE : View.VISIBLE);
            notInGroupNote.setVisibility(pg.notInGroup ? View.VISIBLE : View.GONE);
        }
        typing();
        strips();
        jvis();
    }

    /**
     * Counts the incoming rows past the newest row seen at the end of the list.
     * @param pg the page to fill
     * @param nb the newest bound seen at the end of the list
     */
    private void jcnt(Page pg, long[] nb) {
        int ct = 0, nw = 0;
        try (Cursor cr = host.messages(tid, nb, null, 100, false)) {
            while (cr.moveToNext()) {
                if (cr.getInt(14) == 1) continue;
                ct++;
                if (cr.getInt(1) == 0 && cr.isNull(12) && !Arrays.equals(nb, Db.mkey(cr.getString(10), cr.getLong(3)))) nw++;
            }
        }
        pg.nw = nw;
        pg.np = ct == 100;
    }

    /** Shows the go to bottom button while the newest row is out of view, w/ the new row count. */
    private void jvis() {
        if (stick) {
            nwb = whi;
            jnw = 0;
            jpl = false;
        }
        Motion.showButton(jmp, !stick); // Messages (fork): grows / shrinks in the Material You look
        jlab();
    }

    /** Sets the go to bottom label: the glyph alone, or the glyph and the new row count. */
    private void jlab() {
        String s = jnw == 0 ? "" : jnw > 99 ? "99+ new" : jnw + (jpl ? "+ new" : " new");
        if (s.contentEquals(jmp.getText())) return;
        jmp.setText(s);
        jmp.setPadding(s.isEmpty() ? 0 : 12 * unit, 8 * unit, (s.isEmpty() ? 0 : 12 * unit) + 2 * unit, 8 * unit + 2 * unit);
        jmp.setCompoundDrawablesRelative(null, null, null, null);
        jmp.glyph(jgl, UiHelper.TEXT, UiHelper.TEXT);
        if (You.on) You.jump(jmp, jgl, !s.isEmpty());
    }

    /**
     * Finds the message rows in view.
     * @return the first and last index in {@code msgs}, or null when no row is laid out in view
     */
    private int[] vis() {
        return rows.isLayoutRequested() ? null : span();
    }

    /**
     * Finds the message rows in view from the current row tops, even while a layout is pending.
     * @return the first and last index in {@code msgs}, or null when no row is in view
     */
    private int[] span() {
        int sy = list.getScrollY(), sh = list.getHeight(), f4 = -1, l4 = -1;
        for (int k = 0; k < msgs.size(); k++) {
            View vw = ivw.get(msgs.get(k).key);
            if (vw == null || vw.getBottom() < sy) continue;
            if (vw.getTop() > sy + sh) break;
            if (f4 < 0) f4 = k;
            l4 = k;
        }
        return f4 < 0 ? null : new int[]{f4, l4};
    }

    /**
     * Finds a message in a list by its row key.
     * @param ls  the list
     * @param key the row key
     * @return the index, or -1 when the list doesn't hold it
     */
    private static int kix(List<Msg> ls, String key) {
        for (int k = 0; k < ls.size(); k++) if (ls.get(k).key.equals(key)) return k;
        return -1;
    }

    /** Pulls more rows when the view nears an edge of the window. */
    private void egr() {
        if (!on || pbsy || hold != null) return;
        if (msgs.isEmpty()) {
            if (!wtop && !win.isEmpty()) pull(1);
            return;
        }
        int[] vr = vis();
        if (vr == null) return;
        if (!wtop && vr[0] < SLK) pull(1);
        else if (!wend && msgs.size() - 1 - vr[1] < SLK) pull(2);
    }

    /** Saves the anchor rows that keep the view still across a layout. */
    private void anc() {
        int[] vrng = span();
        if (vrng != null) vspn = vrng[1] - vrng[0];
        if (stick) {
            ank = null;
            lvk = null;
            return;
        }
        if (vrng == null) return;
        int frst = vrng[0] == 0 && vrng[1] > 0 ? 1 : vrng[0];
        int lsti = vrng[1] == msgs.size() - 1 && vrng[1] > vrng[0] ? vrng[1] - 1 : vrng[1];
        int scry = list.getScrollY();
        ank = msgs.get(frst).key;
        ano = ivw.get(ank).getTop() - scry;
        lvk = msgs.get(lsti).key;
        lvo = ivw.get(lvk).getTop() - scry;
    }

    /**
     * Moves the scroll offset and carries a running fling over to the new content.
     * @param dy the offset change, in px
     */
    private void shf(int dy) {
        fix = true;
        list.scrollTo(0, list.getScrollY() + dy);
        if (!list.dn) {
            list.fling(0);
            if (AnimationUtils.currentAnimationTimeMillis() - lst <= 50
                    && Math.abs(vel) >= ViewConfiguration.get(ac).getScaledMinimumFlingVelocity()) list.fling(Math.round(vel));
        }
        fix = false;
    }

    /** Moves the keyboard focus from a row to the list before the rows get rebuilt. */
    private void fpark() {
        if (!rows.hasFocus()) return;
        View fcvw = rows.getFocusedChild();
        fkey = null;
        for (Map.Entry<String, View> entr : ivw.entrySet()) if (entr.getValue() == fcvw) fkey = entr.getKey();
        list.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        list.requestFocus();
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    /** Gives the keyboard focus back to its row when the row sits fully in view. */
    private void fback() {
        if (fkey == null) return;
        View rowv = ivw.get(fkey);
        fkey = null;
        int scry = list.getScrollY(), fade = list.getVerticalFadingEdgeLength();
        if (rowv != null && rowv.getTop() >= scry + fade && rowv.getBottom() <= scry + list.getHeight() - fade) rowv.requestFocus();
    }

    /**
     * Builds the tag of a message row (equal tags mean the row looks the same).
     * @param rpos the index in {@code msgs}
     * @return the tag
     */
    private List<Object> rsig(int rpos) {
        Msg cmsg = msgs.get(rpos), qmsg = cmsg.rp == null ? null : keys.get(cmsg.rp);
        boolean head = !run(rpos > 0 ? msgs.get(rpos - 1) : null, cmsg);
        boolean tail = !run(cmsg, rpos + 1 < msgs.size() ? msgs.get(rpos + 1) : null);
        boolean bsyk = busy.contains(cmsg.key), slwk = slow(cmsg);
        boolean mrow = tail || cmsg.mine && (bsyk || cmsg.st == SENDING || cmsg.st == FAILED || slwk);
        return Arrays.asList("m", BubbleColors.version, lastOfChat(cmsg), cmsg.key, head, tail, !You.on && cmsg.key.equals(hk), cmsg.key.equals(lastMine), rcs, bsyk, slwk,
                cmsg.mine, cmsg.unread, cmsg.body, cmsg.uri, cmsg.wire, cmsg.sender, cmsg.rp, cmsg.ts, cmsg.xp, cmsg.st,
                new ArrayList<>(cmsg.rc.entrySet()), group && !cmsg.mine && (head || tail) ? who(cmsg) : null,
                qmsg == null ? null : who(qmsg), qmsg == null ? null : preview(qmsg), mrow ? time(cmsg.ts) : null,
                held(cmsg), HeldFile.LOADING.contains(cmsg.key), // Messages (fork)
                abad.contains(cmsg.uri) ? new Object() : null, host.starred(cmsg.key), cmsg.mine ? tdx() : -1);
    }

    /**
     * Gives the row for a tag (an old row when one matches).
     * @param prev the old rows by tag (a row handed back gets dropped from the map)
     * @param rtag the tag
     * @param make builds a new row
     * @return the row
     */
    private static View rget(Map<Object, View> prev, List<Object> rtag, Supplier<View> make) {
        View rowv = prev.remove(rtag);
        if (rowv != null) return rowv;
        rowv = make.get();
        rowv.setTag(rtag);
        return rowv;
    }

    /**
     * Closes the top layer: the video, the hold menu, the more menu, the sticker packs / Reactions
     * screen, a recording, a panel, the search bar, or the reply preview, in that order.
     * @return false when nothing is open
     */
    boolean back() {
        if (ily != null) {
            ishut();
            return true;
        }
        if (vly != null) vshut();
        else if (hold != null) hold.shut();
        else if (pop != null) unpop();
        else if (packs != null) shutPacks();
        else if (rpg != null) rshut();
        else if (rec != null) stopRec(false);
        else if (panel != 0) open(0);
        else if (sbr.getVisibility() == View.VISIBLE) sshut();
        else if (!reply.isEmpty()) reply("");
        else return false;
        return true;
    }

    /**
     * Takes an activity result. 40 photos, 41 camera, 42 files, 43 contact, 44 the
     * microphone permission, where RESULT_OK means granted.
     * @param request the request code
     * @param code    the result code
     * @param data    the result data
     */
    void result(int request, int code, Intent data) {
        if (request == 44) {
            if (code == Activity.RESULT_OK) record();
            else host.notice("Voice messages need the microphone permission.");
            return;
        }
        if (request == 41) {
            if (shot == null) host.notice("Camera result lost. The thread screen opened again while the camera ran.");
            else if (code == Activity.RESULT_OK) attach(shot.toString());
            else if (shotFile.exists() && !shotFile.delete()) host.notice("Camera file not deleted: " + shotFile);
            return;
        }
        if (code != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri ur = data.getData();
        if (request == 40 || request == 42) {
            grab(ur, null, "the picked file");
        } else if (request == 43) {
            contact(ur);
        } else if (request == 45) {
            ac.getContentResolver().takePersistableUriPermission(ur, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.wall(tid, "u" + ur);
            wset();
        }
    }

    /** Saves the draft and stops typing, timers, search, recording, playback, the video and the typing listener. */
    void close() {
        if (!on) return;
        on = false;
        root.removeCallbacks(receipt);
        root.removeCallbacks(saver);
        root.removeCallbacks(lag);
        root.removeCallbacks(srun);
        if (rec != null) stopRec(false);
        if (player != null) play(null, null);
        vshut();
        save();
        host.typingStop(tid);
        host.typingListen(null);
    }

    /** Saves the draft text and attachment. */
    private void save() {
        host.draft(tid, field.getText().toString(), attach);
    }

    /** Sends the read receipt once, on a worker. */
    private void receipt() {
        job(() -> {
            host.readReceipt(tid);
            return null;
        }, this::shown);
    }

    /**
     * Shows a raw result as an app notice.
     * @param res the text, or null for nothing to show
     */
    private void shown(String res) {
        if (res != null) host.notice(esv(res));
    }

    /**
     * Names a send whose state didn't save.
     * @param res the result text of a send
     * @return the friendly text w/ the raw text after it when the switch is on, {@code res} as it is when the state saved
     */
    private String esv(String res) {
        return res.contains(RcsAuto.ESAV) ? "Sent, but saving the send state failed" + (Tgm.raw(ac) ? " (" + res + ")" : "") : res;
    }

    /**
     * Tells if a send result failed w/o a queued retry.
     * @param res the raw send result, or null
     * @return true when the draft should come back
     */
    private static boolean lost(String res) {
        return !Later.sent(res) && (res == null || !res.startsWith(RcsAuto.RTRY));
    }

    /**
     * Runs a blocking job on a worker, then hands its result to the main thread. A runtime
     * error becomes the result text.
     * @param work the job
     * @param done runs on the main thread with the result or the raw error
     */
    private void job(Supplier<String> work, Consumer<String> done) {
        WORK.execute(() -> {
            String res;
            try {
                res = work.get();
            } catch (RuntimeException ex) {
                res = ex.toString();
            }
            String rs = res;
            MAIN.post(() -> done.accept(rs));
        });
    }

    /**
     * Starts an activity and shows the raw error when no app takes the intent or the
     * system refuses it.
     * @param in      the intent
     * @param request the request code, or -1 for no result
     */
    private void go(Intent in, int request) {
        try {
            if (request < 0) ac.startActivity(in);
            else ac.startActivityForResult(in, request);
        } catch (ActivityNotFoundException | SecurityException ex) {
            host.notice(ex.toString());
        }
    }

    /**
     * Picks an avatar fill for a name.
     * @param name the display name, or null
     * @return one of three fills, the same for the same name
     */
    static int fill(String name) {
        int[] fl = {UiHelper.PRIMARY, 0xff6c3295, UiHelper.BORDER};
        return fl[name == null ? 0 : Math.floorMod(name.hashCode(), 3)];
    }

    /**
     * Builds a string from code points.
     * @param cs the code points
     * @return the string
     */
    private static String cp(int... cs) {
        return new String(cs, 0, cs.length);
    }

    /**
     * Reads the reaction bar emoji from the prefs.
     * @param cx any context
     * @return the 6 emoji, w/ the default for each missing / invalid slot
     */
    private static String[] rbar(Context cx) {
        String[] sv = cx.getSharedPreferences(Cid.PRF, 0).getString("rbar", "").split(",", -1);
        Paint pt = new Paint();
        String[] rb = REACT.clone();
        for (int n = 0; n < rb.length; n++) {
            if (n < sv.length && !sv[n].isEmpty() && pt.hasGlyph(sv[n])) rb[n] = sv[n];
        }
        return rb;
    }

    /**
     * Writes the reaction bar emoji to the prefs.
     * @param cx any context
     * @param em the 6 emoji
     */
    private static void rbset(Context cx, String[] em) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putString("rbar", String.join(",", em)).apply();
    }

    /**
     * Redraws the bar title and the group avatar from the current thread title.
     */
    private void named() {
        if (ttl.contentEquals(btl.getText())) return;
        btl.setText(ttl);
        if (!group) return;
        bav.removeAllViews();
        face(bav, null, ttl, 24);
    }

    /**
     * Builds the line at the top of the thread that names the chat type.
     * @return the line, with the lock glyph for an MLS encrypted chat
     */
    private View topLine() {
        String tt = ttl;
        String hn = hnt;
        int ftk = You.on && !group && !msgs.isEmpty() ? You.wire(msgs.get(0).xp) : 0;
        boolean trcs = ftk == 0 ? rcs : ftk != 1;
        if (ftk == 2) hn = "";
        if (ftk == 3) hn = "MLS encrypted RCS";
        String s = !trcs ? "Texting with " + tt + " (SMS/MMS)" : group && tt.equals(Db.GCHAT) ? "RCS group chat" : "RCS chat with " + tt;
        TextView tv = UiHelper.text(ac, s, UiHelper.DIM, false);
        You.label(tv);
        tv.setGravity(Gravity.CENTER);
        LinearLayout rw = UiHelper.across(ac);
        rw.setGravity(Gravity.CENTER);
        if (trcs && hn != null && hn.startsWith("MLS encrypted RCS")) {
            rw.addView(You.on ? You.lockMark(ac) : UiHelper.glyphView(ac, "lock", UiHelper.DIM, 1));
            tv.setContentDescription("Encrypted " + s);
            rw.addView(tv, inset(8));
        } else {
            rw.addView(tv);
        }
        rw.setLayoutParams(gap(-1, 16));
        if (photoBg) {
            tv.setTextColor(UiHelper.onf(UiHelper.DEEP));
            rw.setBackground(new UiHelper.Box(ac, UiHelper.DEEP, 0, 0, false));
            rw.setPadding(8 * unit, 4 * unit, 8 * unit, 4 * unit);
        }
        return rw;
    }

    /**
     * Messages (fork): adds one group event row, with a date line first when the day changes.
     * @param want      the rows being built
     * @param prev      the rows on screen now, for reuse
     * @param pg        the page
     * @param index     the event's index in the page
     * @param shownDay  the day of the row before, or null
     * @param today     today
     * @return the event's day
     */
    private LocalDate addGroupEventRow(List<View> want, Map<Object, View> prev, Page pg, int index, LocalDate shownDay,
                                       LocalDate today) {
        GroupChat.Event event = pg.groupEvents.get(index);
        String sentence = pg.groupEventSentences.get(index);
        LocalDate eventDay = day(event.time);
        if (!eventDay.equals(shownDay)) want.add(rget(prev, Arrays.asList("d", eventDay, today), () -> dayLine(eventDay)));
        want.add(rget(prev, Arrays.asList("g", event.time, sentence), () -> groupEventLine(sentence)));
        return eventDay;
    }

    /**
     * Messages (fork): one group event line ("Alex left"), small and centred.
     * @param sentence the words
     * @return the line
     */
    private View groupEventLine(String sentence) {
        TextView line = UiHelper.text(ac, sentence, photoBg ? UiHelper.onf(UiHelper.DEEP) : UiHelper.DIM, false);
        You.size(line, 12);
        line.setGravity(Gravity.CENTER);
        line.setPadding(24 * unit, 0, 24 * unit, 0);
        line.setLayoutParams(gap(-1, 8));
        return line;
    }

    /**
     * Builds a date line.
     * @param dd the day
     * @return Today, Yesterday, or the weekday and the date
     */
    private View dayLine(LocalDate dd) {
        LocalDate td = LocalDate.now();
        String s = dd.equals(td) ? "Today" : dd.equals(td.minusDays(1)) ? "Yesterday"
                : dd.format(DateTimeFormatter.ofPattern(dd.getYear() == td.getYear() ? "EEEE, MMM d" : "EEEE, MMM d, yyyy",
                        Locale.getDefault()));
        TextView tv = UiHelper.text(ac, s, UiHelper.DIM, false);
        You.label(tv);
        tv.setGravity(Gravity.CENTER);
        tv.setLayoutParams(gap(-1, 16));
        if (!photoBg) return tv;
        tv.setTextColor(UiHelper.onf(UiHelper.DEEP));
        tv.setBackground(new UiHelper.Box(ac, UiHelper.DEEP, 0, 0, false));
        tv.setPadding(8 * unit, 4 * unit, 8 * unit, 4 * unit);
        LinearLayout hl = UiHelper.across(ac);
        hl.setGravity(Gravity.CENTER);
        hl.setLayoutParams(gap(-1, 16));
        tv.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        hl.addView(tv);
        return hl;
    }

    /**
     * Builds the divider before the first unread incoming message.
     * @return the divider
     */
    private View newLine() {
        LinearLayout rw = UiHelper.across(ac);
        for (int k = 0; k < 3; k++) {
            if (k == 1) {
                TextView tv = UiHelper.text(ac, "New", UiHelper.LINK, true);
                tv.setPadding(12 * unit, 0, 12 * unit, 0);
                rw.addView(tv);
                continue;
            }
            View ln = new View(ac);
            ln.setBackgroundColor(UiHelper.LINK);
            rw.addView(ln, new LinearLayout.LayoutParams(0, unit, 1f));
        }
        rw.setLayoutParams(gap(-1, 16));
        return rw;
    }

    /**
     * Builds the typing row at the end of the list, hidden until someone types.
     * @return the row
     */
    private View typingRow() {
        LinearLayout bx = UiHelper.across(ac, You.on ? You.dots(ac) : new Cells(ac));
        if (!You.on) bx.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, false));
        if (!You.on) bx.setPadding(10 * unit, 11 * unit, 10 * unit, 11 * unit);
        typingText = UiHelper.line(ac, "", UiHelper.DIM, false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.setMarginStart(12 * unit);
        LinearLayout rw = UiHelper.across(ac, bx);
        rw.addView(typingText, tp);
        rw.setLayoutParams(gap(-1, 8));
        typingRow = rw;
        return rw;
    }

    /** Reads who types and shows or hides the typing row. */
    private void typing() {
        if (typingRow == null) return;
        String[] tp = host.typing(tid);
        boolean shw = typingRow.getVisibility() != View.VISIBLE && tp.length > 0;
        typingRow.setVisibility(tp.length == 0 ? View.GONE : View.VISIBLE);
        if (shw) You.fadeIn(typingRow);
        if (tp.length == 0) return;
        String s = tp.length == 1 ? host.name(tp[0]) + " is typing"
                : tp.length == 2 ? host.name(tp[0]) + " and " + host.name(tp[1]) + " are typing"
                : tp.length + " people are typing";
        if (You.on) { // Messages (fork): only the dots here, the chat list has the words; screen readers still say them
            typingText.setVisibility(View.GONE);
            typingRow.setContentDescription(s);
        }
        typingText.setText(s);
    }

    /**
     * Tells if two neighbor messages belong to one run: the same side, the same sender, the
     * same day, at most 10 minutes apart, with no New divider between them.
     * @param a the earlier message, or null
     * @param b the later message, or null
     * @return true for one run
     */
    private boolean run(Msg a, Msg b) {
        return a != null && b != null && a.mine == b.mine && Objects.equals(a.sender, b.sender)
                && day(a.ts).equals(day(b.ts)) && Math.abs(b.ts - a.ts) <= 600_000L && !newKey.equals(b.key);
    }

    /**
     * Builds one message row: the sender name, the avatar, the bubble, the code chip and
     * the time line.
     * @param ix the index in the message list
     * @return the row
     */
    private View item(int ix) {
        Msg mg = msgs.get(ix);
        boolean first = !run(ix > 0 ? msgs.get(ix - 1) : null, mg);
        boolean last = !run(mg, ix + 1 < msgs.size() ? msgs.get(ix + 1) : null);
        boolean grp = group && !mg.mine;
        int ind = grp ? 36 * unit : 0;
        LinearLayout cl = UiHelper.column(ac);
        cl.setGravity(mg.mine ? Gravity.END : Gravity.START);
        cl.setClipChildren(false);
        if (grp && first) {
            TextView nm = UiHelper.line(ac, who(mg), UiHelper.DIM, true);
            nm.setPadding(ind, 0, 0, 4 * unit);
            if (mg.sender != null) {
                nm.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {}},
                        new int[]{UiHelper.LINK, UiHelper.DIM}));
                nm.setOnClickListener(vw -> host.person(mg.sender));
            }
            cl.addView(nm);
        }
        LinearLayout ln = UiHelper.across(ac);
        ln.setGravity(Gravity.BOTTOM);
        ln.setClipChildren(false);
        if (!You.on && mg.key.equals(hk)) {
            ln.setBackground(new UiHelper.Box(ac, 0, UiHelper.LINK, UiHelper.LINK, false));
            ln.setPadding(4 * unit, 4 * unit, 4 * unit, 4 * unit);
        }
        if (grp) {
            FrameLayout av = new FrameLayout(ac);
            if (last) face(av, mg.sender, who(mg), 28);
            if (last && mg.sender != null) av.setOnClickListener(vw -> host.person(mg.sender));
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(28 * unit, 28 * unit);
            ap.setMarginEnd(8 * unit);
            ln.addView(av, ap);
        }
        ln.addView(wrap(mg));
        boolean inside = BubbleStyle.timeInside(ac);
        // Messages (fork): both bubble styles join a run's bubbles w/ small corners on the sender side
        if (inside) BubbleStyle.cluster(ln, mg.mine, first, last);
        else {
            You.cluster(ln, mg.mine, first, last);
            BubbleStyle.joinMedia(ln, mg.mine, first, last);
        }
        if (You.on && You.tails(ac)) { // Messages (fork): optional bubble tails
            if (last) You.tail(ln, mg.mine);
            else You.tailRoom(ln, mg.mine); // keeps the run's edges lined up w/ the tailed bubble
        }
        cl.addView(ln, new LinearLayout.LayoutParams(-2, -2));
        String code = mg.mine ? null : host.otp(mg.body);
        if (code != null) {
            LinearLayout.LayoutParams op = gap(-2, 8);
            op.setMarginStart(ind);
            cl.addView(otp(code), op);
        }
        boolean bz = mg.mine && (busy.contains(mg.key) || mg.st == SENDING || mg.st == FAILED || slow(mg));
        if (You.on && bz && mg.st != FAILED) ln.setAlpha(.6f);
        ln.setTag(Motion.BUBBLE_TAG, Boolean.TRUE); // Messages (fork): found again when the message changes
        // Messages (fork): the time (and lock) shown when the chat is swiped left
        ln.setTag(TimeSwipe.STAMP_TAG, new TimeSwipe.Stamp(time(mg.ts), mg.xp == Db.WMLS || mg.xp == Db.WETF));
        if (last || bz) {
            LinearLayout.LayoutParams mp = gap(-2, 4);
            mp.setMarginStart(ind);
            View statusLine = meta(mg);
            statusLine.setTag(Motion.META_TAG, Boolean.TRUE); // Messages (fork)
            if (((ViewGroup) statusLine).getChildCount() > 0) cl.addView(statusLine, mp); // Messages (fork): none when empty
        }
        cl.setLayoutParams(gap(-1, inside ? (first ? BubbleStyle.NEW_SENDER_GAP : BubbleStyle.SAME_SENDER_GAP)
                : You.on ? (first ? 12 : 2) : first ? 8 : 4));
        return cl;
    }

    /**
     * Builds the part of a row that moves: the bubble, the reaction badge and the hidden
     * reply glyph. It takes the drag, the hold and the tap.
     * @param mg the message
     * @return the frame
     */
    private FrameLayout wrap(Msg mg) {
        FrameLayout wp = stack(mg);
        View rg = UiHelper.glyphView(ac, "reply", UiHelper.DIM, 1);
        rg.setAlpha(0f);
        rg.setTranslationX(-24 * unit);
        wp.addView(rg, new FrameLayout.LayoutParams(rg.getLayoutParams().width, rg.getLayoutParams().height,
                Gravity.START | Gravity.CENTER_VERTICAL));
        touch(wp, rg, mg);
        wp.setOnClickListener(vw -> {
            if (!openLink(wp)) tap(mg); // Messages (fork): a tap on a link opens it
        });
        wp.setOnLongClickListener(vw -> {
            lift(mg, wp);
            return true;
        });
        return wp;
    }

    /**
     * Messages (fork): the check marks + word under a sent bubble. Only the newest message of the chat gets them,
     * and only when it's yours (a reply after it hides them).
     * @param mg the message
     * @return 0 none (received, sending, failed, waiting too long), 1 sent, 2 delivered, 3 read
     */
    private int receiptState(Msg mg) {
        if (!You.on || !mg.mine || busy.contains(mg.key) || slow(mg) || !lastOfChat(mg)) return 0;
        // Messages (fork): texts show Sent / Delivered only when that setting is on (off by default)
        if ((mg.xp == Db.WSMS || mg.xp == Db.WMMS) && !ac.getSharedPreferences(Cid.PRF, 0).getBoolean("sms_receipts", false)) return 0;
        return mg.st == READ ? 3 : mg.st == DELIVERED ? 2 : mg.st == SENT ? 1 : 0;
    }

    /** Messages (fork): true when a message is the newest one in the chat (the list reaches the end). */
    private boolean lastOfChat(Msg mg) {
        return wend && !msgs.isEmpty() && msgs.get(msgs.size() - 1) == mg;
    }

    /** Messages (fork): view tag on a bubble text that holds links. */
    private static final int LINK_TAG = 0x7f0f0052;

    /**
     * Messages (fork): marks web addresses, email addresses and phone numbers in a bubble as links (underlined, in
     * the bubble's text color). The bubble keeps its own touch handling (swipe, hold); {@link #openLink} opens a
     * link on tap.
     */
    private void links(TextView tv, int color) {
        CharSequence text = tv.getText();
        if (text == null || text.length() == 0) return;
        android.text.SpannableString marked = new android.text.SpannableString(text);
        if (!android.text.util.Linkify.addLinks(marked, android.text.util.Linkify.WEB_URLS
                | android.text.util.Linkify.EMAIL_ADDRESSES | android.text.util.Linkify.PHONE_NUMBERS)) return;
        tv.setText(marked);
        tv.setLinkTextColor(color);
        tv.setTag(LINK_TAG, Boolean.TRUE);
    }

    /**
     * Messages (fork): opens the link under the finger of the last tap on a bubble, if there's one.
     * @param wp the bubble frame
     * @return true when a link opened (or was tried)
     */
    private boolean openLink(View wp) {
        View found = Motion.findTagged(wp, LINK_TAG);
        if (!(found instanceof TextView)) return false;
        TextView tv = (TextView) found;
        android.text.Layout layout = tv.getLayout();
        if (layout == null || !(tv.getText() instanceof android.text.Spanned)) return false;
        int[] at = new int[2];
        tv.getLocationOnScreen(at);
        float x = dwn[0] - at[0] - tv.getTotalPaddingLeft() + tv.getScrollX();
        float y = dwn[1] - at[1] - tv.getTotalPaddingTop() + tv.getScrollY();
        if (y < 0 || y > layout.getHeight()) return false;
        int line = layout.getLineForVertical(Math.round(y));
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return false;
        int offset = layout.getOffsetForHorizontal(line, x);
        android.text.style.URLSpan[] spans = ((android.text.Spanned) tv.getText())
                .getSpans(offset, offset, android.text.style.URLSpan.class);
        if (spans.length == 0) return false;
        try {
            ac.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(spans[0].getURL())));
        } catch (android.content.ActivityNotFoundException ex) {
            host.notice("No app can open this link");
        }
        return true;
    }

    /**
     * Tells if a message takes a reply.
     * @param mg the message
     * @return true for an RCS message w/ a wire id in an RCS chat
     */
    private boolean rply(Msg mg) {
        return rcs && mg.wire != null && !mg.wire.isEmpty() && (mg.xp == Db.WRCS || mg.xp == Db.WETF || mg.xp == Db.WMLS);
    }

    /**
     * Builds the bubble frame of a message with the reaction badge at the lower right. A
     * quarter of the badge height sticks out under the bubble.
     * @param mg the message
     * @return the frame, with the bubble as child 0
     */
    private FrameLayout stack(Msg mg) {
        boolean stk = mg.uri != null && mg.body.isEmpty() && mg.rp == null && sticker(ac, mg.uri);
        FrameLayout wp = new FrameLayout(ac);
        wp.setClipChildren(false);
        Map<String, Integer> rc = mg.rc;
        View bv = stk ? attView(mg, true) : bubble(mg);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2);
        wp.addView(bv, bp);
        if (!rc.isEmpty()) {
            TextView bd = badge(rc);
            if (You.on) You.reaction(bd, mg.mine);
            bd.setTag(Motion.REACTION_TAG, Boolean.TRUE); // Messages (fork)
            bd.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int bh = bd.getMeasuredHeight();
            if (You.on && BubbleStyle.timeInside(ac)) {
                // Messages (fork): Classic bubble style: a small round chip hangs under the bubble's sender-side corner
                BubbleStyle.reaction(bd);
                bd.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                bh = bd.getMeasuredHeight();
                bp.bottomMargin = bh - You.dp(ac, 4);
                FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2,
                        Gravity.BOTTOM | (mg.mine ? Gravity.END : Gravity.START));
                cp.setMarginStart(You.dp(ac, 12));
                cp.setMarginEnd(You.dp(ac, 12));
                wp.addView(bd, cp);
                return wp;
            }
            if (You.on) {
                // Messages (fork): the chip overlaps the bubble's lower edge on the side toward the middle of the
                // screen (their bubble: lower right; mine: lower left); the bubble keeps its size
                bp.bottomMargin = bh - bh / 4;
                FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2,
                        Gravity.BOTTOM | (mg.mine ? Gravity.START : Gravity.END));
                cp.setMarginStart(You.dp(ac, 10));
                cp.setMarginEnd(You.dp(ac, 10));
                wp.addView(bd, cp);
                BubbleStyle.chipOnCaption(bv, bd, mg.mine);
                return wp;
            }
            bp.bottomMargin = bh / 4;
            if (!stk) bv.setPadding(bv.getPaddingLeft(), bv.getPaddingTop(), bv.getPaddingRight(),
                    bv.getPaddingBottom() + bh - bh / 4);
            bd.setTranslationX(6 * unit);
            wp.addView(bd, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
        }
        return wp;
    }

    /**
     * Tells if a uri is a sticker file of this app.
     * @param cx any context
     * @param us the uri text
     * @return true for a file under files/shared/stickers
     */
    private static boolean sticker(Context cx, String us) {
        Uri ur = Uri.parse(us);
        List<String> sg = ur.getPathSegments();
        return Shared.authority(cx).equals(ur.getAuthority()) && !sg.isEmpty() && "stickers".equals(sg.get(0));
    }

    /**
     * Reads the colour index chosen for this thread.
     * @return the index into the colour table, 0 for the default
     */
    private int tdx() {
        String s = host.tint(tid);
        int d = s.isEmpty() ? 0 : s.charAt(0) - '0';
        return d >= 0 && d < NTINT ? d : 0;
    }

    /** Paints the chat ground: the theme ground, a plain colour, a pattern, or a picked photo. */
    private void wset() {
        String w4 = host.wall(tid);
        photoBg = !w4.isEmpty();
        wtop();
        if (w4.isEmpty()) {
            root.setBackgroundColor(UiHelper.DEEP);
            return;
        }
        char k4 = w4.charAt(0);
        String rest = w4.substring(1);
        if (k4 == 'c') {
            root.setBackgroundColor(walls()[Integer.parseInt(rest)]);
        } else if (k4 == 'p') {
            root.setBackground(new Dots(walls()[Integer.parseInt(rest)], UiHelper.BORDER, unit));
        } else {
            Uri u4 = Uri.parse(rest);
            try (java.io.InputStream in = ac.getContentResolver().openInputStream(u4)) {
                if (in == null) throw new java.io.IOException("no stream for " + u4);
                android.graphics.drawable.BitmapDrawable bd =
                        new android.graphics.drawable.BitmapDrawable(ac.getResources(),
                                android.graphics.BitmapFactory.decodeStream(in));
                bd.setGravity(Gravity.FILL);
                root.setBackground(bd);
            } catch (java.io.IOException | SecurityException ex) {
                root.setBackgroundColor(UiHelper.DEEP);
                photoBg = false;
                host.wall(tid, "");
                host.notice("error loading the chat background: " + ex);
            }
        }
    }

    /** Keeps the top bar readable: over a custom ground it takes a solid fill, else none. */
    private void wtop() {
        if (tbar == null) return;
        tbar.setBackground(photoBg ? new UiHelper.Box(ac, UiHelper.DEEP, 0, 0, false) : null);
    }

    /**
     * Gives the grounds a thread may take, read from the theme in use.
     * @return the fills, the theme ground first
     */
    private static int[] walls() {
        return new int[]{UiHelper.DEEP, UiHelper.GROUND, UiHelper.RAISED, UiHelper.MINE};
    }

    /** Fills the ground w/ a grid of square cells, so the chat keeps a flat pattern. */
    private static final class Dots extends android.graphics.drawable.Drawable {
        private final Paint pt = new Paint();
        private final int bg;
        private final int fg;
        private final int u;

        /**
         * Creates the pattern.
         * @param b4 the ground fill
         * @param f4 the cell colour
         * @param u4 one style pixel in device pixels
         */
        Dots(int b4, int f4, int u4) {
            bg = b4;
            fg = f4;
            u = u4;
            pt.setAntiAlias(false);
        }

        /**
         * Paints the ground, then a cell every 16 style pixels.
         * @param c4 the canvas
         */
        @Override
        public void draw(Canvas c4) {
            android.graphics.Rect r4 = getBounds();
            pt.setColor(bg);
            c4.drawRect(r4, pt);
            pt.setColor(fg);
            int st = 16 * u;
            for (int y4 = r4.top; y4 < r4.bottom; y4 += st) {
                for (int x4 = r4.left; x4 < r4.right; x4 += st) {
                    c4.drawRect(x4, y4, x4 + 2f * u, y4 + 2f * u, pt);
                }
            }
        }

        /**
         * Sets the alpha of the cells.
         * @param a4 the alpha, 0 to 255
         */
        @Override
        public void setAlpha(int a4) {
            pt.setAlpha(a4);
        }

        /**
         * Sets a colour filter on the cells.
         * @param cf the filter, or null for none
         */
        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
            pt.setColorFilter(cf);
        }

        /**
         * Gives the opacity of the pattern.
         * @return {@code PixelFormat.OPAQUE}, since the ground fills every cell
         */
        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.OPAQUE;
        }
    }

    /**
     * Builds the colour table of the sent bubbles, read from the theme in use.
     * @return a fill, a light edge and a text colour per choice
     */
    private static int[][] tints() {
        return new int[][]{
                {UiHelper.MINE, UiHelper.MINL, UiHelper.onf(UiHelper.MINE)},
                {UiHelper.PRIMARY, UiHelper.LINK, UiHelper.onf(UiHelper.PRIMARY)},
                {UiHelper.MSMS, UiHelper.MSML, UiHelper.onf(UiHelper.MSMS)},
                {UiHelper.ERROR, UiHelper.ERROR, UiHelper.onf(UiHelper.ERROR)}};
    }

    /**
     * Builds the bubble of a message. A reply or an attachment puts the parts in a column
     * on the bubble face.
     * @param mg the message
     * @return the bubble
     */
    private View bubble(Msg mg) {
        boolean sms = mg.xp == Db.WSMS || mg.xp == Db.WMMS;
        int fl = !mg.mine ? UiHelper.THEM : sms ? UiHelper.MSMS : UiHelper.MINE;
        int lt = !mg.mine ? UiHelper.THML : sms ? UiHelper.MSML : UiHelper.MINL;
        int tc = mg.mine ? UiHelper.onf(fl) : UiHelper.THMT;
        int td = mg.mine ? tdx() : 0;
        if (You.on && td == 0) tc = !mg.mine ? UiHelper.TEXT : sms ? You.SMS_INK : You.RCS_INK;
        if (You.on && mg.mine && td == 0) { // Messages (fork): bubble / text colors picked in Settings or for this chat
            int kind = BubbleColors.kindOf(mg.xp);
            Integer own = BubbleColors.color(ac, kind, tid);
            if (own != null) {
                fl = own;
                lt = own;
            }
            if (own != null || BubbleColors.textColor(ac, kind, tid) != null) tc = BubbleColors.shownText(ac, kind, tid);
        }
        if (td > 0) {
            int[][] tb = tints();
            fl = tb[td][0];
            lt = tb[td][1];
            tc = tb[td][2];
        }
        boolean ns = mg.body.isEmpty() && mg.uri == null;
        if (held(mg)) { // Messages (fork): a file that waits for a tap
            View hv = HeldFile.view(ac, mg.body, HeldFile.LOADING.contains(mg.key), tc);
            Drawable face = UiHelper.bubble(ac, "", fl, lt, 200 * unit, tc, 2).getBackground();
            if (BubbleStyle.timeInside(ac)) return BubbleStyle.mediaBubble(ac, face, hv, null, insideTime(mg, tc, fl));
            LinearLayout hl = UiHelper.column(ac);
            hl.setBackground(face);
            hl.setPadding(0, 0, 0, You.dp(ac, 4));
            hl.addView(hv, new LinearLayout.LayoutParams(-2, -2));
            return hl;
        }
        TextView tv = UiHelper.bubble(ac, ns ? NOSHOW : mg.body, fl, lt, 200 * unit, tc,
                mg.mine ? 1 : 2);
        if (ns && !mg.mine) tv.setTextColor(UiHelper.DIM);
        if (You.on && !ns) links(tv, tc);
        boolean inside = BubbleStyle.timeInside(ac); // Messages (fork): the time, lock and checks inside the bubble
        if (mg.rp == null && mg.uri == null) return inside ? BubbleStyle.textBubble(ac, tv, insideTime(mg, tc, fl)) : tv;
        if (inside && mg.rp == null) {
            // Messages (fork): a picture / video / file sits in a bubble frame, its caption and time under it
            Drawable frame = tv.getBackground();
            tv.setBackground(null);
            return BubbleStyle.mediaBubble(ac, frame, attView(mg, false), mg.body.isEmpty() ? null : tv, insideTime(mg, tc, fl));
        }
        if (You.on && mg.rp == null) {
            // Messages (fork): a picture / video stands on its own (rounded, no bubble
            // around it) and its caption is a bubble of its own under it. A file / voice message gets the bubble
            // look back once it loads (fillAtt), from the spare bubble background in the frame tag.
            LinearLayout cl = UiHelper.column(ac);
            cl.setGravity(mg.mine ? Gravity.END : Gravity.START);
            View av = attView(mg, false);
            av.setTag(MEDIA_BG, UiHelper.bubble(ac, "", fl, lt, 200 * unit, tc, mg.mine ? 1 : 2).getBackground());
            cl.addView(av, new LinearLayout.LayoutParams(-2, -2));
            if (!mg.body.isEmpty()) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.topMargin = You.dp(ac, 2);
                if (tv.getBackground() instanceof UiHelper.Box) // a tight corner toward the picture above
                    ((UiHelper.Box) tv.getBackground()).corner(mg.mine ? new int[]{24, 6, 24, 24} : new int[]{6, 24, 24, 24});
                cl.addView(tv, lp);
            }
            return cl;
        }
        LinearLayout cl = UiHelper.column(ac);
        cl.setBackground(tv.getBackground());
        tv.setBackground(null);
        cl.setPadding(6 * unit, 6 * unit, 6 * unit, 6 * unit);
        if (mg.rp != null) cl.addView(quote(mg.rp), new LinearLayout.LayoutParams(-1, -2));
        if (mg.uri != null) cl.addView(attView(mg, false), gap(-2, mg.rp == null ? 0 : 6));
        if (!mg.body.isEmpty()) {
            tv.setPadding(2 * unit, 6 * unit, 2 * unit, 0);
            cl.addView(tv);
        }
        if (inside) { // Messages (fork): a reply keeps the time line inside too
            BubbleStyle.roundAll(cl);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.gravity = Gravity.END;
            tp.topMargin = You.dp(ac, 4);
            tp.setMarginEnd(You.dp(ac, 4));
            cl.addView(insideTime(mg, tc, fl), tp);
        }
        return cl;
    }

    /** Messages (fork): true for a received file that waits for a tap (see HeldFile). */
    private boolean held(Msg mg) {
        return !mg.mine && mg.uri == null && heldKeys.contains(mg.key);
    }

    /** Messages (fork): the keys of the messages whose file waits for a tap, as of the last read of the chat. */
    private java.util.Set<String> heldKeys = Collections.emptySet();

    /** Messages (fork): the time line inside a bubble (Classic bubble style): lock, time, check marks. */
    private View insideTime(Msg mg, int ink, int fill) {
        return BubbleStyle.timeLine(ac, time(mg.ts), mg.xp == Db.WMLS || mg.xp == Db.WETF, insideChecks(mg), ink, fill);
    }

    /**
     * Messages (fork): the check marks inside one of my bubbles: 1 sent, 2 delivered, 3 read, 0 none (theirs,
     * sending, failed, or a text while the SMS/MMS receipts setting is off).
     */
    private int insideChecks(Msg mg) {
        if (!mg.mine || busy.contains(mg.key) || mg.st == SENDING || mg.st == FAILED) return 0;
        if ((mg.xp == Db.WSMS || mg.xp == Db.WMMS) && !ac.getSharedPreferences(Cid.PRF, 0).getBoolean("sms_receipts", false)) return 0;
        return mg.st == READ ? 3 : mg.st == DELIVERED ? 2 : mg.st == SENT ? 1 : 0;
    }

    /**
     * Builds the quote block of a reply.
     * @param rp the row key of the target
     * @return the block on the deep face
     */
    private View quote(String rp) {
        Msg tg = keys.get(rp);
        TextView a = UiHelper.line(ac, tg == null ? "Reply" : who(tg), UiHelper.LINK, true);
        TextView b = UiHelper.line(ac, tg == null ? "Original message not found." : preview(tg), UiHelper.DIM, false);
        a.setMaxWidth(176 * unit);
        b.setMaxWidth(176 * unit);
        LinearLayout q = UiHelper.column(ac, a, b);
        q.setBackgroundColor(UiHelper.DEEP);
        q.setPadding(6 * unit, 2 * unit, 6 * unit, 2 * unit);
        return q;
    }

    /**
     * Names the sender of a message.
     * @param mg the message
     * @return You, the contact name, or the thread title
     */
    private String who(Msg mg) {
        return mg.mine ? "You" : mg.sender != null ? host.name(mg.sender) : group ? "Unknown sender" : ttl;
    }

    /**
     * Gives the one line preview of a message.
     * @param mg the message
     * @return the text, or Attachment when it has no text
     */
    private static String preview(Msg mg) {
        return !mg.body.isEmpty() ? mg.body : mg.uri == null ? NOSHOW : "Attachment";
    }

    /**
     * Builds the reaction badge: up to three emoji, then the total when above 1.
     * @param rc emoji to count, oldest first
     * @return the badge
     */
    private TextView badge(Map<String, Integer> rc) {
        StringBuilder sb = new StringBuilder();
        int n = 0, k = 0;
        for (Map.Entry<String, Integer> en : rc.entrySet()) {
            if (k++ < 3) sb.append(en.getKey());
            n += en.getValue();
        }
        if (n > 1) sb.append(' ').append(n);
        TextView tv = UiHelper.text(ac, sb, UiHelper.TEXT, false);
        tv.setFontFeatureSettings("tnum");
        tv.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.BORDER, UiHelper.GROUND, false));
        tv.setPadding(4 * unit, unit, 4 * unit, unit);
        You.reaction(tv);
        tv.setContentDescription("Reactions " + sb);
        return tv;
    }

    /**
     * Builds the chip that copies a one time code. The label reads Copied for 2 seconds.
     * @param code the code
     * @return the chip
     */
    private View otp(String code) {
        String lb = "Copy " + code;
        UiHelper.Press[] ch = new UiHelper.Press[1];
        ch[0] = UiHelper.chip(ac, lb, UiHelper.PRIMARY, UiHelper.LINK, () -> {
            clip(ClipData.newPlainText("Code", code), true);
            ch[0].setMinWidth(ch[0].getWidth());
            ch[0].setText("Copied");
            ch[0].postDelayed(() -> ch[0].setText(lb), 2000);
        });
        ch[0].setFontFeatureSettings("tnum");
        return ch[0];
    }

    /**
     * Puts a clip on the clipboard.
     * @param cd   the clip
     * @param sens true to mark it sensitive, so the system hides its preview
     */
    private void clip(ClipData cd, boolean sens) {
        if (sens) {
            PersistableBundle pb = new PersistableBundle();
            pb.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            cd.getDescription().setExtras(pb);
        }
        ac.getSystemService(ClipboardManager.class).setPrimaryClip(cd);
    }

    /**
     * Tells if a message is a sent direct RCS message that waits for its delivered receipt.
     * @param mg the message
     * @return true for a mine, sent, direct RCS / legacy encrypted message
     */
    private boolean rcsd(Msg mg) {
        return mg.mine && !group && (mg.xp == Db.WRCS || mg.xp == Db.WETF || mg.xp == Db.WMLS) && mg.st == SENT && !busy.contains(mg.key);
    }

    /**
     * Tells if a sent RCS message waits for its delivered receipt for 5 min or more (Bugle ux_hint_while_delivering_timeout_ms).
     * @param mg the message
     * @return true to show the not delivered hint
     */
    private boolean slow(Msg mg) {
        return rcsd(mg) && System.currentTimeMillis() - mg.ts >= SLOW && late.contains(mg.key);
    }

    /**
     * Opens the options of a sent RCS message that isn't delivered yet.
     * @param mg the message
     */
    private void fall(Msg mg) {
        boolean ok = host.line(tid) >= 0;
        UiHelper.choose(ac, "Not delivered yet", new String[]{ok ? "Send as text (SMS/MMS)" : "No SMS/MMS connection"}, -1,
                ix -> {
                    if (ok) alt(mg);
                });
    }

    /**
     * Sends a sent RCS message as SMS / MMS on a worker. A failure shows its raw result.
     * @param mg the message
     */
    private void alt(Msg mg) {
        if (!busy.add(mg.key)) return;
        refresh();
        job(() -> {
            String res = host.text(tid, mg.key);
            return Later.sent(res) && !res.contains(RcsAuto.ESAV) ? null : res;
        }, res -> {
            busy.remove(mg.key);
            shown(res);
            refresh();
        });
    }

    /**
     * Builds the time line under a bubble. My messages add Sending, the retry text, or the
     * receipt marks on the latest one.
     * @param mg the message
     * @return the line
     */
    private View meta(Msg mg) {
        LinearLayout rw = UiHelper.across(ac);
        if (photoBg) {
            rw.setBackground(new UiHelper.Box(ac, UiHelper.DEEP, 0, 0, false));
            rw.setPadding(6 * unit, 2 * unit, 6 * unit, 2 * unit);
        }
        String tm = time(mg.ts);
        TextView tt = UiHelper.text(ac, tm, UiHelper.DIM, false);
        tt.setFontFeatureSettings("tnum");
        // Messages (fork): in the Material look, times and locks show when the chat is swiped left (TimeSwipe),
        // so this line keeps only the status words
        if (!You.on) rw.addView(tt);
        if (host.starred(mg.key)) {
            View sv = UiHelper.glyphView(ac, "star", UiHelper.WARNING, 1);
            if (rw.getChildCount() > 0) ((LinearLayout.LayoutParams) sv.getLayoutParams()).setMarginStart(8 * unit);
            rw.addView(sv);
        }
        if (!mg.mine) {
            You.meta(rw);
            return rw;
        }
        if (!You.on && mg.wire != null && !mg.wire.isEmpty() && (mg.xp == Db.WSMS || mg.xp == Db.WMMS)) {
            rw.addView(UiHelper.text(ac, mg.xp == Db.WSMS ? "Resent as SMS" : "Resent as MMS", UiHelper.DIM, false), inset(rw.getChildCount() == 0 ? 0 : 8));
        }
        int st = busy.contains(mg.key) ? SENDING : mg.st;
        if (You.on && st == SENDING) {
            // Messages (fork): no words while sending (the bubble is dimmed); check marks show sent / delivered / read
        } else if (st == SENDING || st == FAILED) {
            boolean fl = st == FAILED;
            rw.addView(UiHelper.text(ac, fl ? "Not sent. Tap to retry." : "Sending", fl ? UiHelper.ERROR : UiHelper.DIM, false),
                    inset(rw.getChildCount() == 0 ? 0 : 8));
            if (fl) {
                rw.setMinimumHeight(24 * unit);
                rw.setOnClickListener(vw -> retry(mg));
            }
        } else if (slow(mg)) {
            rw.addView(UiHelper.text(ac, "Not delivered yet, tap for options", UiHelper.DIM, false), inset(rw.getChildCount() == 0 ? 0 : 8));
            rw.setMinimumHeight(24 * unit);
            rw.setOnClickListener(vw -> fall(mg));
        } else if (You.on) {
            // Messages (fork): Sent / Delivered / Read, then check marks, under the newest message when it's yours
            int receipt = receiptState(mg);
            if (receipt == 0) {
                You.meta(rw);
                return rw;
            }
            String sl = receipt == 3 ? "Read" : receipt == 2 ? "Delivered" : "Sent";
            tt.setText(sl);
            rw.setGravity(Gravity.CENTER_VERTICAL);
            rw.addView(tt);
            if (!BubbleStyle.timeInside(ac)) { // Messages (fork): Classic-style bubbles carry their own check marks
                View marks = You.receipt(ac, receipt); // the word, then the check marks on its right
                ((LinearLayout.LayoutParams) marks.getLayoutParams()).setMarginStart(You.dp(ac, 4));
                rw.addView(marks);
            }
            rw.setContentDescription(sl);
        } else if (mg.key.equals(lastMine) && st >= SENT && st <= READ) {
            boolean rd = st == READ;
            View mk = UiHelper.marks(ac, rd ? "read" : "sent", st == SENT ? 1 : 2, 4, rd ? UiHelper.LINK : UiHelper.DIM,
                    UiHelper.DEEP, 1);
            ((LinearLayout.LayoutParams) mk.getLayoutParams()).setMarginStart(8 * unit);
            rw.addView(mk);
            rw.setContentDescription(tm + ", " + (rd ? "Read" : st == DELIVERED ? "Delivered" : "Sent"));
        }
        You.meta(rw);
        return rw;
    }

    /** Messages (fork): the largest picture / video thumbnail in a chat, in dp. */
    private static final int MEDIA_W = 260, MEDIA_H = 320;
    /** Messages (fork): view tag w/ the spare bubble background of a media frame. */
    static final int MEDIA_BG = 0x7f0f0031;

    /**
     * Builds the attachment part of a bubble. The space holds the last known size (or a tile size) until the file loads.
     * @param mg  the message
     * @param stk true for a sticker with no bubble
     * @return the frame
     */
    private View attView(Msg mg, boolean stk) {
        FrameLayout bx = new FrameLayout(ac);
        boolean yo = You.on && !stk; // Messages (fork): full-resolution media in px, not style pixels
        int mx = yo ? You.dp(ac, MEDIA_H) : stk ? 120 : 176;
        String ak = mx + ":" + mg.uri;
        int[] sz = asz.get(ak);
        bx.setMinimumWidth(sz == null ? yo ? You.dp(ac, 200) : 176 * unit : sz[0]);
        bx.setMinimumHeight(sz == null ? yo ? You.dp(ac, 150) : 44 * unit : sz[1]);
        bx.addOnLayoutChangeListener((vw, lf, tp, rt, bt, ol, ot, or, ob) -> {
            if (hold == null && bx.getChildCount() > 0) asz.put(ak, new int[]{rt - lf, bt - tp});
        });
        att(mg.uri, mx, at -> fillAtt(bx, mg, at, stk));
        return bx;
    }

    /**
     * Gives what one attachment holds, from the cache or from a worker.
     * @param us   the uri text
     * @param max  the longest image side, in style pixels
     * @param done runs on the main thread with the result, which may carry an error
     */
    private void att(String us, int max, Consumer<Att> done) {
        String ck = max + ":" + us;
        Att at = atts.get(ck);
        if (at != null) {
            done.accept(at);
            return;
        }
        WORK.execute(() -> {
            Att a = new Att();
            try {
                a.load(ac, us, max);
            } catch (IOException | RuntimeException ex) {
                a.error = ex.toString();
            }
            MAIN.post(() -> {
                if (a.error == null) {
                    atts.put(ck, a);
                    abad.remove(us);
                } else {
                    abad.add(us);
                }
                done.accept(a);
            });
        });
    }

    /**
     * Fills an attachment frame: an image, a video frame w/ a play mark, a voice row with play, or a file tile.
     * @param bx  the frame
     * @param mg  the message
     * @param at  what the file holds
     * @param stk true for a sticker
     */
    private void fillAtt(FrameLayout bx, Msg mg, Att at, boolean stk) {
        bx.setMinimumWidth(0);
        bx.setMinimumHeight(0);
        if (You.on && !stk) {
            View mv = You.media(ac, at.image, at.an, at.still, at.length, MEDIA_W, MEDIA_H);
            if (mv != null) {
                if (BubbleStyle.timeInside(ac)) BubbleStyle.frameMedia(ac, mv); // Messages (fork): inside a bubble frame
                bx.addView(mv);
                BubbleStyle.applyJoin(bx); // Messages (fork): Minimal style, joins the run's other bubbles
                if (bx.isAttachedToWindow()) Motion.mediaLoaded(mv); // Messages (fork): loaded late, fades in
                bx.setContentDescription((at.still != null ? "Video " : "Photo ") + at.name);
                return;
            }
            Object bg = bx.getTag(MEDIA_BG);
            if (bg instanceof Drawable) {
                bx.setBackground((Drawable) bg);
                bx.setPadding(You.dp(ac, 12), You.dp(ac, 10), You.dp(ac, 16), You.dp(ac, 10));
            }
        }
        View im = pic(at, true);
        if (im != null) {
            bx.addView(im, new FrameLayout.LayoutParams(im.getLayoutParams().width, im.getLayoutParams().height));
            bx.setContentDescription(stk ? "Sticker" : "Photo " + at.name);
            return;
        }
        if (at.still != null) {
            View sv = sharp(ac, at.still, at.max);
            bx.addView(sv, new FrameLayout.LayoutParams(sv.getLayoutParams().width, sv.getLayoutParams().height));
            View gv = UiHelper.glyphView(ac, "chevron", UiHelper.TEXT, 1);
            FrameLayout pm = new FrameLayout(ac);
            pm.setBackground(new UiHelper.Box(ac, UiHelper.DEEP, 0, 0, false));
            pm.addView(gv, new FrameLayout.LayoutParams(gv.getLayoutParams().width, gv.getLayoutParams().height, Gravity.CENTER));
            bx.addView(pm, new FrameLayout.LayoutParams(32 * unit, 32 * unit, Gravity.CENTER));
            bx.setContentDescription("Video " + at.name);
            return;
        }
        if (at.error != null || !at.type.startsWith("audio/")) {
            bx.addView(fileTile(at));
            BubbleStyle.applyJoin(bx); // Messages (fork)
            return;
        }
        Uri ur = Uri.parse(mg.uri);
        UiHelper.Press[] pl = new UiHelper.Press[1];
        boolean pg = mg.uri.equals(playUri);
        pl[0] = UiHelper.iconButton(ac, pg ? "stop" : "chevron", pg ? "Stop" : "Play", 0, UiHelper.TEXT,
                () -> play(pl[0], ur));
        if (pg) playing = pl[0];
        LinearLayout rw = UiHelper.across(ac, pl[0], new Wave(ac, mg.mine ? UiHelper.TEXT : UiHelper.DIM));
        TextView ln = UiHelper.text(ac, at.length < 0 ? "Voice message" : clock((at.length + 500) / 1000),
                mg.mine ? UiHelper.TEXT : UiHelper.DIM, false);
        ln.setFontFeatureSettings("tnum");
        rw.addView(ln, inset(8));
        bx.addView(rw);
        BubbleStyle.applyJoin(bx); // Messages (fork)
    }

    /**
     * Adds the drag to reply (RCS rows) and the drag-to-react (open hold layer) to a bubble frame.
     * @param wp the bubble frame
     * @param rg the reply glyph
     * @param mg the message
     */
    private void touch(FrameLayout wp, View rg, Msg mg) {
        int sl = ViewConfiguration.get(ac).getScaledTouchSlop(), far = 64 * unit, cap = 96 * unit, show = 24 * unit;
        UiHelper.Glyph gl = (UiHelper.Glyph) rg.getBackground();
        boolean rp = rply(mg);
        float[] st = new float[3];
        wp.setOnTouchListener((vw, ev) -> {
            int am = ev.getActionMasked();
            if (am == MotionEvent.ACTION_DOWN) {
                st[0] = dwn[0] = ev.getRawX();
                st[1] = dwn[1] = ev.getRawY();
                st[2] = 0;
                return false;
            }
            if (hold != null && st[2] == 0) return hold.drag(ev);
            if (am == MotionEvent.ACTION_MOVE) {
                float dx = ev.getRawX() - st[0], dy = ev.getRawY() - st[1];
                if (st[2] == 0) {
                    if (!rp || dx < sl || dx < 2 * Math.abs(dy)) return false;
                    st[2] = 1;
                    st[0] += sl;
                    MotionEvent ce = MotionEvent.obtain(ev);
                    ce.setAction(MotionEvent.ACTION_CANCEL);
                    vw.onTouchEvent(ce);
                    ce.recycle();
                    vw.getParent().requestDisallowInterceptTouchEvent(true);
                }
                int tx = Math.round(Math.max(0, Math.min(cap, ev.getRawX() - st[0])));
                vw.setTranslationX(tx);
                rg.setAlpha(tx >= show ? 1f : 0f);
                gl.color(tx >= far ? UiHelper.TEXT : UiHelper.DIM);
                return true;
            }
            if ((am != MotionEvent.ACTION_UP && am != MotionEvent.ACTION_CANCEL) || st[2] == 0) return false;
            st[2] = 0;
            float t0 = vw.getTranslationX();
            if (am == MotionEvent.ACTION_UP && t0 >= far) {
                vw.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                reply(mg.key);
            }
            UiHelper.tween(UiHelper.FAST, f -> {
                long tx = Math.round(t0 * (1 - f));
                vw.setTranslationX(tx);
                rg.setAlpha(tx >= show ? 1f : 0f);
            });
            return true;
        });
    }

    /**
     * Runs a tap on a bubble. A failed message sends again, and a file or a photo opens in
     * its viewer.
     * @param mg the message
     */
    private void tap(Msg mg) {
        if (mg.mine && mg.st == FAILED && !busy.contains(mg.key)) {
            retry(mg);
            return;
        }
        if (slow(mg)) {
            fall(mg);
            return;
        }
        if (held(mg)) { // Messages (fork): downloads the file now
            HeldFile.download(ac, mg.key, er -> {
                if (!on) return;
                if (er != null) host.notice(er);
                refresh();
            });
            refresh();
            return;
        }
        if (mg.uri == null || sticker(ac, mg.uri)) return;
        Uri ur = Uri.parse(mg.uri);
        Att at = atts.get("176:" + mg.uri);
        if (at != null) {
            see(ur, at.type);
            return;
        }
        WORK.execute(() -> {
            String ty = ac.getContentResolver().getType(ur);
            MAIN.post(() -> {
                if (on) see(ur, ty);
            });
        });
    }

    /**
     * Opens a file in its viewer, except for audio, which plays in the row, and video, which plays in the video layer.
     * @param ur the uri
     * @param ty the media type, or null
     */
    private void see(Uri ur, String ty) {
        if (ty != null && ty.startsWith("audio/")) return;
        if (ty != null && ty.startsWith("video/")) {
            vopn(ur);
            return;
        }
        if (ty != null && ty.startsWith("image/")) {
            iopn(ur);
            return;
        }
        go(new Intent(Intent.ACTION_VIEW).setDataAndType(ur, ty).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), -1);
    }

    /**
     * Opens the video layer over the thread and plays a video.
     * @param ur the video uri
     */
    private void vopn(Uri ur) {
        vshut();
        if (player != null) play(null, null);
        if (panel != 0) open(0);
        ac.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        VideoView vv = new VideoView(ac);
        boolean[] st = {true};
        UiHelper.Press[] pp = new UiHelper.Press[1];
        pp[0] = UiHelper.iconButton(ac, "pause", "Pause", UiHelper.PRIMARY, UiHelper.LINK, () -> {
            st[0] = !st[0];
            if (st[0]) vv.start();
            else vv.pause();
            mark(pp[0], st[0] ? "pause" : "chevron", st[0] ? "Pause" : "Play");
        });
        vv.setOnCompletionListener(mp -> {
            st[0] = false;
            mark(pp[0], "chevron", "Play");
        });
        vv.setOnErrorListener((mp, wh, ex) -> {
            host.notice("error playing the video: MediaPlayer error " + wh + ", extra " + ex);
            root.post(() -> {
                if (vvw == vv) vshut();
            });
            return true;
        });
        vv.getHolder().addCallback(new SurfaceHolder.Callback() {
            /**
             * Does nothing.
             * @param sh the surface holder
             */
            @Override
            public void surfaceCreated(SurfaceHolder sh) {
            }

            /**
             * Does nothing.
             * @param sh the surface holder
             * @param fm the pixel format
             * @param wd the width
             * @param ht the height
             */
            @Override
            public void surfaceChanged(SurfaceHolder sh, int fm, int wd, int ht) {
            }

            /**
             * Shows the play glyph while the layer is open, since the video stops when its surface goes away.
             * @param sh the surface holder
             */
            @Override
            public void surfaceDestroyed(SurfaceHolder sh) {
                if (vvw != vv) return;
                st[0] = false;
                mark(pp[0], "chevron", "Play");
            }
        });
        vv.setVideoURI(ur);
        vv.start();
        FrameLayout fv = new FrameLayout(ac);
        fv.addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        LinearLayout cr = UiHelper.across(ac, pp[0]);
        cr.setGravity(Gravity.CENTER);
        cr.setPadding(0, 8 * unit, 0, 16 * unit);
        LinearLayout cl = UiHelper.column(ac);
        cl.setBackgroundColor(UiHelper.DEEP);
        cl.setClickable(true);
        cl.addView(UiHelper.bar(ac, this::vshut, "Close video", null, "Video"), new LinearLayout.LayoutParams(-1, -2));
        cl.addView(fv, new LinearLayout.LayoutParams(-1, 0, 1f));
        cl.addView(cr, new LinearLayout.LayoutParams(-1, -2));
        vvw = vv;
        vly = cl;
        root.addView(cl, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /** Stops the video and closes the video layer. */
    private void vshut() {
        if (vly == null) return;
        View ly = vly;
        vvw.stopPlayback();
        vvw = null;
        vly = null;
        root.removeView(ly);
    }

    /**
     * Opens an image over the thread, with pinch to zoom, drag to pan, and double tap to fit.
     * @param ur the image uri
     */
    private void iopn(Uri ur) {
        if (ily != null) ishut();
        if (panel != 0) open(0);
        ac.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        android.widget.ImageView iv = new android.widget.ImageView(ac);
        iv.setScaleType(android.widget.ImageView.ScaleType.MATRIX);
        FrameLayout fv = new FrameLayout(ac);
        fv.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout cl = UiHelper.column(ac);
        cl.setBackgroundColor(UiHelper.DEEP);
        cl.setClickable(true);
        cl.addView(UiHelper.bar(ac, this::ishut, "Close image", null, "Image"), new LinearLayout.LayoutParams(-1, -2));
        cl.addView(fv, new LinearLayout.LayoutParams(-1, 0, 1f));
        ily = cl;
        root.addView(cl, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
        Chat.WORK.execute(() -> {
            Bitmap bm;
            try {
                bm = decode(ac, ur, 4096);
            } catch (IOException | RuntimeException ex) {
                ac.runOnUiThread(() -> {
                    if (ily != cl) return;
                    ishut();
                    host.notice("error opening the image: " + ex);
                });
                return;
            }
            ac.runOnUiThread(() -> {
                if (ily != cl) return;
                iv.setImageBitmap(bm);
                fv.post(() -> zoom(iv, fv, bm));
            });
        });
    }

    /**
     * Wires pinch, pan, and double tap on the open image.
     * @param iv the image view
     * @param fv the frame that holds it
     * @param bm the decoded image
     */
    private void zoom(android.widget.ImageView iv, FrameLayout fv, Bitmap bm) {
        android.graphics.Matrix m = new android.graphics.Matrix();
        float base = Math.min(fv.getWidth() / (float) bm.getWidth(), fv.getHeight() / (float) bm.getHeight());
        float[] sc = {base};
        setfit(m, iv, fv, bm, base);
        android.view.ScaleGestureDetector sg = new android.view.ScaleGestureDetector(ac,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    /**
                     * Scales the image around the pinch, between the fit size and six times it.
                     * @param d the detector
                     * @return true
                     */
                    @Override
                    public boolean onScale(android.view.ScaleGestureDetector d) {
                        float f = d.getScaleFactor();
                        float ns = sc[0] * f;
                        if (ns < base) f = base / sc[0];
                        else if (ns > base * 6f) f = base * 6f / sc[0];
                        sc[0] = sc[0] * f;
                        m.postScale(f, f, d.getFocusX(), d.getFocusY());
                        iv.setImageMatrix(m);
                        return true;
                    }
                });
        android.view.GestureDetector gd = new android.view.GestureDetector(ac,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    /**
                     * Pans the image by the drag.
                     * @param e1 the first event
                     * @param e2 the current event
                     * @param dx the x distance
                     * @param dy the y distance
                     * @return true
                     */
                    @Override
                    public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                        m.postTranslate(-dx, -dy);
                        iv.setImageMatrix(m);
                        return true;
                    }

                    /**
                     * Fits the image again on a double tap.
                     * @param e the tap event
                     * @return true
                     */
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        sc[0] = base;
                        setfit(m, iv, fv, bm, base);
                        return true;
                    }
                });
        iv.setOnTouchListener((vw, e) -> {
            sg.onTouchEvent(e);
            if (!sg.isInProgress()) gd.onTouchEvent(e);
            return true;
        });
    }

    /**
     * Centers the image at the fit size.
     * @param m    the matrix to set
     * @param iv   the image view
     * @param fv   the frame that holds it
     * @param bm   the image
     * @param base the fit scale
     */
    private void setfit(android.graphics.Matrix m, android.widget.ImageView iv, FrameLayout fv, Bitmap bm, float base) {
        m.reset();
        m.postScale(base, base);
        m.postTranslate((fv.getWidth() - bm.getWidth() * base) / 2f, (fv.getHeight() - bm.getHeight() * base) / 2f);
        iv.setImageMatrix(m);
    }

    /** Closes the image layer. */
    private void ishut() {
        if (ily == null) return;
        View ly = ily;
        ily = null;
        root.removeView(ly);
    }

    /**
     * Opens the hold layer for one message, unless one is open.
     * @param mg the message
     * @param wp the bubble frame in the list
     */
    private void lift(Msg mg, FrameLayout wp) {
        if (hold != null) return;
        if (panel != 0) open(0);
        hold = new Hold(mg, wp);
        wp.getParent().requestDisallowInterceptTouchEvent(true);
    }

    /**
     * Builds the copy of a message for the hold layer: the bubble frame and the time line.
     * @param mg the message
     * @return the copy
     */
    private LinearLayout copy(Msg mg) {
        LinearLayout cl = UiHelper.column(ac);
        cl.addView(stack(mg), new LinearLayout.LayoutParams(-2, -2));
        cl.setGravity(mg.mine ? Gravity.END : Gravity.START);
        cl.setClipChildren(false);
        View statusLine = meta(mg);
        if (((ViewGroup) statusLine).getChildCount() > 0) cl.addView(statusLine, gap(-2, 4)); // Messages (fork)
        cl.setClickable(true);
        return cl;
    }

    /**
     * Sets or clears the reply target and shows the keyboard for a new target.
     * @param key the row key, or "" to clear
     */
    private void reply(String key) {
        reply = key;
        host.replyDraft(tid, key);
        strips();
        if (key.isEmpty()) return;
        if (panel != 0) open(0);
        field.requestFocus();
        ac.getSystemService(InputMethodManager.class).showSoftInput(field, 0);
    }

    /**
     * Stars or unstars a message, then redraws the list.
     * @param mg the message
     */
    private void star(Msg mg) {
        host.star(mg.key, !host.starred(mg.key));
        refresh();
    }

    /**
     * Hides a message and offers Undo. With no Undo, the delete runs on a worker.
     * @param mg the message
     */
    private void delete(Msg mg) {
        gone.add(mg.key);
        refresh();
        undo(notes, "Message deleted.", () -> {
            gone.remove(mg.key);
            refresh();
        }, () -> job(() -> host.delete(mg.key) == 0 ? "Message not deleted. No row has the key " + mg.key + "." : null, res -> {
            gone.remove(mg.key);
            shown(res);
            refresh();
        }));
    }

    /**
     * Shows the details of one message: the time with its zone, the sender, the transport
     * and the state.
     * @param mg the message
     */
    private void info(Msg mg) {
        LinearLayout bd = UiHelper.column(ac);
        String pt = DateFormat.is24HourFormat(ac) ? "EEE, MMM d, yyyy, H:mm zzz" : "EEE, MMM d, yyyy, h:mm a zzz";
        String[] sn = {"No state", "Sending", "Sent", "Delivered", "Read", "Not sent"};
        pair(bd, "Time", DateTimeFormatter.ofPattern(pt, Locale.getDefault())
                .format(Instant.ofEpochMilli(mg.ts).atZone(ZoneId.systemDefault())));
        if (!mg.mine) pair(bd, "From", mg.sender == null || who(mg).equals(Contacts.fmt(mg.sender)) ? who(mg) : who(mg) + " (" + Contacts.fmt(mg.sender) + ")");
        pair(bd, "Transport", Db.wnm(mg.xp));
        pair(bd, "State", !mg.mine ? mg.unread ? "Unread" : "Read" : mg.st >= 0 && mg.st < sn.length ? sn[mg.st] : "State " + mg.st);
        UiHelper.panel(ac, "Message details", bd, new String[]{"Close"}, n -> true);
    }

    /**
     * Adds one label and value line to a column.
     * @param bd the column
     * @param lb the label
     * @param vl the value
     */
    private void pair(LinearLayout bd, String lb, String vl) {
        LinearLayout rw = UiHelper.across(ac, UiHelper.text(ac, lb, UiHelper.DIM, false));
        rw.setGravity(Gravity.TOP);
        TextView tv = UiHelper.text(ac, vl, UiHelper.TEXT, false);
        tv.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginStart(8 * unit);
        rw.addView(tv, lp);
        bd.addView(rw, gap(-1, bd.getChildCount() == 0 ? 0 : 4));
    }

    /**
     * Copies a message. A message with a one time code goes to the clipboard as sensitive.
     * @param mg the message
     */
    private void copyMessage(Msg mg) {
        boolean tx = !mg.body.isEmpty() || mg.uri == null;
        ClipData cd = tx ? ClipData.newPlainText("Message", mg.body)
                : ClipData.newUri(ac.getContentResolver(), "Attachment", Uri.parse(mg.uri));
        clip(cd, tx && host.otp(mg.body) != null);
    }

    /**
     * Adds or removes my reaction on a worker.
     * @param mg     the message
     * @param em     the emoji
     * @param remove true to remove it
     */
    private void react(Msg mg, String em, boolean remove) {
        job(() -> host.react(tid, mg.key, mg.wire, em, mg.body, remove), res -> {
            if (!Later.sent(res) && !res.matches("reaction (sent|removed), grpc-status 0")) host.notice(res);
            refresh();
        });
    }

    /**
     * The hold layer. A copy of the held bubble grows by its padding and its font size,
     * moves toward the vertical center and the other rows push away. A scrim, the reaction
     * bar and the menu fade in. Close runs the reverse.
     */
    private final class Hold {
        private final Msg msg;
        private final View row, menu;
        private final LinearLayout bar;
        private final FrameLayout layer = new FrameLayout(ac);
        private final View scrim = new View(ac);
        private final LinearLayout copy;
        private final List<TextView> texts = new ArrayList<>();
        private final List<int[]> sizes = new ArrayList<>();
        private final List<View> boxes = new ArrayList<>();
        private final List<int[]> pads = new ArrayList<>();
        private final float startX, startY, shift, up, down, ox, oy;
        private ValueAnimator anim;
        private float eased;
        private int hix = -1;
        private boolean closing, esc;

        /**
         * Opens the layer over the screen and starts the motion.
         * @param mg the held message
         * @param wp the bubble frame in the list
         */
        Hold(Msg mg, FrameLayout wp) {
            msg = mg;
            ox = dwn[0];
            oy = dwn[1];
            View rw = wp;
            while (rw.getParent() != rows) rw = (View) rw.getParent();
            row = rw;
            View bv = wp.getChildAt(0);
            int[] ra = new int[2], wa = new int[2], la = new int[2];
            root.getLocationInWindow(ra);
            wp.getLocationInWindow(wa);
            list.getLocationInWindow(la);
            startX = wa[0] - ra[0] + bv.getLeft() + bv.getWidth() / 2f;
            startY = wa[1] - ra[1] + bv.getTop() + bv.getHeight() / 2f;
            copy = copy(mg);
            collect(((ViewGroup) copy.getChildAt(0)).getChildAt(0));
            bar = reactions();
            String ct = mg.body.isEmpty() ? "Copy" : "Copy text";
            String sr = host.starred(mg.key) ? "Unstar" : "Star";
            menu = UiHelper.menu(ac, rply(mg) ? new String[]{"Reply", ct, "Forward", sr, "Delete", "Info"}
                    : new String[]{ct, "Forward", sr, "Delete", "Info"}, this::pick);
            int un = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            bar.measure(un, un);
            menu.measure(un, un);
            copy.measure(un, un);
            float gw = bv.getHeight() / 8f, hh = (bv.getHeight() + gw) / 2f;
            float tail = copy.getMeasuredHeight() - ((ViewGroup) copy.getChildAt(0)).getChildAt(0).getMeasuredHeight();
            float above = bar.getMeasuredHeight() + 8 * unit, below = tail + 8 * unit + menu.getMeasuredHeight();
            float lb = la[1] - ra[1] + list.getHeight() - 8 * unit, lt = la[1] - ra[1] + 8 * unit;
            float d = ((la[1] - ra[1] + lb) / 2f - startY) / 4f;
            if (startY + d + hh + below > lb) d = lb - below - hh - startY;
            if (startY + d - hh - above < lt) d = lt + above + hh - startY;
            shift = d;
            up = Math.max(0, above + gw / 2f - d);
            down = Math.max(0, d + gw / 2f + 8 * unit + menu.getMeasuredHeight());
            layer.setClickable(true);
            layer.setOnClickListener(vw -> shut());
            scrim.setBackgroundColor(UiHelper.DEEP);
            scrim.setAlpha(0f);
            layer.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
            for (View vw : new View[]{copy, bar, menu}) {
                layer.addView(vw, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
            }
            bar.setAlpha(0f);
            menu.setAlpha(0f);
            layer.addOnLayoutChangeListener((vw, lf, tp, rt, bt, ol, ot, or, ob) -> place());
            root.addView(layer, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
            row.setVisibility(View.INVISIBLE);
            anim = UiHelper.tween(UiHelper.FAST, f -> step((float) f));
        }

        /**
         * Stores the text sizes and paddings of the bubble parts that grow.
         * @param vw a part of the bubble
         */
        private void collect(View vw) {
            if (vw.getPaddingLeft() + vw.getPaddingTop() + vw.getPaddingRight() + vw.getPaddingBottom() > 0) {
                boxes.add(vw);
                pads.add(new int[]{vw.getPaddingLeft(), vw.getPaddingTop(), vw.getPaddingRight(), vw.getPaddingBottom()});
            }
            if (vw instanceof TextView) {
                TextView tv = (TextView) vw;
                texts.add(tv);
                sizes.add(new int[]{Math.round(tv.getTextSize()), tv.getLineHeight(), tv.getMaxWidth()});
            }
            if (vw instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) vw;
                for (int n = 0; n < vg.getChildCount(); n++) collect(vg.getChildAt(n));
            }
        }

        /**
         * Draws one step of the motion.
         * @param f the eased fraction, 0 closed and 1 open
         */
        private void step(float f) {
            eased = f;
            float k = You.on ? 1 : 1 + f / 8f;
            scrim.setAlpha((You.on ? .18f : .5f) * f);
            for (int n = 0; n < texts.size(); n++) {
                TextView tv = texts.get(n);
                int[] sz = sizes.get(n);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.round(sz[0] * k));
                tv.setLineHeight(Math.round(sz[1] * k));
                if (sz[2] > 0) tv.setMaxWidth(Math.round(sz[2] * k));
            }
            for (int n = 0; n < boxes.size(); n++) {
                int[] pd = pads.get(n);
                boxes.get(n).setPadding(Math.round(pd[0] * k), Math.round(pd[1] * k), Math.round(pd[2] * k), Math.round(pd[3] * k));
            }
            int ix = rows.indexOfChild(row);
            for (int n = 0; n < rows.getChildCount(); n++) {
                rows.getChildAt(n).setTranslationY(n < ix ? -Math.round(up * f) : n > ix ? Math.round(down * f) : 0);
            }
            float sc = You.on ? .92f + .08f * f : .85f + .15f * f;
            for (View vw : new View[]{bar, menu}) {
                vw.setAlpha(f);
                vw.setScaleX(sc);
                vw.setScaleY(sc);
            }
            place();
        }

        /** Places the copy, the bar and the menu for the current step. */
        private void place() {
            View fr = copy.getChildAt(0), bb = ((ViewGroup) fr).getChildAt(0);
            if (bb.getWidth() == 0) return;
            int sg = msg.mine ? -1 : 1;
            float bl = Math.round(startX + (You.on ? 0 : sg * 40 * unit * eased) - bb.getWidth() / 2f);
            float bt = Math.round(startY + shift * eased - bb.getHeight() / 2f);
            float ct = bt - fr.getTop() - bb.getTop();
            copy.setTranslationX(bl - fr.getLeft() - bb.getLeft());
            copy.setTranslationY(ct);
            int lim = layer.getWidth() - 8 * unit;
            float rx = msg.mine ? bl + bb.getWidth() - bar.getWidth() : bl;
            bar.setTranslationX(Math.max(8 * unit, Math.min(lim - bar.getWidth(), rx)));
            bar.setTranslationY(bt - 8 * unit - bar.getHeight());
            bar.setPivotX(msg.mine ? bar.getWidth() : 0);
            bar.setPivotY(bar.getHeight());
            float mx = msg.mine ? bl + bb.getWidth() - menu.getWidth() : bl;
            menu.setTranslationX(Math.max(8 * unit, Math.min(lim - menu.getWidth(), mx)));
            menu.setTranslationY(ct + copy.getHeight() + 8 * unit);
            menu.setPivotX(msg.mine ? menu.getWidth() : 0);
            menu.setPivotY(0);
        }

        /**
         * Builds the reaction bar: six emoji, mine on the primary fill, and the emoji
         * glyph that opens the emoji panel.
         * @return the bar
         */
        private LinearLayout reactions() {
            String my = host.myReaction(msg.key);
            LinearLayout rb = UiHelper.across(ac);
            UiHelper.Box bx = new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.BORDER, UiHelper.GROUND, true);
            rb.setBackground(bx);
            rb.setPadding(4 * unit, 0, 4 * unit + bx.depth(), bx.depth());
            for (String em : rbar(ac)) {
                boolean me = em.equals(my);
                TextView tv = UiHelper.text(ac, em, UiHelper.TEXT, false);
                UiHelper.size(tv, 20);
                tv.setGravity(Gravity.CENTER);
                tv.setBackground(press(me ? UiHelper.PRIMARY : 0));
                tv.setContentDescription(me ? "Remove reaction " + em : "React with " + em);
                tv.setOnClickListener(vw -> {
                    shut();
                    react(msg, em, me);
                });
                rb.addView(tv, You.on ? new LinearLayout.LayoutParams(You.dp(ac, 40), You.dp(ac, 44))
                        : new LinearLayout.LayoutParams(32 * unit, 44 * unit));
                if (You.on) You.reactCell(tv, me);
            }
            UiHelper.Press mr = UiHelper.iconButton(ac, "emoji", "More reactions", 0, UiHelper.DIM, () -> {
                shut();
                pickEmoji = em -> react(msg, em, em.equals(my));
                open(2);
            });
            mr.setBackground(press(0));
            rb.addView(mr);
            You.reactBar(rb);
            return rb;
        }

        /**
         * Runs drag-to-react for a touch event from the held bubble.
         * @param ev the touch event
         * @return true to take a move, false to hand a lift / cancel on to the bubble
         */
        boolean drag(MotionEvent ev) {
            int am = ev.getActionMasked();
            float x = ev.getRawX(), y = ev.getRawY();
            esc |= Math.abs(x - ox) > 40 * unit || Math.abs(y - oy) > 40 * unit;
            int nx = esc && !closing && am != MotionEvent.ACTION_CANCEL ? cell(x, y) : -1;
            if (hix >= 0 && hix != nx) bar.getChildAt(hix).setPressed(false);
            if (am != MotionEvent.ACTION_UP && am != MotionEvent.ACTION_CANCEL) {
                if (nx >= 0 && nx != hix) {
                    bar.getChildAt(nx).setPressed(true);
                    bar.getChildAt(nx).performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                hix = nx;
                return true;
            }
            hix = -1;
            if (nx >= 0) {
                bar.getChildAt(nx).setPressed(false);
                bar.getChildAt(nx).performClick();
            }
            return false;
        }

        /**
         * Finds the bar cell under a screen point.
         * @param x the raw x
         * @param y the raw y
         * @return the cell index, or -1 when the point is out of the band / between cells
         */
        private int cell(float x, float y) {
            int[] lc = new int[2];
            bar.getLocationOnScreen(lc);
            float sx = bar.getScaleX();
            if (y < lc[1] || y > Math.max(oy + 30 * unit, lc[1] + bar.getHeight() * bar.getScaleY())) return -1;
            for (int n = 0; n < bar.getChildCount(); n++) {
                View cv = bar.getChildAt(n);
                float lf = lc[0] + cv.getLeft() * sx;
                if (x >= lf && x < lf + cv.getWidth() * sx) return n;
            }
            return -1;
        }

        /**
         * Runs one menu item after the layer starts to close.
         * @param ix the item index
         */
        private void pick(int ix) {
            if (closing) return;
            shut();
            int k4 = rply(msg) ? ix : ix + 1;
            if (k4 == 0) reply(msg.key);
            else if (k4 == 1) copyMessage(msg);
            else if (k4 == 2) host.forward(msg.body, msg.uri);
            else if (k4 == 3) star(msg);
            else if (k4 == 4) delete(msg);
            else info(msg);
        }

        /** Runs the reverse motion, then removes the layer. */
        void shut() {
            if (closing) return;
            closing = true;
            anim.cancel();
            float e0 = eased;
            anim = UiHelper.tween(UiHelper.FAST, f -> step((float) (e0 * (1 - f))));
            anim.addListener(new AnimatorListenerAdapter() {
                /**
                 * Removes the layer, restores the rows, and refreshes the list when it went stale.
                 * @param an the animator
                 */
                @Override
                public void onAnimationEnd(Animator an) {
                    root.removeView(layer);
                    for (int n = 0; n < rows.getChildCount(); n++) rows.getChildAt(n).setTranslationY(0);
                    row.setVisibility(View.VISIBLE);
                    hold = null;
                    if (stale) {
                        stale = false;
                        refresh();
                    }
                }
            });
        }
    }

    /**
     * Shows the reply preview and the attachment preview above the composer, then sets
     * the send glyph.
     */
    private void strips() {
        bars.removeAllViews();
        if (bdy) {
            TextView bt = UiHelper.line(ac, "Birthday today", UiHelper.INFO, true);
            bt.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, false));
            bt.setPadding(12 * unit, 4 * unit, 12 * unit, 4 * unit);
            bt.setMinimumHeight(46 * unit);
            bt.setGravity(Gravity.CENTER_VERTICAL);
            bars.addView(bt, gap(-1, 8));
        }
        if (subOn) {
            EditText sf = UiHelper.field(ac, "Subject");
            sf.setText(subject);
            sf.setSingleLine(true);
            sf.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    subject = e.toString();
                    host.subjDraft(tid, subject);
                }
            });
            bars.addView(strip(sf, "Remove subject", () -> {
                subject = "";
                subOn = false;
                host.subjDraft(tid, "");
                strips();
            }), gap(-1, 8));
        }
        if (!reply.isEmpty()) {
            Msg tg = keys.get(reply);
            TextView a = UiHelper.line(ac, tg == null ? "Reply" : who(tg), UiHelper.LINK, true);
            TextView b = UiHelper.line(ac, tg == null ? "Original message not found." : preview(tg), UiHelper.DIM, false);
            bars.addView(strip(UiHelper.column(ac, a, b), "Cancel reply", () -> reply("")), gap(-1, 8));
        }
        if (attach != null) {
            FrameLayout fr = new FrameLayout(ac);
            String us = attach;
            Runnable drop = () -> {
                attach = null;
                strips();
                save();
            };
            if (You.on) {
                // Messages (fork): a picture / video waits as a rounded thumbnail w/ a round
                // close button on its corner; other files keep the strip
                LinearLayout.LayoutParams lp = gap(-2, 8);
                lp.setMarginStart(You.dp(ac, 12));
                bars.addView(fr, lp);
                att(us, You.dp(ac, 112), at -> {
                    if (!us.equals(attach)) return;
                    View mv = You.media(ac, at.image, at.an, at.still, at.length, 112, 112);
                    if (mv != null) {
                        fr.addView(mv);
                        fr.addView(You.thumbClose(ac, drop));
                        fr.setContentDescription("Attached " + at.name);
                    } else {
                        bars.removeView(fr);
                        FrameLayout tf = new FrameLayout(ac);
                        tf.addView(fileTile(at));
                        bars.addView(strip(tf, "Remove attachment", drop), gap(-1, 8));
                    }
                });
                sendState();
                return;
            }
            att(us, 40, at -> {
                if (!us.equals(attach)) return;
                View im = pic(at, true);
                if (im == null && at.still != null) im = sharp(ac, at.still, at.max);
                fr.addView(im != null ? im : fileTile(at));
            });
            bars.addView(strip(fr, "Remove attachment", () -> {
                attach = null;
                strips();
                save();
            }), gap(-1, 8));
        }
        sendState();
    }

    /**
     * Builds one preview strip with a close glyph at the end.
     * @param body the content
     * @param nm   the close tooltip
     * @param shut the close action
     * @return the strip
     */
    private View strip(View body, String nm, Runnable shut) {
        LinearLayout rw = UiHelper.across(ac);
        rw.setBackground(new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, false));
        rw.setPadding(12 * unit, 4 * unit, 0, 4 * unit);
        rw.setMinimumHeight(46 * unit);
        rw.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
        rw.addView(UiHelper.iconButton(ac, "close", nm, 0, UiHelper.DIM, shut));
        return rw;
    }

    /**
     * Builds a file tile: the file glyph, or the contact glyph for a vCard, and the name.
     * A file that did not load shows its raw error.
     * @param at what the file holds
     * @return the tile
     */
    private View fileTile(Att at) {
        LinearLayout rw = UiHelper.across(ac);
        rw.setMinimumHeight(32 * unit);
        rw.addView(UiHelper.glyphView(ac, at.type.contains("vcard") ? "contact" : "file", UiHelper.TEXT, 1));
        TextView nm = at.error == null ? UiHelper.line(ac, at.name, UiHelper.TEXT, false)
                : UiHelper.text(ac, "Not loaded: " + at.error, UiHelper.TEXT, false);
        nm.setMaxWidth(160 * unit);
        rw.addView(nm, inset(8));
        return rw;
    }

    /**
     * Builds the attach panel: six tiles in two rows.
     * @return the panel
     */
    private View attachPanel() {
        String[][] ts = {{"image", "Photos"}, {"camera", "Camera"}, {"sticker", "Stickers"}, {"file", "Files"},
                {"contact", "Contact"}, {"clock", "Send later"}};
        LinearLayout cl = UiHelper.column(ac);
        cl.setGravity(Gravity.CENTER_HORIZONTAL);
        cl.setPadding(0, 16 * unit, 0, 0);
        for (int r = 0; r < 2; r++) {
            LinearLayout rw = UiHelper.across(ac);
            rw.setGravity(Gravity.TOP);
            for (int c = 0; c < 3; c++) {
                int ix = r * 3 + c;
                rw.addView(tile(ts[ix][0], ts[ix][1], ix), new LinearLayout.LayoutParams(84 * unit, -2));
            }
            cl.addView(rw, gap(-2, r == 0 ? 0 : 12));
        }
        return cl;
    }

    /**
     * Builds one attach tile: a 56 style pixel face with a glyph at twice its size and a
     * label under it.
     * @param gl the glyph name
     * @param lb the label
     * @param ix the tile index
     * @return the tile
     */
    private View tile(String gl, String lb, int ix) {
        UiHelper.Press pb = new UiHelper.Press(ac);
        UiHelper.Box bx = new UiHelper.Box(ac, UiHelper.RAISED, UiHelper.BORDER, UiHelper.GROUND, true);
        pb.setBackground(bx);
        pb.glyph(new UiHelper.Glyph(ac, gl, UiHelper.TEXT, 2), UiHelper.TEXT, UiHelper.TEXT);
        pb.setContentDescription(lb);
        pb.setPadding(0, 0, 0, 0);
        pb.setOnClickListener(vw -> tileTap(ix));
        int sd = 56 * unit + bx.depth();
        LinearLayout cl = UiHelper.column(ac);
        cl.setGravity(Gravity.CENTER_HORIZONTAL);
        cl.addView(pb, new LinearLayout.LayoutParams(sd, sd));
        TextView tv = UiHelper.text(ac, lb, UiHelper.TEXT, false);
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cl.addView(tv, gap(-2, 4));
        return cl;
    }

    /**
     * Runs one attach tile.
     * @param ix 0 photos, 1 camera, 2 stickers, 3 files, 4 contact, 5 send later
     */
    private void tileTap(int ix) {
        if (ix == 0) {
            go(new Intent(MediaStore.ACTION_PICK_IMAGES), 40);
        } else if (ix == 1) {
            camera();
        } else if (ix == 2) {
            open(3);
        } else if (ix == 3) {
            go(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 42);
        } else if (ix == 4) {
            go(new Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), 43);
        } else {
            later();
        }
    }

    /** Opens the camera app with a write grant on one new file under files/shared/camera. */
    private void camera() {
        try {
            shotFile = Shared.make(ac, "camera", "jpg");
            shot = Shared.uri(ac, shotFile);
        } catch (IOException ex) {
            host.notice("Camera not opened: " + ex.getMessage());
            return;
        }
        Intent in = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, shot)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        in.setClipData(ClipData.newRawUri("", shot));
        go(in, 41);
    }

    /**
     * Builds the emoji grid: 8 columns.
     * @param cx any context
     * @param go runs with the tapped emoji
     * @return the grid
     */
    private static LinearLayout faces(Context cx, Consumer<String> go) {
        int u = UiHelper.unit(cx);
        LinearLayout cl = UiHelper.column(cx);
        LinearLayout rw = null;
        for (int k = 0; k < FACES.length; k++) {
            if (k % 8 == 0) {
                rw = UiHelper.across(cx);
                rw.setWeightSum(8);
                cl.addView(rw, new LinearLayout.LayoutParams(-1, 40 * u));
            }
            String em = FACES[k];
            TextView tv = UiHelper.text(cx, em, UiHelper.TEXT, false);
            UiHelper.size(tv, 24);
            tv.setGravity(Gravity.CENTER);
            tv.setBackground(press(0));
            tv.setContentDescription(em);
            tv.setOnClickListener(vw -> go.accept(em));
            rw.addView(tv, new LinearLayout.LayoutParams(0, -1, 1f));
        }
        return cl;
    }

    /**
     * Builds the emoji panel. A tap inserts the emoji at the caret, or reacts when the hold
     * bar opened the panel (w/ an Edit reactions row on top).
     * @return the panel
     */
    private View emojiPanel() {
        LinearLayout cl = UiHelper.column(ac);
        cl.setPadding(8 * unit, 8 * unit, 8 * unit, 8 * unit);
        if (pickEmoji != null) {
            cl.addView(UiHelper.row(ac, "Edit reactions", null, UiHelper.glyphView(ac, "chevron", UiHelper.DIM, 1), () -> {
                open(0);
                rpage();
            }));
        }
        cl.addView(faces(ac, this::emoji));
        return UiHelper.scroll(ac, cl);
    }

    /**
     * Takes one emoji from the panel.
     * @param em the emoji
     */
    private void emoji(String em) {
        Consumer<String> pk = pickEmoji;
        if (pk != null) {
            open(0);
            pk.accept(em);
            return;
        }
        int st = Math.max(field.getSelectionStart(), 0), en = Math.max(field.getSelectionEnd(), 0);
        field.getText().replace(Math.min(st, en), Math.max(st, en), em);
    }

    /**
     * Builds the sticker panel: one tab per pack, a plus tab for the sticker packs screen
     * and a grid of the stickers in the chosen pack.
     * @return the panel
     */
    private View stickerPanel() {
        List<File> ps = Stickers.packs(ac);
        LinearLayout cl = UiHelper.column(ac);
        cl.setPadding(12 * unit, 8 * unit, 12 * unit, 0);
        if (pack >= ps.size()) pack = 0;
        LinearLayout tb = UiHelper.across(ac);
        for (int k = 0; k < ps.size(); k++) {
            int ix = k;
            File pk = ps.get(k);
            FrameLayout tab = new FrameLayout(ac);
            tab.setBackground(press(k == pack ? UiHelper.PRIMARY : UiHelper.RAISED));
            tab.setContentDescription(Stickers.title(pk));
            tab.setTooltipText(Stickers.title(pk));
            tab.setOnClickListener(vw -> {
                pack = ix;
                open(3);
            });
            List<File> its = Stickers.items(pk);
            if (!its.isEmpty()) thumb(tab, its.get(0), 32);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(44 * unit, 44 * unit);
            lp.setMarginEnd(4 * unit);
            tb.addView(tab, lp);
        }
        tb.addView(UiHelper.iconButton(ac, "plus", "Sticker packs", 0, UiHelper.TEXT, this::packs));
        HorizontalScrollView hs = new HorizontalScrollView(ac);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(tb);
        cl.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        if (ps.isEmpty()) {
            cl.addView(UiHelper.text(ac, "Stickers from your packs show here. Add a pack from an image, a zip of images, "
                    + "or a .tgs or .webm file.", UiHelper.DIM, false), gap(-1, 12));
            cl.addView(UiHelper.button(ac, "Open sticker packs", null, UiHelper.PRIMARY, UiHelper.LINK, this::packs),
                    gap(-2, 12));
            return cl;
        }
        List<File> its = Stickers.items(ps.get(pack));
        if (its.isEmpty()) {
            cl.addView(UiHelper.text(ac, "This pack holds no stickers. Open sticker packs to add some.", UiHelper.DIM,
                    false), gap(-1, 12));
            return cl;
        }
        LinearLayout gd = UiHelper.column(ac);
        LinearLayout rw = null;
        for (int k = 0; k < its.size(); k++) {
            if (k % 4 == 0) {
                rw = UiHelper.across(ac);
                gd.addView(rw, gap(-1, k == 0 ? 0 : 4));
            }
            File fl = its.get(k);
            FrameLayout cel = new FrameLayout(ac);
            cel.setBackground(press(UiHelper.RAISED));
            cel.setContentDescription("Send sticker " + (k + 1));
            cel.setOnClickListener(vw -> {
                try {
                    sendFile(Shared.uri(ac, fl).toString());
                } catch (IOException ex) {
                    host.notice("Sticker not sent: " + ex.getMessage());
                }
            });
            thumb(cel, fl, 64);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 80 * unit, 1f);
            if (k % 4 != 0) lp.setMarginStart(4 * unit);
            rw.addView(cel, lp);
        }
        for (int k = its.size() % 4; k > 0 && k < 4; k++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 80 * unit, 1f);
            lp.setMarginStart(4 * unit);
            rw.addView(new View(ac), lp);
        }
        ScrollView sv = UiHelper.scroll(ac, gd);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sp.topMargin = 8 * unit;
        cl.addView(sv, sp);
        return cl;
    }

    /**
     * Puts the picture of one sticker file in the center of a frame, or the file glyph for
     * a .tgs or .webm file.
     * @param fr  the frame
     * @param fl  the sticker file
     * @param max the longest side, in style pixels
     */
    private void thumb(FrameLayout fr, File fl, int max) {
        String us;
        try {
            us = Shared.uri(ac, fl).toString();
        } catch (IOException ex) {
            View gv = UiHelper.glyphView(ac, "file", UiHelper.ERROR, 1);
            fr.addView(gv, new FrameLayout.LayoutParams(gv.getLayoutParams().width, gv.getLayoutParams().height, Gravity.CENTER));
            fr.setContentDescription("Not loaded: " + ex.getMessage());
            return;
        }
        att(us, max, at -> {
            View vw = pic(at, false);
            if (vw == null) vw = UiHelper.glyphView(ac, "file", UiHelper.TEXT, 1);
            int wd = vw.getLayoutParams().width, ht = vw.getLayoutParams().height;
            fr.addView(vw, new FrameLayout.LayoutParams(wd, ht, Gravity.CENTER));
        });
    }

    /** Opens the sticker packs screen over the thread. */
    private void packs() {
        packs = Stickers.screen(ac, this::shutPacks);
        root.addView(packs, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /** Closes the sticker packs screen and redraws an open sticker panel. */
    private void shutPacks() {
        root.removeView(packs);
        packs = null;
        if (panel == 3) open(3);
    }

    /** Opens the Reactions screen over the thread. */
    private void rpage() {
        rpg = rscr(ac, this::rshut);
        root.addView(rpg, root.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
    }

    /** Closes the Reactions screen. */
    private void rshut() {
        root.removeView(rpg);
        rpg = null;
    }

    /**
     * Builds a background that changes its fill while pressed.
     * @param fill the rest fill, or 0 for none
     * @return the drawable
     */
    private static Drawable press(int fill) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(fill == UiHelper.PRIMARY ? UiHelper.MINE
                : UiHelper.DIVIDER));
        sl.addState(new int[]{}, new ColorDrawable(fill));
        sl.setExitFadeDuration((int) UiHelper.FAST);
        return sl;
    }

    /**
     * Gives the field hint for the line of the thread.
     * @return the hint
     */
    private CharSequence hint() {
        String text = host.line(tid) < 0 ? "No line can send" : rcs ? "RCS message" : "Text message";
        return You.on && rcs && confirmedEncrypted() && field != null ? You.lockHint(field, text) : text;
    }

    /**
     * Messages (fork): true only when encryption is confirmed in use: the next message goes encrypted AND the newest
     * RCS message in this chat (sent or received) really went end-to-end encrypted. A chat that only could be
     * encrypted, or whose last RCS message went plain, gets no lock.
     */
    private boolean confirmedEncrypted() {
        boolean route = hnt != null && (hnt.startsWith("MLS encrypted RCS") || hnt.startsWith("Waiting for encrypted file"));
        if (!route || !wend) return false;
        for (int k = msgs.size() - 1; k >= 0; k--) {
            int wire = You.wire(msgs.get(k).xp);
            if (wire == 3) return true; // the newest RCS message was encrypted
            if (wire == 2) return false; // ... or it went plain
        }
        return false; // no RCS message yet
    }

    /**
     * Fills a frame with the avatar of one person: the contact photo when one loads, else
     * the first letter on a fill.
     * @param fr     the frame
     * @param number the address, or null for a thread avatar
     * @param name   the display name
     * @param units  the side in style pixels, a multiple of 4
     */
    private void face(FrameLayout fr, String number, String name, int units) {
        int sd = units * unit;
        You.nextSeed = You.on ? (number == null ? "" : number) : null;
        fr.addView(UiHelper.avatar(ac, name, number == null ? fill(name) : host.color(number, name), units), new FrameLayout.LayoutParams(sd, sd));
        You.nextSeed = null;
        if (number == null) return;
        Consumer<Bitmap> put = bm -> {
            fr.removeAllViews();
            fr.addView(UiHelper.photo(ac, bm, units), new FrameLayout.LayoutParams(sd, sd));
        };
        if (photos.containsKey(number)) {
            Bitmap bm = photos.get(number);
            if (bm != null) put.accept(bm);
            return;
        }
        List<Consumer<Bitmap>> wt = faces.get(number);
        if (wt != null) {
            wt.add(put);
            return;
        }
        wt = new ArrayList<>();
        wt.add(put);
        faces.put(number, wt);
        WORK.execute(() -> {
            Bitmap bm = null;
            String er = null;
            try {
                Uri ur = host.photo(number);
                if (ur != null) bm = decode(ac, ur, Math.max(96, sd)); // Messages (fork): decoded at the shown size, not 96 px
            } catch (IOException | RuntimeException ex) {
                er = ex.toString();
            }
            Bitmap b2 = bm;
            String e2 = er;
            MAIN.post(() -> {
                photos.put(number, b2);
                List<Consumer<Bitmap>> ls = faces.remove(number);
                if (e2 != null) host.notice("Contact photo of " + name + " not loaded: " + e2);
                else if (b2 != null) for (Consumer<Bitmap> cs : ls) cs.accept(b2);
            });
        });
    }

    /** Sets the send glyph: send with content or a recording, clock while a send runs, else mic. */
    private void sendState() {
        boolean ct = attach != null || field.getText().toString().trim().length() > 0;
        boolean nv = noVoice();
        sendButton.setAlpha(nv && !ct && rec == null && sending == 0 ? .38f : 1f);
        if (rec != null) mark(sendButton, "send", "Send voice message");
        else if (ct) mark(sendButton, "send", "Send");
        else if (sending > 0) mark(sendButton, You.on ? "spin" : "clock", "Sending");
        else if (nv) mark(sendButton, "send", "Send");
        else mark(sendButton, "mic", "Record voice message");
    }

    /** Messages (fork): true when Settings > Messaging > Voice messages is off. */
    private boolean noVoice() {
        return ac.getSharedPreferences(Cid.PRF, 0).getBoolean("novoice", false);
    }

    /** Runs the send button: it sends a recording, the field and attachment, or starts a recording. */
    private void sendTap() {
        if (rec != null) {
            stopRec(true);
            return;
        }
        String tx = field.getText().toString().trim();
        if (tx.isEmpty() && attach == null) {
            if (noVoice()) return;
            if (ac.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record();
            else ac.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 44);
            return;
        }
        String ur = attach;
        attach = null;
        field.setText("");
        save();
        send(tx, ur);
    }

    /**
     * Sends a sticker from the sticker panel. The panel stays open.
     * @param us the sticker uri
     */
    private void sendFile(String us) {
        send("", us);
    }

    /**
     * Sends one message on a worker. The reply target stays in the reply draft until the
     * send returns, so the app reads it during the send. A failed send shows its raw result.
     * @param tx the text, or empty
     * @param ur the attachment uri, or null
     */
    private void send(String tx, String ur) {
        send(tx, ur, -1);
    }

    /**
     * Sends a message on a worker, as a reply when the strip holds a target. The reply draft
     * stays until the send returns. A failed send shows its raw result
     * and puts the text, attachment, and reply target back in the draft (scheduled items stay in Later).
     * @param tx  the text, or empty
     * @param ur  the attachment uri, or null
     * @param lid the scheduled item to delete after a send that worked / got queued for a retry, or -1
     */
    private void send(String tx, String ur, long lid) {
        String rk = reply;
        boolean rq = !rk.isEmpty();
        if (rq) {
            reply = "";
            strips();
        }
        sending++;
        sendState();
        job(() -> {
            String res = null;
            try {
                res = host.send(tid, tx, ur, rk, lid >= 0 ? Later.wid(ac, lid) : "");
                return res;
            } finally {
                if (rq && !lost(res) && rk.equals(host.replyDraft(tid))) host.replyDraft(tid, "");
                if (lid >= 0 && Later.held(res)) Later.cancel(ac, lid);
                else if (lid >= 0) Later.free(ac, lid);
            }
        }, res -> {
            // Messages (fork): the first send of a new group makes its RCS group, so the chat may now be RCS
            if (on && group) retx();
            boolean kp = lost(res);
            if (kp) RcsClient.p("send: thread " + tid + " keeps the draft" + (rq ? " and reply " + rk : "") + " after " + res);
            if (!on) {
                if (kp && lid < 0) {
                    String[] d4 = host.draft(tid);
                    host.draft(tid, d4[0].isEmpty() ? tx : d4[0], d4[1] == null ? ur : d4[1]);
                }
                return;
            }
            sending--;
            if (lid >= 0) gone.remove("later" + lid);
            if (kp) {
                if (lid < 0 && field.getText().length() == 0) field.setText(tx);
                if (lid < 0 && attach == null) attach = ur;
                if (rq && reply.isEmpty()) reply(rk);
                else strips();
                save();
            }
            if (!mwrn(res, () -> plain(tx, ur, lid)) && (!Later.sent(res) || res.contains(RcsAuto.ESAV))) host.notice(res == null ? "Send failed. The app gave no result." : esv(res));
            subject = host.subjDraft(tid);
            subOn = !subject.isEmpty();
            sendState();
            refresh();
        });
    }

    /**
     * Sends a message again after the pick to go w/o MLS.
     * @param tx  the text
     * @param ur  the attachment uri, or null
     * @param lid the scheduled item, or -1
     */
    private void plain(String tx, String ur, long lid) {
        if (lid >= 0) {
            Later.Item it = Later.item(ac, lid);
            if (it == null) host.notice("Not sent, the scheduled message is gone.");
            else fire(it);
            return;
        }
        boolean ft = field.getText().toString().trim().equals(tx);
        // Messages (fork): the refused send put its picture/file back in the draft; take it out again so
        // it doesn't stay there after it goes (and gets sent twice)
        boolean fa = ur != null && ur.equals(attach);
        if (ft) field.setText("");
        if (fa) attach = null;
        if (fa) strips();
        if (ft || fa) save();
        send(tx, ur);
    }

    /**
     * Sends a failed message again. An RCS message keeps its row and wire id, any other message gets a new row and the failed row goes away.
     * @param mg the failed message
     */
    private void retry(Msg mg) {
        if (!busy.add(mg.key)) return;
        refresh();
        boolean same = mg.wire != null && !mg.wire.isEmpty() && (mg.xp == Db.WRCS || mg.xp == Db.WETF);
        job(() -> {
            if (same) {
                String rs = host.resend(tid, mg.key);
                return Later.sent(rs) && !rs.contains(RcsAuto.ESAV) ? null : rs;
            }
            String res = host.send(tid, mg.body, mg.uri, "", "");
            if (!Later.sent(res)) return res == null ? "Send failed. The app gave no result." : res;
            return host.delete(mg.key) == 0 ? "Sent. The failed copy stays, no row has the key " + mg.key + "." : null;
        }, res -> {
            busy.remove(mg.key);
            if (!mwrn(res, () -> retry(mg))) shown(res);
            refresh();
        });
    }

    /**
     * Shows the MLS setup warning of a send, w/ an action that lets the chat skip MLS for a day and sends again.
     * @param res the raw send result, or null
     * @param go  the send to run again
     * @return true when {@code res} is the warning
     */
    private boolean mwrn(String res, Runnable go) {
        if (res != null && res.equals(RcsClient.CANT_ENCRYPT)) {
            // Messages (fork): a chat set to Encrypted RCS couldn't start or restart encryption, so ask
            // before switching it to unencrypted RCS. Cancel leaves the message unsent.
            TextView question = UiHelper.text(ac, "Switch it to unencrypted RCS and send?", UiHelper.TEXT, false);
            UiHelper.panel(ac, "Can't encrypt this chat", question, new String[]{"Switch and send", "Cancel"}, button -> {
                if (button == 0) {
                    host.switchToUnencrypted(tid);
                    go.run();
                }
                return true;
            });
            return true;
        }
        if (res != null && res.equals(RcsClient.FWRN)) {
            // Messages (fork): one picture/file of an encrypted chat may go as plain RCS, after this tap only
            UiHelper.notice(notes, "Files can't be encrypted yet", "Send unencrypted", () -> {
                host.fplain(tid);
                go.run();
            }, "Close");
            return true;
        }
        if (res == null || !res.startsWith(RcsClient.MWRN)) return false;
        // Messages (fork): short words; the full reason stays in the log
        RcsClient.p("send: thread " + tid + " not sent: " + res);
        UiHelper.notice(notes, "Couldn't encrypt", "Send unencrypted", () -> {
            host.mpln(tid);
            go.run();
        }, "Close");
        return true;
    }

    /** Starts a voice recording, AAC in an m4a file under files/shared/voice. */
    private void record() {
        if (rec != null || !on) return;
        MediaRecorder mr = new MediaRecorder(ac);
        try {
            recFile = Shared.make(ac, "voice", "m4a");
            mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mr.setAudioChannels(1);
            mr.setAudioSamplingRate(44100);
            mr.setAudioEncodingBitRate(64000);
            mr.setOutputFile(recFile);
            mr.prepare();
            mr.start();
        } catch (IOException | RuntimeException ex) {
            mr.release();
            String er = ex.toString();
            if (recFile != null && recFile.exists() && !recFile.delete()) er += " File not deleted: " + recFile;
            recFile = null;
            host.notice("Recording not started: " + er);
            return;
        }
        rec = mr;
        recStart = SystemClock.elapsedRealtime();
        if (panel != 0) open(0);
        ac.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.setHint("");
        field.setEnabled(false);
        smile.setVisibility(View.GONE);
        recBar.setVisibility(View.VISIBLE);
        mark(plus, "close", "Cancel recording");
        tick();
        sendState();
    }

    /**
     * Stops the recording. It sends the file, or deletes it on cancel.
     * @param keep true to send
     */
    private void stopRec(boolean keep) {
        MediaRecorder mr = rec;
        File fl = recFile;
        rec = null;
        recFile = null;
        root.removeCallbacks(ticker);
        String er = null;
        try {
            mr.stop();
        } catch (RuntimeException ex) {
            er = ex.toString();
        }
        mr.release();
        recBar.setVisibility(View.GONE);
        smile.setVisibility(View.VISIBLE);
        field.setEnabled(true);
        field.setHint(hint());
        mark(plus, "plus", "Attach");
        sendState();
        if (keep && er == null) {
            try {
                send("", Shared.uri(ac, fl).toString());
            } catch (IOException ex) {
                host.notice("Voice message not sent: " + ex);
            }
            return;
        }
        if (keep) host.notice("Voice message not saved: " + er);
        if (fl.exists() && !fl.delete()) host.notice("Voice file not deleted: " + fl);
    }

    /** Shows the recording length and runs again on the next whole second. */
    private void tick() {
        long el = SystemClock.elapsedRealtime() - recStart;
        recText.setText("Recording " + clock(el / 1000));
        root.postDelayed(ticker, 1000 - el % 1000);
    }

    /**
     * Plays a voice message, or stops it when it plays. A new play stops the one before.
     * @param pb the play control, or null to stop all
     * @param ur the audio uri, or null to stop all
     */
    private void play(UiHelper.Press pb, Uri ur) {
        String was = playUri;
        if (player != null) {
            player.release();
            player = null;
            playUri = null;
            if (playing != null) mark(playing, "chevron", "Play");
            playing = null;
        }
        if (ur == null || ur.toString().equals(was)) return;
        MediaPlayer mp = new MediaPlayer();
        mp.setOnPreparedListener(MediaPlayer::start);
        mp.setOnCompletionListener(m -> play(null, null));
        mp.setOnErrorListener((m, wh, ex) -> {
            host.notice("Voice message stopped: MediaPlayer error " + wh + ", extra " + ex);
            play(null, null);
            return true;
        });
        try {
            mp.setDataSource(ac, ur);
        } catch (IOException | RuntimeException ex) {
            mp.release();
            host.notice("Voice message not played: " + ex);
            return;
        }
        player = mp;
        playing = pb;
        playUri = ur.toString();
        mark(pb, "stop", "Stop");
        mp.prepareAsync();
    }

    /**
     * Puts one file in the composer.
     * @param us the uri text
     */
    private void attach(String us) {
        attach = us;
        open(0);
        strips();
        save();
    }

    /**
     * Copies a file into the shared folder off the main thread, then puts it in the composer.
     * @param ur the source uri
     * @param hd the object that holds the read grant until the copy ends, or null
     * @param nm the name of the file in the error text
     */
    private void grab(Uri ur, Object hd, String nm) {
        WORK.execute(() -> {
            String us = null, er = null;
            try {
                us = keep(ac, ur).toString();
            } catch (IOException | RuntimeException ex) {
                er = "error copying " + nm + ": " + ex;
            } finally {
                Reference.reachabilityFence(hd);
            }
            String u2 = us, e2 = er;
            MAIN.post(() -> {
                if (!on) return;
                if (e2 != null) host.notice(e2);
                else attach(u2);
            });
        });
    }

    /**
     * Takes an image from the keyboard or the clipboard as the attachment.
     * @param vw the field
     * @param ci the content
     * @return null when the content held an image, else the content for the platform
     */
    private ContentInfo rcv(View vw, ContentInfo ci) {
        Uri ur = pimg(ci.getClip());
        if (ur == null) return ci;
        grab(ur, ci, ci.getSource() == ContentInfo.SOURCE_INPUT_METHOD ? "the keyboard image" : "the pasted image");
        return null;
    }

    /**
     * Picks the first image uri from a clip.
     * @param cd the clip, or null
     * @return the uri, or null when the clip holds no image
     */
    private static Uri pimg(ClipData cd) {
        if (cd == null || !cd.getDescription().hasMimeType("image/*")) return null;
        for (int n4 = 0; n4 < cd.getItemCount(); n4++) {
            Uri ur = cd.getItemAt(n4).getUri();
            if (ur != null) return ur;
        }
        return null;
    }

    /**
     * Puts the vCard of a picked contact in the composer.
     * @param ur the contact uri from the picker
     */
    private void contact(Uri ur) {
        String lk = null;
        try (Cursor cr = ac.getContentResolver().query(ur, new String[]{ContactsContract.Contacts.LOOKUP_KEY}, null,
                null, null)) {
            if (cr != null && cr.moveToFirst()) lk = cr.getString(0);
        } catch (SecurityException ex) {
            host.notice("Contact not read: " + ex.getMessage());
            return;
        }
        if (lk == null) {
            host.notice("Contact not read: the picked row has no lookup key.");
            return;
        }
        attach(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(lk)).toString());
    }

    /**
     * Shows a Send later list: in 1 hour, tonight at 8 PM while it is before 8 PM,
     * tomorrow at 8 AM, or a picked time.
     */
    private void later() {
        if (field.getText().toString().trim().isEmpty() && attach == null) {
            host.notice("Type a message or add a file, then pick Send later.");
            return;
        }
        ZonedDateTime nw = ZonedDateTime.now();
        ZonedDateTime tn = nw.with(LocalTime.of(20, 0)), tm = nw.plusDays(1).with(LocalTime.of(8, 0));
        List<String> op = new ArrayList<>();
        List<Long> at = new ArrayList<>();
        op.add("In 1 hour");
        at.add(-1L);
        if (nw.isBefore(tn)) {
            op.add("Tonight, " + time(tn.toInstant().toEpochMilli()));
            at.add(tn.toInstant().toEpochMilli());
        }
        op.add("Tomorrow, " + time(tm.toInstant().toEpochMilli()));
        at.add(tm.toInstant().toEpochMilli());
        op.add("Pick a time");
        UiHelper.choose(ac, "Send later", op.toArray(new String[0]), -1, ix -> {
            if (ix >= at.size()) pickTime();
            else schedule(at.get(ix) < 0 ? System.currentTimeMillis() + 3600000L : at.get(ix));
        });
    }

    /** Asks for a date, then a time, and schedules the composer content for it. */
    private void pickTime() {
        ZonedDateTime st = ZonedDateTime.now().plusHours(1);
        DatePickerDialog dd = new DatePickerDialog(ac, (dp, yr, mo, dy) -> new TimePickerDialog(ac, (tp, hr, mi) -> {
            long ms = ZonedDateTime.of(yr, mo + 1, dy, hr, mi, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (ms <= System.currentTimeMillis()) host.notice("That time has passed. Pick a later time.");
            else schedule(ms);
        }, st.getHour(), st.getMinute(), DateFormat.is24HourFormat(ac)).show(), st.getYear(), st.getMonthValue() - 1,
                st.getDayOfMonth());
        dd.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dd.show();
    }

    /**
     * Schedules the composer content and empties the composer. A refused exact alarm shows
     * its raw text.
     * @param ms the send time, epoch ms
     */
    private void schedule(long ms) {
        try {
            Later.add(ac, tid, ms, field.getText().toString().trim(), attach);
            // Messages (fork): the other files of a share get scheduled w/ its first one, in order
            for (String us : ShareQueue.take(Db.one(ac), tid, attach)) Later.add(ac, tid, ++ms, "", us);
        } catch (SecurityException | IllegalStateException ex) {
            host.notice("Not scheduled: " + ex.getMessage());
            return;
        }
        attach = null;
        field.setText("");
        open(0);
        save();
        refresh();
    }

    /**
     * Builds the row of one scheduled message: a dim bubble and the send time with the
     * clock glyph. A tap offers Send now and Delete.
     * @param it the item
     * @return the row
     */
    private View pending(Later.Item it) {
        LinearLayout cl = UiHelper.column(ac);
        cl.setGravity(Gravity.END);
        TextView bb = UiHelper.bubble(ac, it.text.isEmpty() ? "Attachment" : it.text, UiHelper.RAISED, UiHelper.BORDER,
                200 * unit);
        bb.setTextColor(UiHelper.DIM);
        bb.setOnClickListener(vw -> scheduled(it));
        cl.addView(bb);
        LinearLayout mt = UiHelper.across(ac, UiHelper.glyphView(ac, "clock", UiHelper.DIM, 1));
        TextView tt = UiHelper.text(ac, "Sends " + when(it.when), UiHelper.DIM, false);
        tt.setFontFeatureSettings("tnum");
        mt.addView(tt, inset(8));
        cl.addView(mt, gap(-2, 4));
        cl.setLayoutParams(gap(-1, 8));
        return cl;
    }

    /**
     * Runs the menu of a scheduled message.
     * @param it the item
     */
    private void scheduled(Later.Item it) {
        String gk = "later" + it.id;
        UiHelper.choose(ac, "Scheduled message", new String[]{"Send now", "Delete"}, -1, ix -> {
            if (ix == 0) {
                fire(it);
                return;
            }
            gone.add(gk);
            refresh();
            undo(notes, "Scheduled message deleted.", () -> {
                gone.remove(gk);
                refresh();
            }, () -> {
                unlater(it.id);
                gone.remove(gk);
                refresh();
            });
        });
    }

    /**
     * Sends a scheduled message now, and keeps it when the send fails.
     * @param it the item
     */
    private void fire(Later.Item it) {
        boolean tk;
        try {
            tk = Later.take(ac, it.id);
        } catch (IllegalStateException ex) {
            host.notice(ex.getMessage());
            return;
        }
        if (!tk) {
            host.notice("This scheduled message is sending.");
            return;
        }
        gone.add("later" + it.id);
        refresh();
        send(it.text, it.uri, it.id);
    }

    /**
     * Copies a picked file into the shared folder, under its provider name.
     * @param cx any context
     * @param ur the picked uri
     * @return the shared uri of the copy
     * @throws IOException when the copy fails
     */
    private static Uri keep(Context cx, Uri ur) throws IOException {
        String nm = Shared.displayName(cx, ur).replace('/', '_');
        if (nm.isEmpty() || nm.equals(".") || nm.equals("..")) nm = "file";
        String ty = cx.getContentResolver().getType(ur);
        String ext = ty == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(ty);
        if (ext != null && !Shared.type(nm).equals(ty)) nm = nm + "." + ext;
        File dr = Shared.make(cx, "pick", "d");
        if (!dr.mkdir()) throw new IOException("error making folder " + dr);
        File fl = new File(dr, nm);
        try (InputStream in = cx.getContentResolver().openInputStream(ur);
             OutputStream out = new FileOutputStream(fl)) {
            if (in == null) throw new IOException("error opening " + ur + ": the provider gave no stream");
            FileUtils.copy(in, out);
        }
        return Shared.uri(cx, fl);
    }

    /**
     * Deletes one scheduled message and its alarm.
     * @param id the item id
     * @return false when the delete did not save, after a notice
     */
    private boolean unlater(long id) {
        try {
            Later.cancel(ac, id);
            return true;
        } catch (IllegalStateException ex) {
            host.notice(ex.getMessage());
            return false;
        }
    }

    /**
     * Shows a notice with Undo on a frame. Undo runs back. A close, a time out, a new
     * notice or leaving the screen runs commit.
     * @param fr     the notice frame
     * @param text   the notice text
     * @param back   the undo action
     * @param commit the action that makes the change final
     */
    static void undo(FrameLayout fr, String text, Runnable back, Runnable commit) {
        boolean[] un = new boolean[1];
        UiHelper.notice(fr, text, "Undo", () -> {
            un[0] = true;
            back.run();
        }, "Close");
        fr.getChildAt(0).addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            /**
             * Does nothing.
             * @param vw the attached view
             */
            @Override
            public void onViewAttachedToWindow(View vw) {
            }

            /**
             * Commits the change unless the user hit undo.
             * @param vw the detached view
             */
            @Override
            public void onViewDetachedFromWindow(View vw) {
                vw.removeOnAttachStateChangeListener(this);
                MAIN.post(() -> {
                    if (!un[0]) commit.run();
                });
            }
        });
    }

    /**
     * Gives layout params with a start margin.
     * @param units the margin in style pixels
     * @return the params
     */
    private LinearLayout.LayoutParams inset(int units) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(units * unit);
        return lp;
    }

    /**
     * Gives layout params with a top margin.
     * @param width the width, such as -1 or -2
     * @param units the margin in style pixels
     * @return the params
     */
    private LinearLayout.LayoutParams gap(int width, int units) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, -2);
        lp.topMargin = units * unit;
        return lp;
    }

    /**
     * Formats a time of day in the 12 or 24 hour form of the phone.
     * @param ms epoch ms
     * @return the time, such as 8:47 AM
     */
    private String time(long ms) {
        return DateTimeFormatter.ofPattern(DateFormat.is24HourFormat(ac) ? "H:mm" : "h:mm a", Locale.getDefault())
                .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()));
    }

    /**
     * Formats the send time of a scheduled message.
     * @param ms epoch ms
     * @return such as "at 8:00 PM" or "tomorrow at 8:00 AM"
     */
    private String when(long ms) {
        LocalDate dd = day(ms), td = LocalDate.now();
        String tm = time(ms);
        if (dd.equals(td)) return "at " + tm;
        if (dd.equals(td.plusDays(1))) return "tomorrow at " + tm;
        return dd.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())) + " at " + tm;
    }

    /**
     * Formats a length as minutes and seconds.
     * @param secs the length in seconds
     * @return such as 0:03
     */
    private static String clock(long secs) {
        return secs / 60 + ":" + (secs % 60 < 10 ? "0" : "") + secs % 60;
    }

    /**
     * Gives the local day of a time.
     * @param ms epoch ms
     * @return the day in the phone zone
     */
    private static LocalDate day(long ms) {
        return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /**
     * Decodes an image to a software bitmap with its longest side at most max pixels.
     * @param cx  any context
     * @param ur  the image uri
     * @param max the longest side
     * @return the bitmap
     * @throws IOException when the image does not decode
     */
    static Bitmap decode(Context cx, Uri ur, int max) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(cx.getContentResolver(), ur),
                (dc, inf, src) -> fit(dc, inf, max));
    }

    /**
     * Sets up a software decode that fits max.
     * @param dc  the decoder
     * @param inf the image info
     * @param max the longest side, in pixels
     */
    private static void fit(ImageDecoder dc, ImageDecoder.ImageInfo inf, int max) {
        dc.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        int wd = inf.getSize().getWidth(), ht = inf.getSize().getHeight(), lg = Math.max(wd, ht);
        if (lg > max) dc.setTargetSize(Math.max(1, wd * max / lg), Math.max(1, ht * max / lg));
    }

    /**
     * Shows a bitmap at a whole number of style pixels per bitmap pixel, with no filtering.
     * A small bitmap grows by the largest whole step that fits max.
     * @param cx  any context
     * @param bm  the bitmap
     * @param max the longest side, in style pixels
     * @return the view, with its layout params set
     */
    static View sharp(Context cx, Bitmap bm, int max) {
        int sc = UiHelper.unit(cx) * Math.max(1, max / Math.max(bm.getWidth(), bm.getHeight()));
        BitmapDrawable bd = new BitmapDrawable(cx.getResources(), bm);
        bd.setFilterBitmap(false);
        bd.setAntiAlias(false);
        View vw = new View(cx);
        vw.setBackground(bd);
        vw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        vw.setLayoutParams(new ViewGroup.LayoutParams(bm.getWidth() * sc, bm.getHeight() * sc));
        return vw;
    }

    /**
     * Builds the Reactions screen.
     * @param cx   any context
     * @param back closes the screen
     * @return the screen view
     */
    static View rscr(Context cx, Runnable back) {
        return new Reacts(cx, back).root;
    }

    /** The open Reactions screen, which edits the reaction bar. */
    private static final class Reacts {
        final Context cx;
        final FrameLayout root, notes;
        final LinearLayout slots, grid;
        final TextView gh;
        final int u;
        int sel = -1;

        /**
         * Builds the screen: the bar, the 6 slots, the Reset button, and the emoji grid.
         * @param cx   any context
         * @param back closes the screen
         */
        Reacts(Context cx, Runnable back) {
            this.cx = cx;
            u = UiHelper.unit(cx);
            root = new FrameLayout(cx);
            root.setBackgroundColor(UiHelper.DEEP);
            root.setClickable(true);
            slots = UiHelper.across(cx);
            slots.setPadding(16 * u, 16 * u, 16 * u, 0);
            gh = UiHelper.header(cx, "");
            LinearLayout fc = faces(cx, this::take);
            fc.setPadding(8 * u, 0, 8 * u, 0);
            grid = UiHelper.column(cx, gh, fc);
            LinearLayout bd = UiHelper.column(cx, slots);
            bd.setPadding(0, 0, 0, 16 * u);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
            bp.setMarginStart(16 * u);
            bp.topMargin = 16 * u;
            bd.addView(UiHelper.button(cx, "Reset", null, UiHelper.PRIMARY, UiHelper.LINK, this::reset), bp);
            bd.addView(grid);
            LinearLayout cl = UiHelper.column(cx, UiHelper.bar(cx, back, "Back", null, "Reactions"));
            cl.addView(UiHelper.scroll(cx, bd), new LinearLayout.LayoutParams(-1, 0, 1f));
            root.addView(cl, new FrameLayout.LayoutParams(-1, -1));
            notes = new FrameLayout(cx);
            root.addView(notes, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.END));
            fill();
        }

        /** Draws the slots from the prefs and shows the emoji grid while a slot is picked. */
        void fill() {
            String[] em = rbar(cx);
            slots.removeAllViews();
            for (int k = 0; k < em.length; k++) {
                int ix = k;
                TextView tv = UiHelper.text(cx, em[k], UiHelper.TEXT, false);
                UiHelper.size(tv, 24);
                tv.setGravity(Gravity.CENTER);
                tv.setBackground(press(k == sel ? UiHelper.PRIMARY : UiHelper.RAISED));
                tv.setSelected(k == sel);
                tv.setContentDescription("Slot " + (k + 1) + ": " + em[k]);
                tv.setOnClickListener(vw -> pick(ix));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 48 * u, 1f);
                if (k > 0) lp.setMarginStart(4 * u);
                slots.addView(tv, lp);
            }
            gh.setText("Emoji for slot " + (sel + 1));
            grid.setVisibility(sel < 0 ? View.GONE : View.VISIBLE);
        }

        /**
         * Picks a slot to change, or drops the pick on a second tap.
         * @param n the slot index
         */
        void pick(int n) {
            sel = sel == n ? -1 : n;
            fill();
        }

        /**
         * Puts an emoji from the grid into the picked slot and saves the bar.
         * @param em the emoji
         */
        void take(String em) {
            String[] rb = rbar(cx);
            rb[sel] = em;
            rbset(cx, rb);
            notes.removeAllViews();
            sel = -1;
            fill();
        }

        /** Saves the default bar and offers Undo. */
        void reset() {
            String[] od = rbar(cx);
            rbset(cx, REACT);
            sel = -1;
            fill();
            if (Arrays.equals(od, REACT)) return;
            UiHelper.notice(notes, "Reaction bar reset to the defaults.", "Undo", () -> {
                rbset(cx, od);
                fill();
            }, "Close");
        }
    }

    /**
     * Builds the picture view of an attachment.
     * @param at  what the file holds
     * @param run true to start an animation, false to show its first frame
     * @return the view w/ its layout params set, or null when {@code at} holds no picture
     */
    private View pic(Att at, boolean run) {
        if (at.image != null) return sharp(ac, at.image, at.max);
        if (at.an == null) return null;
        int wd = at.an.getIntrinsicWidth(), ht = at.an.getIntrinsicHeight();
        int sc = unit * Math.max(1, at.max / Math.max(wd, ht));
        View vw = new View(ac);
        vw.setBackground(at.an);
        vw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        vw.setLayoutParams(new ViewGroup.LayoutParams(wd * sc, ht * sc));
        if (run) at.an.start();
        return vw;
    }

    /** The thread list: a scroll view that knows when a finger is down. */
    private static final class Lsv extends ScrollView {
        private boolean dn;
        /** Messages (fork): swipe left to see the message times, or null. */
        TimeSwipe times;

        /**
         * Builds the list with no overscroll effect and no scroll bar.
         * @param cx    any context
         * @param child the content
         */
        Lsv(Context cx, View child) {
            super(cx);
            setOverScrollMode(You.on ? View.OVER_SCROLL_ALWAYS : View.OVER_SCROLL_NEVER);
            setVerticalScrollBarEnabled(false);
            addView(child);
        }

        /**
         * Tracks the finger, then hands the event to the scroll view.
         * @param ev the touch event
         * @return true when the event got handled
         */
        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int actn = ev.getActionMasked();
            if (actn == MotionEvent.ACTION_DOWN) dn = true;
            else if (actn == MotionEvent.ACTION_UP || actn == MotionEvent.ACTION_CANCEL) dn = false;
            if (times != null) { // Messages (fork): a left swipe moves the chat and shows the times
                boolean was = times.active();
                if (times.onTouch(this, getChildAt(0), ev)) {
                    if (!was) { // the list and the touched bubble let go of this touch
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                    return true;
                }
            }
            return super.dispatchTouchEvent(ev);
        }

        /** Messages (fork): draws the swiped-in message times over the content. */
        @Override
        protected void dispatchDraw(Canvas cv) {
            super.dispatchDraw(cv);
            if (times != null && getChildCount() > 0) times.draw(cv, this, (ViewGroup) getChildAt(0));
        }
    }

    /** The composer field, which also takes keyboard and pasted images on Android 11. */
    private final class Rich extends EditText {
        /**
         * Builds the field.
         * @param cx the activity
         */
        Rich(Context cx) {
            super(cx);
        }

        /**
         * Lists the image types for the keyboard and takes its images on Android 11.
         * @param ei the editor info for the keyboard
         * @return the input connection, or null when the field takes no input
         */
        @Override
        public InputConnection onCreateInputConnection(EditorInfo ei) {
            InputConnection ic = super.onCreateInputConnection(ei);
            if (Build.VERSION.SDK_INT >= 31 || ic == null) return ic;
            ei.contentMimeTypes = IMGS;
            return new InputConnectionWrapper(ic, false) {
                /**
                 * Takes an image from the keyboard as the attachment.
                 * @param ci the image
                 * @param fl the flags from the keyboard
                 * @param op the extras from the keyboard
                 * @return true when the copy of the image started
                 */
                @Override
                public boolean commitContent(InputContentInfo ci, int fl, Bundle op) {
                    if (!ci.getDescription().hasMimeType("image/*")) return false;
                    if ((fl & InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0) {
                        try {
                            ci.requestPermission();
                        } catch (SecurityException ex) {
                            host.notice("error reading the keyboard image: " + ex);
                            return false;
                        }
                    }
                    grab(ci.getContentUri(), ci, "the keyboard image");
                    return true;
                }
            };
        }

        /**
         * Takes a pasted image as the attachment on Android 11.
         * @param id the menu item id
         * @return true when the item ran
         */
        @Override
        public boolean onTextContextMenuItem(int id) {
            if (Build.VERSION.SDK_INT >= 31 || id != android.R.id.paste) return super.onTextContextMenuItem(id);
            Uri ur = pimg(ac.getSystemService(ClipboardManager.class).getPrimaryClip());
            if (ur == null) return super.onTextContextMenuItem(id);
            grab(ur, null, "the pasted image");
            return true;
        }
    }

    /** One row of the thread cursor. */
    private static final class Msg {
        final boolean mine, unread;
        final String body, uri, wire, sender, key, rp;
        final long ts;
        final long[] bk;
        final int xp, st;
        final Map<String, Integer> rc;

        /**
         * Reads the current row.
         * @param cr the cursor of Host.messages
         * @param rc the emoji counts of the reactions on the row
         */
        Msg(Cursor cr, Map<String, Integer> rc) {
            mine = cr.getInt(1) == 1;
            body = cr.isNull(2) ? "" : cr.getString(2);
            ts = cr.getLong(3);
            xp = cr.getInt(4);
            st = cr.getInt(5);
            String us = cr.getString(6), rs = cr.getString(11);
            uri = us == null || us.isEmpty() ? null : us;
            wire = cr.getString(8);
            sender = cr.getString(9);
            key = cr.getString(10);
            rp = rs == null || rs.isEmpty() ? null : rs;
            unread = !mine && !cr.isNull(13) && cr.getInt(13) == 0;
            bk = Db.mkey(key, ts);
            this.rc = rc;
        }
    }

    /** A thread read from a worker, for one redraw. */
    private static final class Page {
        final List<Msg> all = new ArrayList<>();
        final Map<String, Msg> refs = new HashMap<>();
        final Set<String> late = new HashSet<>();
        List<Later.Item> lat;
        final java.util.Set<String> held = new java.util.HashSet<>(); // Messages (fork): see heldKeys
        /** Messages (fork): the group's events and their sentences, in the same order. */
        List<GroupChat.Event> groupEvents = new ArrayList<>();
        List<String> groupEventSentences = new ArrayList<>();
        String title, hint;
        long[] lo, hi;
        int md, nw = -1;
        boolean ur, top, end, np, notInGroup;
    }

    /** What one attachment holds: a picture, a voice length or a file name. */
    private static final class Att {
        Bitmap image, still;
        AnimatedImageDrawable an;
        String type = "application/octet-stream", name = "File", error;
        long length = -1;
        int max;

        /**
         * Reads one attachment. Blocking, worker thread.
         * @param cx  any context
         * @param us  the uri text
         * @param max the longest image / video frame side, in style pixels
         * @throws IOException when the file does not read
         */
        void load(Context cx, String us, int max) throws IOException {
            Uri ur = Uri.parse(us);
            this.max = max;
            name = Shared.displayName(cx, ur);
            String ty = cx.getContentResolver().getType(ur);
            type = ty == null ? Shared.type(name) : ty;
            String lt = type.toLowerCase(Locale.ROOT);
            if (lt.equals("image/gif") || lt.equals("image/webp")) {
                Drawable dw = ImageDecoder.decodeDrawable(ImageDecoder.createSource(cx.getContentResolver(), ur),
                        (dc, inf, src) -> fit(dc, inf, max));
                if (dw instanceof AnimatedImageDrawable) {
                    an = (AnimatedImageDrawable) dw;
                    an.setFilterBitmap(false);
                } else {
                    image = ((BitmapDrawable) dw).getBitmap();
                }
            } else if (type.startsWith("image/")) {
                image = decode(cx, ur, max);
            } else if (type.startsWith("audio/")) {
                try (MediaMetadataRetriever mr = new MediaMetadataRetriever()) {
                    mr.setDataSource(cx, ur);
                    String dn = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (dn != null) length = Long.parseLong(dn);
                }
            } else if (type.startsWith("video/") && !sticker(cx, us)) {
                try (MediaMetadataRetriever mr = new MediaMetadataRetriever()) {
                    mr.setDataSource(cx, ur);
                    still = mr.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, max, max);
                    String dn = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION); // Messages (fork)
                    if (dn != null) length = Long.parseLong(dn);
                }
            }
        }
    }

    /** The bars of a voice message: 18 bars, 3 style pixels wide on a 5 pixel step. */
    private static final class Wave extends View {
        private static final int[] BARS = {2, 4, 6, 4, 8, 6, 3, 5, 7, 4, 2, 5, 3, 2, 4, 6, 3, 2};
        private final Paint pt = new Paint();
        private final int u;

        /**
         * Creates the bars.
         * @param cx    any context
         * @param color the bar color
         */
        Wave(Context cx, int color) {
            super(cx);
            u = UiHelper.unit(cx);
            pt.setColor(color);
            pt.setAntiAlias(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayoutParams(new LinearLayout.LayoutParams((BARS.length * 5 - 2) * u, 16 * u));
        }

        /**
         * Draws the bars around the middle line.
         * @param cv the canvas
         */
        @Override
        protected void onDraw(Canvas cv) {
            for (int k = 0; k < BARS.length; k++) cv.drawRect(k * 5 * u, (8 - BARS[k]) * u, (k * 5 + 3) * u, (8 + BARS[k]) * u, pt);
        }
    }

    /** The typing cells: 3 cells of 8 style pixels. Each cell fades in and out in 3 color steps at 12 frames a second. Cells 1 and 2 take 4 frames, cell 3 takes 8. */
    private static final class Cells extends View {
        private final Paint pt = new Paint();
        private final int u;

        /**
         * Creates the cells.
         * @param cx any context
         */
        Cells(Context cx) {
            super(cx);
            u = UiHelper.unit(cx);
            pt.setAntiAlias(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayoutParams(new LinearLayout.LayoutParams(36 * u, 8 * u));
        }

        /**
         * Draws the cells for the current frame and asks for the next frame.
         * @param cv the canvas
         */
        @Override
        protected void onDraw(Canvas cv) {
            long nw = SystemClock.uptimeMillis();
            long fr = UiHelper.FRAME;
            int fx = (int) (nw / fr % 16);
            for (int k = 0; k < 3; k++) {
                int n4 = k < 2 ? 4 : 8, p4 = fx - k * 4;
                pt.setColor(p4 <= 0 || p4 >= n4 ? UiHelper.BORDER : p4 == 1 || p4 == n4 - 1 ? UiHelper.DIM : UiHelper.TEXT);
                cv.drawRect(k * 14 * u, 0, (k * 14 + 8) * u, 8 * u, pt);
            }
            postInvalidateDelayed(fr - nw % fr);
        }
    }
}
