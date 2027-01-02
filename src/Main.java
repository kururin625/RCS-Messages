// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.app.Service;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.CompanionDeviceManager;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.BlockedNumberContract;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.PhoneNumberUtils;
import android.telephony.SubscriptionInfo;
import android.telephony.TelephonyManager;
import android.telephony.SubscriptionManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.LruCache;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * The app activity. It routes between onboarding, the inbox, search, new chat, settings, chat folders,
 * advanced options, chat details, sticker packs, and reactions, and it gives the chat screen its data.
 */
public final class Main extends Activity implements Chat.Host {
    static final int INBOX = 0, CHAT = 1, SETTINGS = 2, ADV = 3, FOLD = 4, NEW = 5, DETAILS = 6, STICKERS = 7, PERSON = 8, FEDIT = 9,
            REACTS = 10;
    static final int WELCOME = 11, RCS = 12, DCL = 13, BUBBLES = 14, INFO = 15;
    /** Messages (fork): the launcher shortcut action that opens Start new conversation. */
    static final String ACTION_NEW_CHAT = "app.kururin.messages.NEW_CHAT";
    private static final int ROLE = 30, PAIR = 31, PERMS = 32, STICK = 48, FONT = 50, DUMP = 51, LOGS = 52;
    private static final int RCS_FILL = 0xff6c3295, RCS_LIGHT = 0xff8a48b6;
    private static final String CODE =
            "adb shell appops set app.kururin.messages USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER allow";
    private static final String[] RT = {
            "RCS requires your SIM card to perform a verification step. Android only allows apps built into "
                    + "Android to do this, because the verification requires sensitive device identifiers and could "
                    + "be abused by bad actors to track you or impersonate you. However, 3rd party apps can get access "
                    + "to SIM verification if they are \"paired\" with a companion device.",
            "When you tap \"Pair a device\", Messages will open a system dialog that will allow you to pick any BLE "
                    + "(Bluetooth) device or Wi-Fi AP (Wi-Fi network).",
            "This \"companion device\" access is only used to perform the SIM verification required to register you "
                    + "with the RCS network. You do not need to remain in range of this device or network, and Messages "
                    + "will not collect, share, or process the information given to us when you pair a device for any "
                    + "other purpose beyond the SIM verification required to register."};
    private static final String DCLT = "RCS registration requires running Google's Droidguard verification binary. "
            + "Messages uses a custom sandbox to run Droidguard, which requires DCL (to download and run the Droidbard "
            + "binary in the sandbox). To enable DCL:";
    private static final String[] LOGO = {
            "   ##########   ",
            "   #WWWWWWWW#   ",
            "   #WddddddW#   ",
            "   #WWWWWWWW#   ",
            "   #WdddddWW#   ",
            "   #WWWWWWWW#   ",
            "   #######WW#   ",
            "          #W#   ",
            "           ##   "};
    private static final String[] AN = {"Sound", "Silent", "No notifications"};
    private static final String[] AD = {"Pop up and play a sound", "Show in the shade, no sound", "Show in the folder only"};
    private static final String[] MO = {"Off", "1 hour", "8 hours", "1 day", "Until I turn it back on"};
    private static final long[] MS = {0, 3600000L, 28800000L, 86400000L};
    static final String EXTRA_SIG = "sig";

    private final Handler hd = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newCachedThreadPool();
    private boolean rsd;
    private Db db;
    private int vw = -1;
    private long tid;
    private Chat chat;
    private FrameLayout notes;
    private OnBackInvokedCallback bkc;
    private boolean srch;
    /** Messages (fork): the chats that showed as selected last time the list was drawn (for the check mark pop). */
    private final HashSet<Long> shownPicked = new HashSet<>();
    private String ft = "";
    private LinearLayout box;
    private TextView none;
    private UiHelper.Pull pl;
    private boolean pulling;
    private String perr = "";
    private int sgn;
    private int dgn;
    private int fgn;
    private final ArrayList<String> to = new ArrayList<>();
    private EditText toField;
    private TextView toErr;
    private int nsub = -1;
    private String fwdText;
    private String fwdUri;
    private final ArrayList<String> fwdq = new ArrayList<>();
    private String sect = "";
    private String spg = "";
    /** Messages (fork): true while a settings page opened from What's New shows; Back returns there. */
    private boolean fromNews;
    private TextView res;
    private LinearLayout sco;
    private String pnum;
    private int pfr = CHAT;
    private int dfr = CHAT;
    private FrameLayout pop;
    private boolean arcv;
    private boolean trcv;
    private LinearLayout arow;
    private LinearLayout trow;
    private final HashSet<Long> dels = new HashSet<>();
    private final HashSet<Long> dgo = new HashSet<>();
    private final LinkedHashSet<Long> pks = new LinkedHashSet<>();
    private LinearLayout hbx;
    private View nbar;
    private View fab;
    private long tab;
    private int efr = INBOX;
    private Db.Fol fcp;
    private EditText fnm;
    private TextView ferr;
    private ArrayList<Db.Fol> fls = new ArrayList<>();
    private final HashMap<Long, Integer> tct = new HashMap<>();
    private long[] tids;
    private LinearLayout tbx;
    private LinearLayout tbr;
    private LinearLayout nfold;
    private View cwarn;
    private boolean lok;
    private boolean lbsy;
    private boolean ldty;
    private List<Object[]> lst;
    private String lerr = "";
    private Db.Fs lfs;
    private final HashMap<Long, Object[]> rvw = new HashMap<>();
    private final HashMap<String, Integer> cols = new HashMap<>();
    private final Runnable rld = this::reload;
    private final LruCache<String, Bitmap> phs = new LruCache<String, Bitmap>(
            (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 16)) {
        /**
         * Sizes an entry by its bitmap bytes.
         * @param k the photo uri
         * @param b the bitmap
         * @return the bitmap byte count
         */
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getAllocationByteCount();
        }
    };
    /** True while {@code phw} watches the contacts provider. */
    private boolean phon;
    private final ContentObserver phw = new ContentObserver(hd) {
        /**
         * Drops the decoded contact photos when a contact changes.
         * @param self the flag the framework passes (unused)
         */
        @Override
        public void onChange(boolean self) {
            phs.evictAll();
            Context ap = getApplicationContext();
            work.execute(() -> InboxCache.forgetAvatars(ap)); // Messages (fork): the remembered photos too
        }
    };
    /** True while {@code sbw} watches the SIM list. */
    private boolean subw;
    private final SubscriptionManager.OnSubscriptionsChangedListener sbw =
            new SubscriptionManager.OnSubscriptionsChangedListener() {
        /** Redraws the screen and starts the RCS keeper when a SIM comes or goes. */
        @Override
        public void onSubscriptionsChanged() {
            RcsClient.p("sim list changed, default sms sub " + SubscriptionManager.getDefaultSmsSubscriptionId());
            rlq();
            RcsKeep.start(getApplicationContext());
        }
    };
    /** True while {@code prw} watches the SMS and MMS provider. */
    private boolean prov;
    private final ContentObserver prw = new ContentObserver(hd) {
        /**
         * Queues a redraw when the SMS or MMS provider changes under the app.
         * @param self the flag the framework passes (unused)
         */
        @Override
        public void onChange(boolean self) {
            rlq();
        }
    };

    /**
     * Sets up the fonts, the store and the first screen.
     * @param st the saved state, or null on a fresh start
     */
    @Override
    protected void onCreate(Bundle st) {
        super.onCreate(st);
        skin();
        UiHelper.window(this);
        You.bars(this, You.dark(this));
        String fe = fonts();
        db = Db.one(this);
        work.execute(() -> { // Messages (fork)
            try {
                db.dropTestLeftovers(getApplicationContext());
            } catch (RuntimeException ex) {
                RcsClient.p("cleanup: " + ex);
            }
        });
        Later.rearm(this);
        Bday.schedule(this);
        if (st != null) {
            vw = st.getInt("vw", -1);
            tid = st.getLong("tid");
            srch = st.getBoolean("srch");
            ft = st.getString("ft", "");
            if (st.containsKey("addPeople")) addPeopleThread = st.getLong("addPeople"); // Messages (fork)
            String[] pe = st.getStringArray("to");
            if (pe != null) to.addAll(Arrays.asList(pe));
            nsub = st.getInt("nsub", -1);
            sect = st.getString("sect", "");
            spg = st.getString("spg", "");
            fwdText = st.getString("fwdt");
            fwdUri = st.getString("fwdu");
            pnum = st.getString("pnum");
            pfr = st.getInt("pfr", CHAT);
            dfr = st.getInt("dfr", CHAT);
            arcv = st.getBoolean("arcv");
            trcv = st.getBoolean("trcv");
            for (long x : st.getLongArray("pks")) pks.add(x);
            tab = st.getLong("tab");
            efr = st.getInt("efr", INBOX);
            if (st.containsKey("fid")) {
                fcp = new Db.Fol();
                fcp.id = st.getLong("fid");
                fcp.nm = st.getString("fnm", "");
                fcp.pos = st.getInt("fps");
                fcp.ty = st.getInt("fty");
                fcp.unr = st.getBoolean("fun");
                fcp.al = st.getInt("fal");
                fcp.qs = st.getInt("fqs");
                fcp.qe = st.getInt("fqe");
                fcp.qon = st.getBoolean("fqo");
                fcp.wd = st.getString("fwd", "");
                fcp.mu = st.getLong("fmu");
                fcp.gen = st.getInt("fgn");
                fcp.hid = st.getBoolean("fhd");
                for (long x : st.getLongArray("fin")) fcp.inc.add(x);
                for (long x : st.getLongArray("fex")) fcp.exc.add(x);
            }
        }
        if (st != null || !take(getIntent())) restore();
        if (You.on) {
            Context ap = getApplicationContext();
            new Thread(() -> Notify.refresh(ap), "shortcuts").start();
        }
        if (fe != null) notice(fe);
    }

    /**
     * Loads the saved font choice into UiHelper.
     * @return  the error text when the custom font doesn't load (the pixel font gets used), else null
     */
    /**
     * Gives the chosen theme, falling back to the pixel theme.
     * @return the theme name
     */
    String theme() {
        return Theme.YOU;
    }

    /** Loads the palette of the chosen theme for the dark mode the system reports. */
    private void skin() {
        You.init(this);
        Theme.load(theme(), You.dark(this));
        int tz = prefs().getInt("tsz", 1);
        UiHelper.MSGS = tz == 0 ? 2 / 3f : tz == 2 ? 4 / 3f : 1f;
        String s4 = You.on ? "" : prefs().getString("shape", "");
        if (s4.equals("sq")) {
            UiHelper.RAD = 0;
            UiHelper.EDG = true;
        } else if (s4.equals("tl")) {
            UiHelper.RAD = 18;
            UiHelper.EDG = false;
        }
    }

    /**
     * Saves a theme, clears the font choice so the new theme supplies the default, and draws the app again.
     * @param t4 the theme name
     */
    void thset(String t4) {
        prefs().edit().putString("theme", t4).remove("font").apply();
        recreate();
    }

    private String fonts() {
        Typeface m = face("pixel_operator_mono.ttf");
        Typeface po = face("pixel_operator.ttf");
        String k = prefs().getString("font", Theme.font(theme()));
        if (Theme.YOU.equals(theme())) k = "sys";
        if (k.equals("sys")) {
            UiHelper.init(Typeface.DEFAULT, Typeface.DEFAULT_BOLD, m, false, UiHelper.cap(po) / UiHelper.cap(Typeface.DEFAULT));
            return null;
        }
        String er = null;
        if (k.equals("file")) {
            try {
                Typeface r = cfont(new java.io.File(getFilesDir(), "font"));
                UiHelper.init(r, Typeface.create(r, 700, false), m, false, 1f);
                return null;
            } catch (IOException | IllegalArgumentException ex) {
                er = "error loading custom font: " + ex;
            }
        }
        UiHelper.init(po, face("pixel_operator_bold.ttf"), m, true, 1f);
        return er;
    }

    /**
     * Builds a typeface from a font file, w/ the system sans-serif as fallback for missing glyphs.
     * @param f the font file
     * @return   the typeface
     * @throws IOException              when the file doesn't read
     * @throws IllegalArgumentException when the file doesn't parse as a font
     */
    private static Typeface cfont(java.io.File f) throws IOException {
        android.graphics.fonts.Font ft = new android.graphics.fonts.Font.Builder(f).build();
        return new Typeface.CustomFallbackBuilder(new android.graphics.fonts.FontFamily.Builder(ft).build())
                .setSystemFallback("sans-serif").build();
    }

    /**
     * Loads one font from the assets.
     * @param f the file name under assets/fonts
     * @return the typeface
     * @throws RuntimeException when the asset is missing
     */
    private Typeface face(String f) {
        return Typeface.createFromAsset(getAssets(), "fonts/" + f);
    }

    /**
     * Keeps the screen and its inputs over a restart.
     * @param out the state bundle
     */
    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("vw", vw);
        out.putLong("tid", tid);
        out.putBoolean("srch", srch);
        out.putString("ft", ft);
        if (addPeopleThread != null) out.putLong("addPeople", addPeopleThread); // Messages (fork)
        out.putStringArray("to", to.toArray(new String[0]));
        out.putInt("nsub", nsub);
        out.putString("sect", sect);
        out.putString("spg", spg);
        out.putString("fwdt", fwdText);
        out.putString("fwdu", fwdUri);
        out.putString("pnum", pnum);
        out.putInt("pfr", pfr);
        out.putInt("dfr", dfr);
        out.putBoolean("arcv", arcv);
        out.putBoolean("trcv", trcv);
        out.putLongArray("pks", pks.stream().mapToLong(Long::longValue).toArray());
        out.putLong("tab", tab);
        out.putInt("efr", efr);
        if (fcp != null) {
            if (fnm != null) fcp.nm = fnm.getText().toString();
            out.putLong("fid", fcp.id);
            out.putString("fnm", fcp.nm);
            out.putInt("fps", fcp.pos);
            out.putInt("fty", fcp.ty);
            out.putBoolean("fun", fcp.unr);
            out.putInt("fal", fcp.al);
            out.putInt("fqs", fcp.qs);
            out.putInt("fqe", fcp.qe);
            out.putBoolean("fqo", fcp.qon);
            out.putString("fwd", fcp.wd);
            out.putLong("fmu", fcp.mu);
            out.putInt("fgn", fcp.gen);
            out.putBoolean("fhd", fcp.hid);
            out.putLongArray("fin", fcp.inc.stream().mapToLong(Long::longValue).toArray());
            out.putLongArray("fex", fcp.exc.stream().mapToLong(Long::longValue).toArray());
        }
    }

    /**
     * Takes a new start intent, such as a notification tap or a share.
     * @param it the intent
     */
    @Override
    protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        take(it);
    }

    /** Starts the RCS keepalive, the contacts watcher (w/ the contacts perm), sets the store listener and checks onboarding again. */
    @Override
    protected void onResume() {
        super.onResume();
        if (!phon && has(android.Manifest.permission.READ_CONTACTS)) {
            getContentResolver().registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, phw);
            phon = true;
        }
        Context apcx = getApplicationContext();
        work.execute(() -> {
            try {
                RcsKeep.start(apcx);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                hd.post(() -> notice("error starting RCS keepalive: " + ex));
            }
        });
        Db.watch(() -> hd.post(this::rlq));
        if (!prov) {
            getContentResolver().registerContentObserver(android.provider.Telephony.MmsSms.CONTENT_URI, true, prw);
            prov = true;
        }
        if (!subw) {
            getSystemService(SubscriptionManager.class).addOnSubscriptionsChangedListener(work, sbw);
            subw = true;
        }
        RcsKeep.lsn(() -> hd.post(() -> {
            if (vw == SETTINGS && sco != null && !isDestroyed()) lines(sco);
        }));
        if (!rsd && smsOwned()) {
            rsd = true;
            work.execute(() -> {
                try {
                    db.seed();
                } catch (IllegalStateException | SecurityException | android.database.SQLException ex) {
                    hd.post(() -> notice("error seeding contact colors: " + ex));
                }
                try {
                    db.rst();
                } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                    hd.post(() -> notice("error restoring RCS rows: " + ex));
                }
                try {
                    db.lmv();
                } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                    hd.post(() -> notice("error moving MLS rows: " + ex));
                }
                try {
                    db.vcs();
                    hd.post(this::reload);
                } catch (IllegalStateException | SecurityException | android.database.SQLException ex) {
                    hd.post(() -> notice("error tagging code chats: " + ex));
                }
            });
        }
        if (vw >= WELCOME) route();
        else if (vw == INBOX) lrows();
        else if (vw == CHAT && chat != null) chat.refresh();
        else if (vw == SETTINGS) settings();
        front = true;
        vis();
    }

    /** Messages (fork): true between onResume and onPause. */
    private boolean front;

    /** Messages (fork): tells Notify which chat is on screen (w/ the provider threads it shows), so it doesn't notify for it. */
    private void vis() {
        if (!(front && vw == CHAT && chat != null)) {
            Notify.OPEN = new long[0];
            return;
        }
        long t = tid;
        Notify.OPEN = new long[]{t};
        work.execute(() -> {
            try {
                java.util.ArrayList<Long> mp = db.shown(t);
                long[] a = new long[mp.size() + 1];
                a[0] = t;
                for (int k = 0; k < mp.size(); k++) a[k + 1] = mp.get(k);
                hd.post(() -> {
                    if (front && vw == CHAT && chat != null && tid == t) Notify.OPEN = a;
                });
            } catch (RuntimeException ex) {
                RcsClient.p("notify: reading the threads of chat " + t + " failed: " + ex);
            }
        });
    }

    /** Stops the store listener while the app is away. */
    @Override
    protected void onPause() {
        super.onPause();
        front = false;
        vis();
        Db.watch(null);
        RcsKeep.lsn(null);
    }

    /** Saves the chat draft and stops the worker. */
    @Override
    protected void onDestroy() {
        if (chat != null) chat.close();
        chat = null;
        if (subw) getSystemService(SubscriptionManager.class).removeOnSubscriptionsChangedListener(sbw);
        work.shutdown();
        if (phon) getContentResolver().unregisterContentObserver(phw);
        if (prov) getContentResolver().unregisterContentObserver(prw);
        super.onDestroy();
    }

    /** Opens the saved screen, or routes when there is none. */
    private void restore() {
        if (vw < 0 || vw >= WELCOME && vw != INFO || !smsOwned()) {
            route();
            return;
        }
        switch (vw) {
            case CHAT: chat(tid); break;
            case SETTINGS: settings(); break;
            case ADV: advanced(sect); break;
            case INFO: info(); break;
            case NEW: newChat(); break;
            case DETAILS: details(tid); break;
            case STICKERS: stickers(); break;
            case REACTS: reacts(); break;
            case PERSON: person(pnum); break;
            case FOLD: flist(); break;
            case FEDIT: fdraw(); break;
            default: inbox();
        }
    }

    /** Queues a redraw after a store change, at most every 300 ms. */
    private void rlq() {
        if (!hd.hasCallbacks(rld)) hd.postDelayed(rld, 300);
    }

    /** Draws the screen again after a store change, when the screen shows store data. */
    private void reload() {
        if (isDestroyed()) return;
        if (vw == INBOX) lrows();
        else if (vw == CHAT && chat != null) chat.refresh();
    }

    /**
     * Handles a start intent: a signed notification thread, an sms, smsto, mms, or mmsto link, or a share.
     * @param it the intent, or null
     * @return true when the intent opened a screen
     */
    private boolean take(Intent it) {
        if (it == null || !smsOwned()) return false;
        if (ACTION_NEW_CHAT.equals(it.getAction())) {
            to.clear();
            newChat();
            return true;
        }
        long th = it.getLongExtra(Notify.EXTRA_THREAD, 0);
        if (th != 0) {
            if (tsok(th, it.getStringExtra(EXTRA_SIG))) {
                chat(th);
            } else {
                inbox();
                notice("error opening chat " + th + ": the start intent has an invalid thread signature");
            }
            return true;
        }
        if (it.getBooleanExtra(Notify.EXTRA_LIST, false)) {
            inbox();
            return true;
        }
        Uri d = it.getData();
        if (d != null && d.getScheme() != null && d.getScheme().matches("sms|smsto|mms|mmsto")) {
            String bd = it.getStringExtra("sms_body");
            if (bd == null) bd = it.getStringExtra(Intent.EXTRA_TEXT);
            String sp = d.getSchemeSpecificPart().replaceFirst("^//", "").replaceFirst("\\?.*$", "");
            ArrayList<String> nums = new ArrayList<>();
            for (String p : sp.split("[,;]")) {
                String n = a4num(p);
                if (n != null) nums.add(n);
            }
            if (nums.isEmpty()) {
                fwdText = bd;
                fwdUri = null;
                newChat();
                return true;
            }
            if (vw < 0) inbox();
            String bdy4 = bd;
            work.execute(() -> {
                try {
                    long nt = db.lnew(String.join(", ", nums), nums.toArray(new String[0]), false);
                    if (bdy4 != null) db.draft(nt, bdy4, null);
                    hd.post(() -> {
                        if (!isDestroyed()) chat(nt);
                    });
                } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                    hd.post(() -> notice("error opening chat with " + String.join(", ", nums) + ": " + ex));
                }
            });
            return true;
        }
        if (Intent.ACTION_SEND_MULTIPLE.equals(it.getAction())) {
            ArrayList<Uri> us = streams(it); // Messages (fork): works on Android 11 and 12 too
            if (us == null || us.isEmpty()) {
                RcsClient.p("share of many files without a stream list: " + it);
                return false;
            }
            if (vw < 0) inbox();
            shcm(us, Cid.nz(it.getStringExtra(Intent.EXTRA_TEXT)));
            return true;
        }
        if (Intent.ACTION_SEND.equals(it.getAction())) {
            String mt = it.getType();
            Uri u = stream(it); // Messages (fork): works on Android 11 and 12 too
            String tx = it.getStringExtra(Intent.EXTRA_TEXT);
            if (u != null && mt != null && Stickers.accepts(mt)) {
                inbox();
                share(u, mt);
                return true;
            }
            if (u == null) {
                forward(tx == null ? "" : tx, null);
                return true;
            }
            if (vw < 0) inbox();
            shcp(u, tx == null ? "" : tx);
            return true;
        }
        return false;
    }

    /**
     * Asks what to do with a shared sticker file: send it in a chat or add it to the sticker packs.
     * @param u  the shared file
     * @param mt its mime type
     */
    private void share(Uri u, String mt) {
        UiHelper.choose(this, "Shared file", new String[]{"Send in a chat", "Add to stickers"}, -1, ix -> {
            if (ix == 0) {
                shcp(u, "");
                return;
            }
            work.execute(() -> {
                try {
                    // Messages (fork): same rule as attaching: only content shared from other apps
                    if (!"content".equals(u.getScheme()) || Shared.authority(this).equals(u.getAuthority())) {
                        throw new IOException("only files shared from other apps can be added");
                    }
                    Stickers.add(this, u, mt);
                    hd.post(this::stickers);
                } catch (IOException | RuntimeException ex) {
                    hd.post(() -> notice(ex.toString()));
                }
            });
        });
    }

    /**
     * Copies a shared file into files/shared on a worker, then opens the new chat screen w/ it.
     * @param u  the shared file
     * @param tx the shared text, or empty
     */
    private void shcp(Uri u, String tx) {
        Context ap = getApplicationContext();
        work.execute(() -> {
            String out = null, er = null;
            try {
                out = cpsh(ap, u);
            } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException ex) {
                er = "error copying shared file: " + ex;
            }
            String o2 = out, e2 = er;
            hd.post(() -> {
                if (isDestroyed()) return;
                if (e2 != null) notice(e2);
                else forward(tx, o2);
            });
        });
    }

    /**
     * Copies a shared file into the app share folder.
     * @param ap the app context
     * @param u  the shared file
     * @return the uri of the copy, as a string
     * @throws IOException              when the stream won't open or the copy fails
     * @throws IllegalArgumentException when the provider rejects the uri
     * @throws SecurityException        when the grant doesn't cover the uri
     */
    private static String cpsh(Context ap, Uri u) throws IOException {
        // Messages (fork): another app could hand over a file:// path (or this app's own file provider) that points
        // into this app's private data; only content from other apps is taken
        if (u == null || !"content".equals(u.getScheme()) || Shared.authority(ap).equals(u.getAuthority())) {
            throw new IOException("only files shared from other apps can be attached");
        }
        java.io.File f = null;
        try {
            String dn = Shared.displayName(ap, u);
            int dt = dn.lastIndexOf('.');
            String ext = dt > 0 ? dn.substring(dt + 1) : "";
            if (!ext.matches("[A-Za-z0-9]{1,10}")) ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(ap.getContentResolver().getType(u));
            f = Shared.make(ap, "share", ext == null ? "bin" : ext);
            try (java.io.InputStream in = ap.getContentResolver().openInputStream(u)) {
                if (in == null) throw new IOException("no stream for " + u);
                java.nio.file.Files.copy(in, f.toPath());
            }
            return Shared.uri(ap, f).toString();
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException ex) {
            if (f != null && f.exists() && !f.delete()) RcsClient.p("error deleting partial share copy " + f);
            throw ex;
        }
    }

    /**
     * Takes a share of many files.
     * The first file opens the picker. The rest wait in {@code fwdq} and go out as separate
     * messages right after the first send.
     * @param us the shared files
     * @param tx the shared text, or an empty string
     */
    private void shcm(ArrayList<Uri> us, String tx) {
        Context ap = getApplicationContext();
        work.execute(() -> {
            ArrayList<String> out = new ArrayList<>();
            String er = null;
            for (Uri u : us) {
                try {
                    out.add(cpsh(ap, u));
                } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException ex) {
                    er = "error copying shared file " + u + ": " + ex;
                    break;
                }
            }
            String e2 = er;
            hd.post(() -> {
                if (isDestroyed()) return;
                if (e2 != null) {
                    notice(e2);
                    return;
                }
                RcsClient.p("share of " + out.size() + " files, the first one opens the picker and " + (out.size() - 1) + " wait for the send");
                forward(tx, out.get(0));
                fwdq.addAll(out.subList(1, out.size()));
                // Messages (fork): say plainly that the other files go too, so nothing is sent unseen
                if (out.size() > 1) notice("Sharing " + out.size() + " files. The first one shows here; the other "
                        + (out.size() - 1) + " are sent right after it.");
            });
        });
    }

    /**
     * Signs a thread id for a start intent of Main.
     * @param cx any context
     * @param th the thread id
     * @return the signature for the {@code EXTRA_SIG} extra
     * @throws IllegalStateException when HmacSHA256 isn't there / the key doesn't load
     */
    static synchronized String tsig(Context cx, long th) {
        SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String k4 = sp.getString("tsk", "");
        if (k4.isEmpty()) {
            byte[] r4 = new byte[32];
            new java.security.SecureRandom().nextBytes(r4);
            k4 = android.util.Base64.encodeToString(r4, android.util.Base64.NO_WRAP);
            sp.edit().putString("tsk", k4).commit();
        }
        try {
            javax.crypto.Mac m4 = javax.crypto.Mac.getInstance("HmacSHA256");
            m4.init(new javax.crypto.spec.SecretKeySpec(android.util.Base64.decode(k4, android.util.Base64.NO_WRAP), "HmacSHA256"));
            byte[] h4 = m4.doFinal(Long.toString(th).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(h4, android.util.Base64.NO_WRAP | android.util.Base64.URL_SAFE);
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("error signing thread " + th + ": " + ex, ex);
        }
    }

    /**
     * Checks the thread signature of a start intent.
     * @param th the thread id
     * @param sg the signature from the intent, or null
     * @return true when the signature matches the thread
     * @throws IllegalStateException when HmacSHA256 isn't there / the key doesn't load
     */
    private boolean tsok(long th, String sg) {
        return sg != null && java.security.MessageDigest.isEqual(
                sg.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                tsig(this, th).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Tells if Messages holds the SMS role.
     * @return true when Messages is the default SMS app
     */
    private boolean smsOwned() {
        return getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_SMS);
    }

    /**
     * Gives the app settings store.
     * @return the shared preferences that RcsClient also reads
     */
    private SharedPreferences prefs() {
        return getSharedPreferences(Cid.PRF, 0);
    }

    /**
     * Shows one screen with the notice host on top and system bar and keyboard insets as padding.
     * @param v       the screen id
     * @param content the screen view
     */
    private void show(int v, View content) {
        int was = vw;
        if (chat != null && v != CHAT) {
            chat.close();
            chat = null;
        }
        vw = v;
        pop = null;
        vis(); // Messages (fork)
        if (v != INBOX) pks.clear();
        int u = UiHelper.unit(this);
        FrameLayout fr = new FrameLayout(this);
        fr.setBackgroundColor(UiHelper.DEEP);
        fr.addView(content, new FrameLayout.LayoutParams(-1, -1));
        notes = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.setMargins(12 * u, 8 * u, 12 * u, 0);
        fr.addView(notes, lp);
        fr.setOnApplyWindowInsetsListener((x, in) -> {
            Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            if (You.imeBusy(x)) return in;
            x.setPadding(b.left, b.top, b.right, b.bottom);
            You.bottom(x, b.bottom);
            return in;
        });
        You.ime(fr);
        You.frame(content);
        String pk = v + "|" + (v == SETTINGS ? spg : "") + "|" + (v == INBOX ? (arcv ? "a" : trcv ? "t" : "") : "")
                + "|" + (v == CHAT ? tid : 0);
        int dep = v == INBOX ? (arcv || trcv ? 1 : 0) : v == SETTINGS ? (spg.isEmpty() ? 1 : fromNews ? 3 : 2) : v == ADV ? 2 : 1;
        // Messages (fork): a settings page drawn again in place (a switch that shows / hides rows) keeps its scroll
        // and moves its rows instead of jumping
        ViewGroup contentNow = findViewById(android.R.id.content);
        Motion.PagePlaces pagePlaces = pk.equals(pageKey) && (v == SETTINGS || v == ADV) && contentNow != null
                && contentNow.getChildCount() > 0 ? Motion.rememberPage(contentNow.getChildAt(0)) : null;
        if (!pk.equals(pageKey) && pageKey != null) {
            boolean fwd = dep > pageDepth || dep == pageDepth && v != INBOX;
            You.leave(this, fr, fwd);
            You.enter(content, fwd);
        }
        View oldPage = contentNow != null && contentNow.getChildCount() > 0 ? contentNow.getChildAt(0) : null;
        if (pk.equals(pageKey)) keepInsets(oldPage, fr); // Messages (fork)
        pageKey = pk;
        pageDepth = dep;
        setContentView(fr);
        if (pagePlaces != null) Motion.animatePage(fr, pagePlaces); // Messages (fork)
        Motion.afterThemeChange(this); // Messages (fork): the new theme fades in over the old look
        backs();
    }

    /**
     * Messages (fork): gives a page that replaces the same page the old one's bar padding at once. The real
     * insets only arrive after the first frame, which would otherwise draw the page under the status bar and
     * then push it down: the small jump when a setting redraws its page.
     * @param old the page on screen now, or null
     * @param fr  the new page frame
     */
    private void keepInsets(View old, FrameLayout fr) {
        if (old == null || old == fr) return;
        fr.setPadding(old.getPaddingLeft(), old.getPaddingTop(), old.getPaddingRight(), old.getPaddingBottom());
        You.bottom(fr, old.getPaddingBottom());
    }

    /** Sets the back callback on each screen that has a screen behind it. */
    private void backs() {
        if (Build.VERSION.SDK_INT < 33) return;
        OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (bkc != null) d.unregisterOnBackInvokedCallback(bkc);
        bkc = null;
        if (root()) return;
        bkc = You.back(this, this::back);
        if (bkc == null) bkc = this::back;
        d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, bkc);
    }

    /**
     * Tells if Back leaves the app from this screen.
     * @return true on the inbox w/o search, the archived view, a menu, and the select mode, and on onboarding pages
     */
    private boolean root() {
        return vw == INBOX && !srch && !arcv && !trcv && pop == null && pks.isEmpty() || vw >= WELCOME && vw != INFO;
    }

    /** Goes one step back: closes a chat layer, ends search or opens the parent screen. */
    private void back() {
        switch (vw) {
            case CHAT:
                if (!chat.back()) inbox();
                break;
            case INBOX:
                if (unpop()) break;
                if (!pks.isEmpty()) {
                    sclr();
                    break;
                }
                if (arcv) {
                    arcv = false;
                    inbox();
                    break;
                }
                if (trcv) {
                    trcv = false;
                    inbox();
                    break;
                }
                if (srch && searchPage != null && searchPage.back()) break; // Messages (fork): See all closes first
                searchPage = null;
                srch = false;
                ft = "";
                inbox();
                break;
            case DETAILS:
                if (dfr == INBOX) inbox();
                else chat(tid);
                break;
            case PERSON:
                if (pfr == DETAILS) details(tid);
                else chat(tid);
                break;
            case SETTINGS:
                if (spg.isEmpty()) inbox();
                else {
                    spg = fromNews && !spg.equals("news") ? "news" : ""; // Messages (fork): back to What's New
                    fromNews = false;
                    settings();
                }
                break;
            case INFO: advanced(sect); break;
            case ADV:
            case FOLD:
            case STICKERS:
            case REACTS: settings(); break;
            case FEDIT: fdone(); break;
            case NEW:
                if (addPeopleThread != null) {
                    long group = addPeopleThread;
                    addPeopleThread = null;
                    to.clear();
                    details(group);
                } else {
                    nback();
                }
                break;
            default: inbox();
        }
    }

    /** Handles Back on Android 12L and older, where no back callback exists. */
    @Override
    public void onBackPressed() {
        if (root()) super.onBackPressed();
        else back();
    }

    /** Opens the first onboarding page that still needs the person, or the inbox. */
    private void route() {
        SharedPreferences sp = prefs();
        boolean off = sp.getBoolean("norcs", false);
        if (!smsOwned()) {
            welcome();
            return;
        }
        asks();
        if (!off && RcsKeep.need(this)) rcsPage();
        else if (!off && Dcl.blocked(this)) dclPage();
        else if (!You.on && !sp.getBoolean("bubseen", false)
                && bubp() == NotificationManager.BUBBLE_PREFERENCE_NONE) bubblePage();
        else inbox();
    }

    /** Asks once for the notification, contacts, and phone number perms that the SMS role didn't grant. */
    private void asks() {
        if (prefs().getBoolean("asked", false)) return;
        ArrayList<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && !has("android.permission.POST_NOTIFICATIONS")) {
            need.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!has(android.Manifest.permission.READ_CONTACTS)) need.add(android.Manifest.permission.READ_CONTACTS);
        if (!has(android.Manifest.permission.READ_PHONE_NUMBERS)) need.add(android.Manifest.permission.READ_PHONE_NUMBERS);
        prefs().edit().putBoolean("asked", true).apply();
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), PERMS);
    }

    /**
     * Tells if Messages holds one runtime permission.
     * @param p the permission name
     * @return true when Messages holds it
     */
    private boolean has(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Builds an onboarding page column.
     * @return the column, centered, with page padding
     */
    private LinearLayout page() {
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.setGravity(Gravity.CENTER_HORIZONTAL);
        cl.setPadding(24 * u, 48 * u, 24 * u, 24 * u);
        return cl;
    }

    /**
     * Adds a view to a column with a gap above it.
     * @param cl   the column
     * @param v    the view
     * @param gap  the gap in style pixels
     * @param wide true to fill the column width
     */
    private void put(LinearLayout cl, View v, int gap, boolean wide) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(wide ? -1 : -2, -2);
        lp.topMargin = gap * UiHelper.unit(this);
        cl.addView(v, lp);
    }

    /**
     * Builds one paragraph of body text.
     * @param s the text
     * @return the view
     */
    private TextView para(String s) {
        return UiHelper.text(this, s, UiHelper.TEXT, false);
    }

    /**
     * Draws the app logo from its 16 cell mask.
     * @param sc the cell size in style pixels
     * @return the logo view, hidden from screen readers
     */
    private View logo(int sc) {
        int c = sc * UiHelper.unit(this);
        View v = new View(this) {
            private final Paint pt = new Paint();

            /**
             * Draws each lit cell of the logo mask.
             * @param cv the canvas
             */
            @Override
            protected void onDraw(Canvas cv) {
                for (int y = 0; y < LOGO.length; y++) {
                    for (int x = 0; x < 16; x++) {
                        char ch = LOGO[y].charAt(x);
                        if (ch == ' ') continue;
                        pt.setColor(ch == 'W' ? 0xffffffff : 0xff000000);
                        cv.drawRect(x * c, y * c, (x + 1) * c, (y + 1) * c, pt);
                    }
                }
            }
        };
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(16 * c, LOGO.length * c));
        return v;
    }

    /** Shows the welcome page, which asks for the SMS role. */
    private void welcome() {
        LinearLayout cl = page();
        cl.addView(You.on ? You.logo(this, 96) : logo(6));
        put(cl, UiHelper.title(this, "Messages"), 24, false);
        TextView tx = UiHelper.text(this, "Messages must be your default SMS app to work.", UiHelper.DIM, false);
        tx.setGravity(Gravity.CENTER_HORIZONTAL);
        put(cl, tx, 8, true);
        put(cl, UiHelper.button(this, "Set as default SMS app", null, UiHelper.PRIMARY, UiHelper.LINK,
                () -> startActivityForResult(getSystemService(RoleManager.class)
                        .createRequestRoleIntent(RoleManager.ROLE_SMS), ROLE)), 24, false);
        show(WELCOME, UiHelper.scroll(this, cl));
    }

    /** Shows the RCS page, which pairs a companion device to unlock the SIM check. */
    private void rcsPage() {
        LinearLayout cl = page();
        cl.addView(You.on ? You.logo(this, 72) : logo(4));
        put(cl, UiHelper.title(this, "Turn on RCS"), 24, false);
        for (String s : RT) put(cl, para(s), 16, true);
        TextView lm = para("Learn more");
        lm.setTextColor(UiHelper.LINK);
        put(cl, lm, 16, true);
        put(cl, UiHelper.button(this, "Pair a device", null, RCS_FILL, RCS_LIGHT, this::pair), 24, false);
        LinearLayout fb = UiHelper.column(this);
        fb.addView(para("Skip the pairing. Plug in a computer with adb and run:"));
        put(fb, UiHelper.code(this, CODE), 8, true);
        put(fb, para("Then come back here."), 8, true);
        put(cl, UiHelper.fold(this, "Advanced user?", fb), 24, true);
        put(cl, UiHelper.link(this, "Don't set up RCS", this::noRcs), 16, false);
        show(RCS, UiHelper.scroll(this, cl));
    }

    /** Turns RCS off and moves on. */
    private void noRcs() {
        prefs().edit().putBoolean("norcs", true).apply();
        RcsKeep.start(getApplicationContext());
        route();
    }

    /**
     * Reads the bubble setting of the app.
     * @return a {@code BUBBLE_PREFERENCE_*} value
     */
    @SuppressWarnings("deprecation")
    private int bubp() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 31) return nm.getBubblePreference();
        return nm.areBubblesAllowed() ? NotificationManager.BUBBLE_PREFERENCE_ALL : NotificationManager.BUBBLE_PREFERENCE_NONE;
    }

    /**
     * Messages (fork): reads the one shared file of a share, on any Android version (the typed call is Android 13+).
     * @param it the share intent
     * @return the uri, or null
     */
    @SuppressWarnings("deprecation")
    private static Uri stream(Intent it) {
        if (Build.VERSION.SDK_INT >= 33) return it.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
        android.os.Parcelable p = it.getParcelableExtra(Intent.EXTRA_STREAM);
        return p instanceof Uri ? (Uri) p : null;
    }

    /**
     * Messages (fork): reads the shared files of a multi-file share, on any Android version.
     * @param it the share intent
     * @return the uris, or null
     */
    @SuppressWarnings("deprecation")
    private static ArrayList<Uri> streams(Intent it) {
        if (Build.VERSION.SDK_INT >= 33) return it.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class);
        ArrayList<android.os.Parcelable> ps = it.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (ps == null) return null;
        ArrayList<Uri> out = new ArrayList<>();
        for (android.os.Parcelable p : ps) if (p instanceof Uri) out.add((Uri) p);
        return out;
    }

    /** Opens the system companion device picker with the watch profile. */
    @SuppressWarnings("deprecation")
    private void pair() {
        AssociationRequest.Builder ab = new AssociationRequest.Builder();
        if (Build.VERSION.SDK_INT >= 31) ab.setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH);
        AssociationRequest rq = ab.build();
        CompanionDeviceManager.Callback cb = new CompanionDeviceManager.Callback() {
                    /**
                     * Messages (fork): Android 11 and 12 hand over the picker here instead of onAssociationPending.
                     * @param is the intent sender of the picker
                     */
                    @Override
                    public void onDeviceFound(IntentSender is) {
                        onAssociationPending(is);
                    }

                    /**
                     * Starts the pairing picker when the system asks for it.
                     * @param is the intent sender of the picker
                     */
                    @Override
                    public void onAssociationPending(IntentSender is) {
                        try {
                            startIntentSenderForResult(is, PAIR, null, 0, 0, 0);
                        } catch (IntentSender.SendIntentException ex) {
                            notice(ex.toString());
                        }
                    }

                    /**
                     * Moves on once the device pairs.
                     * @param ai the new association
                     */
                    @Override
                    public void onAssociationCreated(AssociationInfo ai) {
                        paired();
                    }

                    /**
                     * Shows the pairing error.
                     * @param er the error text
                     */
                    @Override
                    public void onFailure(CharSequence er) {
                        notice("Pairing failed: " + er);
                    }
                };
        // Messages (fork): the executor form is Android 13+; older versions take a handler
        if (Build.VERSION.SDK_INT >= 33) getSystemService(CompanionDeviceManager.class).associate(rq, getMainExecutor(), cb);
        else getSystemService(CompanionDeviceManager.class).associate(rq, cb, hd);
    }

    /** Marks the RCS page done, starts registration and moves on. Runs once per pairing. */
    private void paired() {
        if (vw != RCS) return;
        prefs().edit().putBoolean("rcsseen", true).putBoolean("norcs", false).apply();
        RcsKeep.register(this);
        route();
    }

    /** Shows the DCL page with the state of both GrapheneOS switches. */
    private void dclPage() {
        LinearLayout cl = page();
        cl.setGravity(Gravity.START);
        put(cl, UiHelper.title(this, "Allow DCL"), 0, false);
        put(cl, para(DCLT), 16, true);
        put(cl, para("1. Tap Open."), 8, true);
        put(cl, para("2. Pick Allowed."), 4, true);
        put(cl, para("3. Messages closes. Open it again."), 4, true);
        put(cl, dclRow("DCL via memory", Dcl.MEMORY), 24, true);
        put(cl, dclRow("DCL via storage", Dcl.STORAGE), 8, true);
        put(cl, UiHelper.link(this, "Don't set up RCS", this::noRcs), 24, false);
        show(DCL, UiHelper.scroll(this, cl));
    }

    /**
     * Builds one DCL switch row: the name, the state and an Open chip while blocked.
     * @param name the switch name
     * @param act  Dcl.MEMORY or Dcl.STORAGE
     * @return the row. A probe that fails with an IOException shows its raw text as the state.
     */
    private View dclRow(String name, String act) {
        int u = UiHelper.unit(this);
        String st;
        boolean ok = false;
        try {
            ok = Dcl.MEMORY.equals(act) ? Dcl.memoryAllowed(this) : Dcl.storageAllowed(this);
            st = ok ? "Allowed" : "Blocked";
        } catch (UncheckedIOException ex) {
            st = ex.toString();
        }
        LinearLayout rw = UiHelper.across(this);
        rw.setBackground(UiHelper.box(this, UiHelper.RAISED, UiHelper.DIVIDER, false));
        rw.setMinimumHeight(60 * u);
        rw.setPadding(16 * u, 0, 12 * u, 0);
        rw.addView(UiHelper.text(this, name, UiHelper.TEXT, true), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, -2, 1f);
        sl.setMarginStart(12 * u);
        rw.addView(UiHelper.text(this, st, ok ? UiHelper.SUCCESS : UiHelper.ERROR, false), sl);
        if (!ok) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(12 * u);
            rw.addView(UiHelper.chip(this, "Open", RCS_FILL, RCS_LIGHT,
                    () -> {
                        try {
                            startActivity(Dcl.page(this, act));
                        } catch (SecurityException | android.content.ActivityNotFoundException ex) {
                            notice("error opening the " + name + " page: " + ex);
                        }
                    }), lp);
        }
        return rw;
    }

    /** Shows the one-time chat bubbles page. */
    /** Shows both halves of a theme at once, light above the diagonal and dark below it. */
    private static final class Split extends View {
        private final Paint pt = new Paint();
        private final String nm;
        private final int u;

        /**
         * Creates the strip of a theme.
         * @param cx the activity
         * @param n4 the theme name
         */
        Split(Context cx, String n4) {
            super(cx);
            nm = n4;
            u = UiHelper.unit(cx);
            pt.setAntiAlias(false);
        }

        /**
         * Paints a row of bubbles for each half, then the seam between them.
         * @param c4 the canvas
         */
        @Override
        protected void onDraw(Canvas c4) {
            int w = getWidth(), h = getHeight();
            int[] keep = UiHelper.snap();
            for (int k = 0; k < 2; k++) {
                c4.save();
                Path p4 = new Path();
                if (k == 0) p4.moveTo(0, 0);
                else p4.moveTo(w, h);
                p4.lineTo(w, 0);
                p4.lineTo(0, h);
                p4.close();
                c4.clipPath(p4);
                Theme.load(nm, k == 1);
                half(c4, w, h);
                c4.restore();
            }
            UiHelper.rest(keep);
            pt.setColor(UiHelper.BORDER);
            c4.save();
            c4.translate(w / 2f, h / 2f);
            c4.rotate((float) Math.toDegrees(Math.atan2(-h, w)));
            float dg = (float) Math.hypot(w, h);
            c4.drawRect(-dg / 2, -u / 2f, dg / 2, u / 2f, pt);
            c4.restore();
        }

        /**
         * Paints the ground and two bubbles of the palette that is loaded.
         * @param c4 the canvas
         * @param w  the width
         * @param h  the height
         */
        private void half(Canvas c4, int w, int h) {
            pt.setColor(UiHelper.GROUND);
            c4.drawRect(0, 0, w, h, pt);
            pt.setColor(UiHelper.THEM);
            rr(c4, 8 * u, 10 * u, 8 * u + 52 * u, 10 * u + 18 * u, 2);
            pt.setColor(UiHelper.MINE);
            rr(c4, w - 8f * u - 60 * u, 36 * u, w - 8f * u, 36 * u + 18 * u, 1);
        }

        /**
         * Paints a bubble in the shape of the theme, w/ the tail corner kept square.
         * @param c4   the canvas
         * @param l4   the left edge
         * @param t4   the top edge
         * @param r4   the right edge
         * @param b4   the bottom edge
         * @param side 1 for the sent side, 2 for the received side
         */
        private void rr(Canvas c4, float l4, float t4, float r4, float b4, int side) {
            float ar = Math.min(UiHelper.RAD * u, (b4 - t4) / 2f);
            if (ar <= 0) {
                c4.drawRect(l4, t4, r4, b4, pt);
                return;
            }
            float[] f4 = {ar, ar, ar, ar, ar, ar, ar, ar};
            int fl = side == 1 ? 4 : 6;
            f4[fl] = 0;
            f4[fl + 1] = 0;
            Path p4 = new Path();
            p4.addRoundRect(new RectF(l4, t4, r4, b4), f4, Path.Direction.CW);
            c4.drawPath(p4, pt);
        }
    }

    /** Shows the theme choice once, on the first run. */
    private void themePage() {
        LinearLayout cl = page();
        put(cl, UiHelper.title(this, "Pick a look"), 24, false);
        put(cl, para("Both looks follow the dark or light mode of the phone. "
                + "You can change this later in Settings, under Appearance."), 16, true);
        put(cl, thcard(Theme.PIX, "Pixel", "Pixel font, square bubbles"), 24, true);
        put(cl, thcard(Theme.NRM, "Normal", "System font, rounded bubbles"), 16, true);
        put(cl, UiHelper.link(this, "Skip", () -> {
            prefs().edit().putBoolean("thseen", true).apply();
            route();
        }), 16, false);
        show(BUBBLES, UiHelper.scroll(this, cl));
    }

    /**
     * Builds a theme choice: a name, a line of detail, and a strip that shows the two halves split.
     * @param nm  the theme name
     * @param ttl the label
     * @param sub the detail line
     * @return the choice
     */
    private View thcard(String nm, String ttl, String sub) {
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.setBackground(new UiHelper.Box(this, UiHelper.RAISED, UiHelper.DIVIDER, UiHelper.GROUND, true));
        cl.setPadding(12 * u, 12 * u, 12 * u, 12 * u);
        cl.setOnClickListener(v -> {
            prefs().edit().putBoolean("thseen", true).apply();
            thset(nm);
        });
        cl.setContentDescription(ttl + ". " + sub);
        cl.addView(new Split(this, nm), new LinearLayout.LayoutParams(-1, 64 * u));
        put(cl, UiHelper.line(this, ttl, UiHelper.TEXT, true), 8, false);
        cl.addView(UiHelper.line(this, sub, UiHelper.DIM, false));
        return cl;
    }

    private void bubblePage() {
        LinearLayout cl = page();
        cl.addView(You.on ? You.logo(this, 72) : logo(4));
        put(cl, UiHelper.title(this, "Chat bubbles"), 24, false);
        put(cl, para("A bubble keeps a chat on top of any app on screen. Tap the bubble to open the chat. "
                + "Drag it to the bottom of the screen to close it."), 16, true);
        put(cl, UiHelper.button(this, "Turn on bubbles", null, UiHelper.PRIMARY, UiHelper.LINK, () -> {
            prefs().edit().putBoolean("bubseen", true).apply();
            startActivity(bubbles());
        }), 24, false);
        put(cl, UiHelper.link(this, "Not now", () -> {
            prefs().edit().putBoolean("bubseen", true).apply();
            route();
        }), 16, false);
        show(BUBBLES, UiHelper.scroll(this, cl));
    }

    /**
     * Builds the intent for the system bubble settings of this app.
     * @return the intent
     */
    private Intent bubbles() {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
    }

    /**
     * Takes the result of the role request, the pairing dialog, a chat picker or the sticker file picker.
     * @param rq   the request code
     * @param code the result code
     * @param data the result data, or null
     */
    @Override
    protected void onActivityResult(int rq, int code, Intent data) {
        super.onActivityResult(rq, code, data);
        if (rq == ROLE) route();
        else if (rq == PAIR && code == RESULT_OK) paired();
        else if (rq >= 40 && rq <= 47 && chat != null) chat.result(rq, code, data);
        else if (rq == STICK) Stickers.result(this, code, data);
        else if (rq == FONT && code == RESULT_OK && data != null && data.getData() != null) fset(data.getData());
        else if (rq == DUMP && code == RESULT_OK && data != null && data.getData() != null) dsave(data.getData());
        else if (rq == LOGS && code == RESULT_OK && data != null && data.getData() != null) LogShare.save(this, data.getData());
    }

    /**
     * Writes the debug dump zip into a picked document.
     * @param u the picked document
     */
    private void dsave(Uri u) {
        Context ap = getApplicationContext();
        work.execute(() -> {
            try (java.io.OutputStream os = ap.getContentResolver().openOutputStream(u)) {
                if (os == null) throw new IOException("no stream for " + u);
                Info.dump(ap, os, Info.text(ap));
            } catch (IOException | RuntimeException ex) {
                hd.post(() -> {
                    if (!isDestroyed()) notice("error writing the bug report: " + ex);
                });
            }
        });
    }

    /** Shows the Advanced info screen: raw lines in the mono face and a Copy all button. */
    private void info() {
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, "Advanced info"));
        LinearLayout bd = UiHelper.column(this);
        bd.setPadding(0, 0, 0, 16 * u);
        TextView tx = UiHelper.code(this, "Reading");
        tx.setTextColor(UiHelper.DIM);
        LinearLayout tp = UiHelper.across(this);
        tp.setGravity(android.view.Gravity.CENTER_VERTICAL);
        tp.addView(UiHelper.text(this, "Copy all", UiHelper.TEXT, false));
        UiHelper.Press cp = UiHelper.copy(this, "");
        cp.setEnabled(false);
        tp.addView(cp);
        side(bd, tp, 8);
        side(bd, tx, 8);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(INFO, cl);
        Context ap = getApplicationContext();
        work.execute(() -> {
            String s4;
            try {
                // Messages (fork): the screen and its Copy all button get the same redaction as the bug report, so
                // live RCS tokens and keys never show up or land on the clipboard
                s4 = LogShare.redact(Info.text(ap));
            } catch (RuntimeException ex) {
                s4 = "error reading the info: " + ex;
            }
            String r4 = s4;
            hd.post(() -> {
                if (vw != INFO || isDestroyed()) return;
                tx.setText(r4);
                tx.setTextColor(UiHelper.TEXT);
                UiHelper.Press c2 = UiHelper.copy(this, r4);
                tp.removeView(cp);
                tp.addView(c2);
            });
        });
    }

    /** Messages (fork): the SIM PLMN of Cape, whose entitlement server is upstream's built-in TS.43 test server. */
    private static final String CAPE_PLMN = "314560";

    /**
     * Runs the carrier TS.43 sign-in once on one SIM and shows the raw result.
     * @param sub the subscription id
     */
    private void ts43(int sub) {
        Context ap = getApplicationContext();
        run("TS.43 on sub " + sub, () -> {
            Tel tl = new Tel(ap, String.valueOf(sub));
            SharedPreferences sp = prefs();
            String fk = Tel.ICCN + tl.msis;
            boolean had = sp.getBoolean(fk, false);
            // Messages (fork): the test sends the SIM's IMSI and the IMEI to the entitlement server, so it only runs
            // against the server this carrier names, or Cape's built-in one on a Cape SIM (the PLMN upstream's
            // default server is for); any other carrier gets nothing sent
            String es, realm, version;
            try {
                Mcfg mc = Mcfg.get(ap, tl);
                es = !mc.es.isEmpty() ? mc.es : CAPE_PLMN.equals(tl.mnc) ? RcsClient.ES : "";
                realm = mc.rlm.isEmpty() ? RcsClient.ERLM : mc.rlm;
                version = mc.ev.isEmpty() ? RcsClient.EVER : mc.ev;
            } catch (IOException ex) {
                return "error reading the carrier settings: " + ex;
            }
            if (es.isEmpty()) return "This SIM's carrier has no TS.43 server, so nothing was sent";
            Ts43 t4 = new Ts43(new Http(), tl, es, realm, version);
            try {
                return "token " + t4.tmpTok() + ", steps " + t4.hist;
            } catch (IOException | SecurityException ex) {
                return "error running TS.43: " + ex + ", steps " + t4.hist;
            } finally {
                if (!had) sp.edit().remove(fk).commit();
            }
        });
    }

    /**
     * Copies a picked font file into app storage and switches to it.
     * @param u the picked document
     */
    private void fset(Uri u) {
        work.execute(() -> {
            String nm = "font";
            java.io.File tf = new java.io.File(getFilesDir(), "font.new");
            String er = null;
            try (Cursor c = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
                 java.io.InputStream in = getContentResolver().openInputStream(u)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) nm = c.getString(0);
                int dt = nm.lastIndexOf('.');
                String fn = dt > 0 ? nm.substring(0, dt) : nm;
                if (in == null) throw new IOException("no stream for " + u);
                java.nio.file.Files.copy(in, tf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                cfont(tf);
                java.nio.file.Files.move(tf.toPath(), new java.io.File(getFilesDir(), "font").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                prefs().edit().putString("font", "file").putString("fontn", fn).apply();
            } catch (IOException | RuntimeException ex) {
                tf.delete();
                er = "error loading " + nm + ": " + ex;
            }
            String e2 = er;
            hd.post(() -> {
                if (e2 != null) notice(e2);
                else recreate();
            });
        });
    }

    /** Shows the font list: Pixel Operator, System font, and Custom font. */
    private void fpick() {
        SharedPreferences sp = prefs();
        String k = sp.getString("font", Theme.font(theme()));
        int u = UiHelper.unit(this);
        LinearLayout ls = UiHelper.column(this);
        final android.app.Dialog[] dl = new android.app.Dialog[1];
        String[][] ops = {{"sys", "System font", null},
                {"file", "Custom font", k.equals("file") ? sp.getString("fontn", "") : null}};
        for (String[] op : ops) {
            LinearLayout it = UiHelper.column(this);
            it.setPadding(16 * u, 8 * u, 16 * u, 8 * u);
            it.setMinimumHeight(44 * u);
            it.setGravity(Gravity.CENTER_VERTICAL);
            boolean on = op[0].equals(k);
            it.addView(UiHelper.text(this, op[1], on ? UiHelper.LINK : UiHelper.TEXT, on));
            if (op[2] != null && !op[2].isEmpty()) it.addView(UiHelper.line(this, op[2], UiHelper.DIM, false));
            it.setContentDescription(op[2] == null ? op[1] : op[1] + ", " + op[2]);
            if (on) it.setStateDescription("Chosen");
            it.setOnClickListener(v -> {
                dl[0].dismiss();
                if (op[0].equals("file")) {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf",
                                    "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"}), FONT);
                } else if (!op[0].equals(k)) {
                    sp.edit().putString("font", op[0]).apply();
                    recreate();
                }
            });
            ls.addView(it, new LinearLayout.LayoutParams(-1, -2));
        }
        dl[0] = UiHelper.panel(this, "Font", ls, new String[0], n -> true);
    }

    /**
     * Shows a notice at the top right.
     * @param text the notice text, shown in full
     */
    @Override
    public void notice(String text) {
        UiHelper.notice(notes, text, null, null, "Close");
    }

    /**
     * Messages (fork): lets the next picture/file of an encrypted thread go as plain RCS.
     * @param t the thread id
     */
    @Override
    public void fplain(long t) {
        RcsClient.fpl(db, t);
    }

    /**
     * Messages (fork): reads what happened in a group chat.
     * @param t the thread id
     * @return the events, oldest first
     */
    @Override
    public List<GroupChat.Event> groupEvents(long t) {
        return GroupChat.events(db, t);
    }

    /**
     * Messages (fork): tells if this phone left or was removed from a group chat.
     * @param t the thread id
     * @return true when this phone isn't in the group anymore
     */
    @Override
    public boolean notInGroup(long t) {
        return GroupChat.notInGroup(db, t);
    }

    /**
     * Messages (fork): switches a chat that's set to Encrypted RCS over to unencrypted RCS, after the user said yes.
     * @param t the thread id
     */
    @Override
    public void switchToUnencrypted(long t) {
        db.smod(t, Db.RCS);
        RcsClient.p("settings: thread " + t + " switched from Encrypted RCS to Plaintext RCS (user said yes)");
    }

    /**
     * Lets a thread send w/o MLS for a day after an MLS setup error.
     * @param t the thread id
     */
    @Override
    public void mpln(long t) {
        RcsClient.mpln(db, t);
    }

    /**
     * Shows the inbox: the folder tabs, the chat list w/ pull to check, search, and the new chat box.
     * In search mode the bar holds the search field.
     */
    private void inbox() {
        // Messages (fork): the chat list shows who's typing, so it listens for typing changes while it's open
        if (You.on) typingListen(id -> {
            if (vw == INBOX) refl();
        });
        if (You.on && srch) {
            showSearchPage();
            return;
        }
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        if (srch) {
            EditText sf = UiHelper.field(this, "Search chats");
            sf.setText(ft);
            sf.setSingleLine(true);
            sf.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            sf.setContentDescription("Search chats");
            sf.addTextChangedListener(new TextWatcher() {
                /**
                 * Does nothing.
                 * @param s the text
                 * @param a the start
                 * @param b the count of old chars
                 * @param c the count of new chars
                 */
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                /**
                 * Does nothing.
                 * @param s the text
                 * @param a the start
                 * @param b the count of old chars
                 * @param c the count of new chars
                 */
                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                /**
                 * Saves the search text and filters the chat list.
                 * @param s the edited text
                 */
                @Override
                public void afterTextChanged(Editable s) {
                    ft = s.toString();
                    filt();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginEnd(12 * u);
            LinearLayout br = UiHelper.across(this);
            br.setMinimumHeight(56 * u);
            br.addView(UiHelper.iconButton(this, "back", "Close search", 0, UiHelper.TEXT, this::back));
            br.addView(sf, lp);
            nbar = br;
            sf.requestFocus();
            hd.post(() -> getSystemService(InputMethodManager.class).showSoftInput(sf, 0));
        } else if (arcv) {
            nbar = UiHelper.bar(this, this::back, "Back", null, "Archived");
        } else if (trcv) {
            nbar = UiHelper.bar(this, this::back, "Back", null, "Trash");
        } else {
            UiHelper.Press mb = UiHelper.iconButton(this, "more", "More", 0, UiHelper.TEXT, null);
            mb.setOnClickListener(vw -> {
                LinkedHashMap<String, Runnable> m = new LinkedHashMap<>();
                if (You.on) {
                    m.put("Archived", () -> {
                        arcv = true;
                        inbox();
                    });
                    m.put("Trash", () -> {
                        trcv = true;
                        inbox();
                    });
                    m.put("Settings", this::settings);
                }
                m.put("Mark all read", () -> lact("marking all chats read", () -> db.readAll()));
                popm(mb, m);
            });
            View sb = UiHelper.iconButton(this, "search", "Search", 0, UiHelper.TEXT, () -> {
                srch = true;
                inbox();
            });
            nbar = You.on ? UiHelper.bar(this, null, null, null, "Messages", sb, mb)
                    : UiHelper.bar(this, null, null, null, "Messages", sb, mb,
                    UiHelper.iconButton(this, "cog", "Settings", 0, UiHelper.TEXT, this::settings));
        }
        hbx = UiHelper.column(this, nbar);
        cl.addView(hbx);
        tbx = UiHelper.column(this);
        if (arcv || trcv) tbx.setVisibility(View.GONE);
        cl.addView(tbx);
        fls = db.fols();
        tbr = null;
        tset();
        box = UiHelper.column(this);
        box.setPadding(0, 0, 0, 72 * u);
        You.listPad(box);
        none = UiHelper.text(this, "", UiHelper.DIM, false);
        none.setPadding(16 * u, 16 * u, 16 * u, 16 * u);
        nfold = UiHelper.column(this);
        nfold.setPadding(16 * u, 16 * u, 16 * u, 16 * u);
        nfold.addView(UiHelper.text(this, "No chats match this folder", UiHelper.DIM, false));
        put(nfold, UiHelper.button(this, "Edit folder", null, UiHelper.PRIMARY, UiHelper.LINK, () -> fedit(tab, INBOX)), 12, false);
        arow = UiHelper.row(this, "Archived chats", "", chev(), () -> {
            arcv = true;
            inbox();
        });
        trow = UiHelper.row(this, "Trash", "", chev(), () -> {
            trcv = true;
            inbox();
        });
        cwarn = null;
        pl = new UiHelper.Pull(this, "Check for new messages", "Checking for new messages", this::pull);
        pl.addView(box, new FrameLayout.LayoutParams(-1, -2));
        pl.state(pulling);
        FrameLayout fr = new FrameLayout(this);
        fr.addView(pl, new FrameLayout.LayoutParams(-1, -1));
        You.sheet(fr);
        Runnable nc = () -> {
            to.clear();
            newChat();
        };
        UiHelper.Press add = You.on ? You.efab(this, "Start chat", "chat", nc)
                : UiHelper.iconButton(this, "plus", "New chat", UiHelper.PRIMARY, UiHelper.TEXT, nc);
        add.setMinWidth(48 * u);
        add.setMinHeight(48 * u);
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        ap.setMargins(0, 0, 16 * u, 16 * u);
        fab = srch || arcv || trcv ? null : add;
        if (fab != null) fr.addView(fab, ap);
        if (fab != null) Motion.shrinkOnScroll(add, pl); // Messages (fork): Start chat shrinks while scrolling down
        ycard = You.on && fab != null ? You.empty(this, nc) : null;
        if (ycard != null) fr.addView(ycard);
        acard = You.on && (arcv || trcv) ? You.empty(this, arcv
                ? "Chats you archive show here. To archive a chat, long press it in the inbox."
                : "Chats you delete wait here for 30 days, then they go for good.", null) : null;
        if (acard != null) fr.addView(acard);
        scard = You.on && srch ? You.empty(this, "", null) : null; // Messages (fork): no search match = the same card
        if (scard != null) fr.addView(scard);
        cl.addView(fr, new LinearLayout.LayoutParams(-1, 0, 1f));
        show(INBOX, cl);
        if (lst != null) fill(box, lst, lerr, lfs);
        lrows();
    }

    /** Messages (fork): the search page, or null while the chat list doesn't search. */
    private SearchPage searchPage;
    /** Messages (fork): the message the next opened chat shows first, or null for the newest. */
    private long[] openAtMessage;

    /** Messages (fork): shows the search page. Coming back from a chat shows the same results in the same place. */
    private void showSearchPage() {
        box = null; // there's no chat list on this page
        boolean first = searchPage == null;
        if (first) searchPage = new SearchPage(this, new SearchPage.Host() {
            @Override
            public void typed(String text) {
                ft = text;
            }

            @Override
            public List<SearchPage.ChatInfo> chats() {
                if (lst == null) return null;
                ArrayList<SearchPage.ChatInfo> chats = new ArrayList<>();
                for (Object[] row : lst) {
                    boolean inTrash = (Boolean) row[11];
                    if (inTrash || dels.contains((Long) row[0])) continue;
                    chats.add(new SearchPage.ChatInfo((Long) row[0], (String) row[1], (String[]) row[5],
                            ((String) row[2]).replaceAll("[\u200a\u200b]", ""), (Long) row[3], (Bitmap) row[6], (Integer) row[7]));
                }
                chats.sort((a, b) -> Long.compare(b.time, a.time));
                return chats;
            }

            @Override
            public View avatar(SearchPage.ChatInfo chat, int side) {
                if (chat.photo != null) return UiHelper.photo(Main.this, chat.photo, side);
                return yav(chat.members.length == 1 ? chat.members[0] : null, () -> UiHelper.avatar(Main.this, chat.title, chat.fill, side));
            }

            @Override
            public String time(long time) {
                return udate(time);
            }

            @Override
            public boolean numberMatches(String typed, String[] numbers) {
                return mnum(typed, numbers) != null;
            }

            @Override
            public void open(long chat, long[] place) {
                openAtMessage = place;
                chat(chat);
            }
        }, this::back, ft);
        else if (searchPage.view.getParent() != null) ((ViewGroup) searchPage.view.getParent()).removeView(searchPage.view);
        show(INBOX, searchPage.view);
        if (first) searchPage.showKeyboard();
        searchPage.refresh();
        lrows();
    }

    /** Reads the chat list and the folders on a worker and builds the rows. A call during a read runs once more after it. */
    private void lrows() {
        if (lbsy) {
            ldty = true;
            return;
        }
        lbsy = true;
        final int side = 44 * UiHelper.unit(this);
        work.execute(() -> {
            ArrayList<Object[]> rows = new ArrayList<>();
            ArrayList<String> bad = new ArrayList<>();
            HashMap<Long, Uri> photoLater = new HashMap<>(); // Messages (fork): photos decoded after the list shows
            String er;
            Db.Fs fs = null;
            db.purge(System.currentTimeMillis() - 2592000000L);
            try (Cursor rs = db.thrs()) {
                er = Cid.nz(rs.getExtras().getString("error"));
                fs = new Db.Fs(db);
                HashMap<Long, long[]> fl = db.tfl();
                boolean ck = fs.ctc() && has(android.Manifest.permission.READ_CONTACTS);
                long nag = System.currentTimeMillis() - 86400000L;
                while (rs.moveToNext()) {
                    String ms = Cid.nz(rs.getString(10));
                    String[] pe = ms.isEmpty() ? new String[0] : ms.split("\u001f", -1);
                    long t = rs.getLong(0);
                    boolean gp = !rs.isNull(6) && rs.getInt(6) == 1;
                    String nm = ttl(rs.getString(12), rs.getString(1), pe, gp);
                    String pv = Cid.nz(rs.getString(8));
                    if (rs.getInt(7) == 1) pv = "Draft: " + pv;
                    else if (!rs.isNull(5) && rs.getInt(5) == 1 && !pv.isEmpty()) pv = "You: " + pv;
                    int uc = rs.isNull(11) ? 0 : rs.getInt(11);
                    if (uc == 0 && !rs.isNull(4) && rs.getInt(4) == 1) uc = 1;
                    long[] f4 = fl.get(t);
                    if (uc == 0 && f4 != null && f4[2] == 1) uc = 1;
                    Bitmap ph = null;
                    Uri pu = !gp && pe.length == 1 ? photo(pe[0]) : null;
                    if (pu != null) {
                        ph = phs.get(pu.toString());
                        if (ph == null && You.on) {
                            // Messages (fork): a photo kept from last time, else a letter avatar until fillInLater
                            ph = InboxCache.cachedAvatar(this, pu.toString(), side);
                            if (ph != null) phs.put(pu.toString(), ph);
                            else photoLater.put(t, pu);
                        } else if (ph == null) {
                            try {
                                ph = Chat.decode(this, pu, side);
                                phs.put(pu.toString(), ph);
                            } catch (IOException ex) {
                                bad.add(nm + ": " + ex.getMessage());
                            }
                        }
                    }
                    int fc;
                    if (!gp && pe.length == 1) {
                        String ck4 = pe[0] + "\u001f" + nm;
                        Integer c = cols.get(ck4);
                        if (c == null) {
                            c = db.colr(pe[0], nm);
                            cols.put(ck4, c);
                        }
                        fc = c;
                    } else {
                        fc = Chat.fill(nm);
                    }
                    int kn = !ck || gp || pe.length != 1 ? -1 : Contacts.name(this, pe[0]) != null ? 1 : 0;
                    long ts = rs.getLong(3);
                    boolean nd = rs.getInt(7) != 1 && (rs.isNull(5) || rs.getInt(5) != 1) && ts < nag;
                    rows.add(new Object[]{t, nm, pv, ts, uc, pe, ph, fc, fs.kind(t, gp, pe, kn),
                            f4 != null && f4[1] > 0 && ts <= f4[1], f4 == null ? 0L : f4[0],
                            f4 != null && f4[3] > 0 && ts <= f4[3], nd, You.on ? quickRoute(t) : 0});
                }
            } catch (RuntimeException ex) {
                er = ex.toString();
            }
            rows.sort((a, b) -> {
                int p4 = Long.compare((Long) b[10], (Long) a[10]);
                if (p4 != 0) return p4;
                boolean ua = (Integer) a[4] > 0, ub = (Integer) b[4] > 0;
                return ua == ub ? 0 : ua ? -1 : 1;
            });
            final String err = er;
            final Db.Fs fz = fs;
            hd.post(() -> {
                lbsy = false;
                if (isDestroyed()) return;
                lst = rows;
                if (!dgo.isEmpty()) {
                    HashSet<Long> rs4 = new HashSet<>();
                    for (Object[] r : rows) rs4.add((Long) r[0]);
                    dgo.removeIf(x -> {
                        if (rs4.contains(x)) return false;
                        dels.remove(x);
                        return true;
                    });
                }
                lerr = err;
                lfs = fz;
                if (ldty) {
                    ldty = false;
                    lrows();
                }
                if (vw == INBOX && srch && searchPage != null) searchPage.refresh(); // Messages (fork)
                if (vw != INBOX || box == null) return;
                fill(box, rows, err, fz);
                if (!bad.isEmpty()) notice("Contact photo not loaded. " + String.join("; ", bad));
            });
            if (You.on) fillInLater(rows, photoLater, side, err, fz); // Messages (fork): badges + photos, after the list shows
        });
    }

    /**
     * Messages (fork): a chat's route badge for the first draw of the list: the one worked out this run, else the one
     * remembered from the last run (working it out takes a route check per chat, which made the list slow to show).
     * @param t the thread id
     * @return the route
     */
    private int quickRoute(long t) {
        long[] known = routes.get(t);
        return known != null ? (int) known[1] : InboxCache.rememberedRoute(this, t);
    }

    /**
     * Messages (fork): second pass over a shown chat list, on the worker: works out each chat's route badge and decodes
     * the contact photos that weren't kept, then redraws the rows that changed and remembers both for the next start.
     * @param rows       the rows just shown
     * @param photoLater the photos to decode, by thread id
     * @param side       the photo size in px
     * @param err        the read error of the list, or empty
     * @param fz         the folder snapshot
     */
    private void fillInLater(ArrayList<Object[]> rows, HashMap<Long, Uri> photoLater, int side, String err, Db.Fs fz) {
        ArrayList<Object[]> better = new ArrayList<>(rows.size());
        HashMap<Long, Integer> routesNow = new HashMap<>();
        ArrayList<String> bad = new ArrayList<>();
        boolean changed = false;
        for (Object[] row : rows) {
            Object[] r = row.clone();
            long t = (Long) r[0];
            int route = routeOf(t, (Long) r[3]);
            routesNow.put(t, route);
            if (route != (Integer) r[13]) {
                r[13] = route;
                changed = true;
            }
            Uri pu = photoLater.get(t);
            if (pu != null) {
                try {
                    Bitmap bm = Chat.decode(this, pu, side);
                    phs.put(pu.toString(), bm);
                    InboxCache.keepAvatar(this, pu.toString(), side, bm);
                    r[6] = bm;
                    changed = true;
                } catch (IOException ex) {
                    bad.add(r[1] + ": " + ex.getMessage());
                }
            }
            better.add(r);
        }
        InboxCache.rememberRoutes(this, routesNow);
        if (!changed && bad.isEmpty()) return;
        boolean redraw = changed;
        hd.post(() -> {
            if (isDestroyed() || lst != rows) return; // a newer read already replaced this list
            if (redraw) lst = better;
            if (vw != INBOX || box == null) return;
            if (redraw) fill(box, better, err, fz);
            if (!bad.isEmpty()) notice("Contact photo not loaded. " + String.join("; ", bad));
        });
    }

    /**
     * Builds the inbox rows, the folder tabs, and the select bar from the read data, reusing the row views that didn't change.
     * @param dest the row column
     * @param rows each {tid, title, preview, ts, unread count, members, photo or null, avatar fill, folder type bits, archived, pin time in ms or 0}
     * @param err  the read error, or empty
     * @param fz   the folder snapshot, or null when the read failed before it
     */
    private void fill(LinearLayout dest, List<Object[]> rows, String err, Db.Fs fz) {
        Motion.ListPlaces placesBefore = Motion.rememberList(dest); // Messages (fork): rows slide to new places
        dest.removeAllViews();
        if (!perr.isEmpty()) dest.addView(warn(perr));
        if (!err.isEmpty()) dest.addView(warn("Phone message history did not load: " + err));
        cwarn = null;
        if (fz != null) {
            fls = fz.fs;
            if (fz.ctc() && !has(android.Manifest.permission.READ_CONTACTS)) {
                cwarn = warn("Saved contacts and Unknown senders need the contacts permission.");
                dest.addView(cwarn);
            }
        }
        tct.clear();
        HashSet<Long> seen = new HashSet<>();
        String swipeRight = SwipeActions.right(this), swipeLeft = SwipeActions.left(this); // Messages (fork)
        for (Object[] r : rows) {
            long t = (Long) r[0];
            if (dels.contains(t)) continue;
            String nm = (String) r[1], pv = ((String) r[2]).replaceAll("[\u200a\u200b]", "");
            int uc = (Integer) r[4], kd = (Integer) r[8];
            if (!(Boolean) r[9]) {
                if (!hidn(kd, t)) tct.merge(0L, uc, Integer::sum);
                for (Db.Fol f : fls) if (f.has(kd, t, uc)) tct.merge(f.id, uc, Integer::sum);
            }
            String tm = udate((Long) r[3]);
            boolean pn = (Long) r[10] > 0, pk = pks.contains(t);
            boolean nd = (Boolean) r[12];
            String st = pks.isEmpty() ? null : pk ? "Selected" : "Not selected";
            // Messages (fork): while someone types, the preview says so (with moving dots)
            String typingNow = You.on ? typingWords(t, (Integer) r[8]) : "";
            String sg = nm + "\u001f" + pv + "\u001f" + tm + "\u001f" + uc + "\u001f" + r[7] + "\u001f"
                    + System.identityHashCode(r[6]) + "\u001f" + pn + "\u001f" + pk + "\u001f" + nd + "\u001f" + typingNow
                    + "\u001f" + r[13] + "\u001f" + swipeRight + "\u001f" + swipeLeft + "\u001f" + r[9] + "\u001f" + (kd & Db.TMU);
            Object[] hv = rvw.get(t);
            View rw;
            if (hv != null && sg.equals(hv[0])) {
                rw = (View) hv[1];
                if (rw.getParent() != null) ((ViewGroup) rw.getParent()).removeView(rw);
            } else {
                View lead = pk ? ptile() : r[6] != null ? UiHelper.photo(this, (Bitmap) r[6], 44)
                        : yav(((String[]) r[5]).length == 1 ? ((String[]) r[5])[0] : null, () -> UiHelper.avatar(this, nm, (Integer) r[7], 44));
                // Messages (fork): RCS chats (encrypted ones too) get a badge on the avatar's bottom right
                if (!pk && (Integer) r[13] > 0) lead = You.rcsBadge(this, lead);
                if (hv != null && shownPicked.contains(t) != pk) Motion.pop(lead); // Messages (fork): avatar <-> check
                boolean typingShown = !typingNow.isEmpty();
                CharSequence shownPreview = pv;
                if (typingShown) {
                    android.text.SpannableString words = new android.text.SpannableString(typingNow);
                    words.setSpan(new android.text.style.ForegroundColorSpan(UiHelper.PRIMARY), 0, words.length(), 0);
                    shownPreview = words;
                }
                rw = UiHelper.listRow(this, lead, nm, shownPreview, typingShown ? You.typingMark(this)
                                : pn ? UiHelper.glyphView(this, "pin", UiHelper.DIM, 1)
                                : nd ? UiHelper.glyphView(this, "reply", UiHelper.DIM, 1) : null,
                        tm, uc, UiHelper.PRIMARY, () -> {
                            if (pks.isEmpty()) chat(t);
                            else ptog(t);
                        }, () -> hold(t));
                rw.setContentDescription(nm + ", " + pv + ", " + tm + (uc > 0 ? ", " + uc + " unread" : "")
                        + (pn ? ", pinned" : "") + (nd ? ", waiting for your reply" : ""));
                if (pk && You.on) You.picked(rw);
                else if (pk) rw.setBackgroundColor(UiHelper.RAISED);
                boolean ar = (Boolean) r[9];
                long rts = (Long) r[3];
                String rnm = (String) r[1];
                // Messages (fork): what each swipe does comes from Settings > Chats > Swipe actions
                boolean muted = (kd & Db.TMU) != 0;
                Runnable rightRun = swipeAction(swipeRight, t, rnm, ar, rts, uc > 0, pn, muted);
                Runnable leftRun = swipeAction(swipeLeft, t, rnm, ar, rts, uc > 0, pn, muted);
                if (pks.isEmpty() && !trcv && (rightRun != null || leftRun != null)) {
                    rw = new UiHelper.Swipe(this, rw, SwipeActions.label(swipeRight, ar, uc > 0, pn, muted), rightRun,
                            SwipeActions.label(swipeLeft, ar, uc > 0, pn, muted), leftRun);
                    SwipeActions.colorLabels(rw, swipeRight, swipeLeft);
                    ((UiHelper.Swipe) rw).removes(SwipeActions.removesChat(swipeRight), SwipeActions.removesChat(swipeLeft));
                }
                rvw.put(t, new Object[]{sg, rw});
            }
            rw.setStateDescription(st);
            rw.setTag(new Object[]{(nm + " " + pv).toLowerCase(Locale.ROOT), r[5], t, kd, uc, r});
            seen.add(t);
            dest.addView(rw);
        }
        rvw.keySet().retainAll(seen);
        lok = err.isEmpty();
        dest.addView(arow);
        dest.addView(trow);
        dest.addView(none);
        dest.addView(nfold);
        tset();
        filt();
        sdraw(rows);
        shownPicked.clear(); // Messages (fork)
        shownPicked.addAll(pks);
        Motion.animateList(dest, placesBefore);
    }

    /**
     * Messages (fork): the chat list words for who's typing in a chat: "typing" in a 1:1 chat, "Sam is typing" /
     * "Sam and Maya are typing" / "3 people are typing" in a group, or empty when nobody types.
     * @param t    the thread id
     * @param kind the row's folder type bits (unused, kept for a later per-folder choice)
     * @return the words, or empty
     */
    private String typingWords(long t, int kind) {
        String[] typers = Tgm.typing(t);
        if (typers.length == 0) return "";
        if (!db.grp(t)) return "typing";
        if (typers.length == 1) return name(typers[0]) + " is typing";
        if (typers.length == 2) return name(typers[0]) + " and " + name(typers[1]) + " are typing";
        return typers.length + " people are typing";
    }

    /**
     * Builds the pick mark that takes the avatar slot of a picked row.
     * @return the mark, w/ its layout params set
     */
    private View ptile() {
        int u = UiHelper.unit(this);
        FrameLayout tl = new FrameLayout(this);
        tl.setBackground(new UiHelper.Box(this, UiHelper.PRIMARY, 0, UiHelper.DEEP, false));
        tl.addView(UiHelper.glyphView(this, "done", You.on ? You.ON_PRI : UiHelper.TEXT, 1), new FrameLayout.LayoutParams(16 * u, 16 * u, Gravity.CENTER));
        if (You.on) tl.setLayoutParams(new LinearLayout.LayoutParams(You.dp(this, 48), You.dp(this, 48)));
        tl.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (!You.on) tl.setLayoutParams(new LinearLayout.LayoutParams(44 * u, 44 * u));
        return tl;
    }

    /**
     * Draws the select mode over the inbox bar, the folder tabs, and the New chat button.
     * @param rows the read rows
     */
    private void sdraw(List<Object[]> rows) {
        HashSet<Long> vis = new HashSet<>();
        for (int k = 0; k < box.getChildCount(); k++) {
            View v = box.getChildAt(k);
            if (v.getVisibility() == View.VISIBLE && v.getTag() instanceof Object[]) vis.add((Long) ((Object[]) v.getTag())[2]);
        }
        if (pks.retainAll(vis)) {
            refl();
            return;
        }
        boolean on = !pks.isEmpty(), was = hbx.getChildAt(0) != nbar;
        if (on || was) {
            hbx.removeAllViews();
            hbx.addView(on ? sbar(rows) : nbar);
        }
        if (on == was) return;
        Motion.fadeIn(hbx.getChildAt(0), 150); // Messages (fork): the top bar changes w/ a quick fade
        if (on) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(hbx.getWindowToken(), 0);
        Motion.showButton(fab, !on); // Messages (fork): grows / shrinks instead of popping
        tbx.setVisibility(on || arcv || trcv ? View.GONE : View.VISIBLE);
        backs();
    }

    /**
     * Builds the select bar: the close button, the pick count, and the actions for the picked chats.
     * @param rows the read rows
     * @return the bar
     */
    private View sbar(List<Object[]> rows) {
        int u = UiHelper.unit(this);
        ArrayList<Object[]> ps = new ArrayList<>();
        LinkedHashMap<Long, String> dm = new LinkedHashMap<>();
        for (Object[] r : rows) {
            if (!pks.contains((Long) r[0])) continue;
            ps.add(r);
            dm.put((Long) r[0], (String) r[1]);
        }
        boolean ur = ps.stream().anyMatch(r -> (Integer) r[4] > 0);
        boolean pa = ps.stream().allMatch(r -> (Long) r[10] > 0);
        boolean aa = ps.stream().allMatch(r -> (Boolean) r[9]);
        boolean ma = ps.stream().allMatch(r -> ((Integer) r[8] & Db.TMU) != 0);
        if (You.on) return ysbar(ps, dm, ur, pa, aa, ma);
        LinearLayout br = UiHelper.across(this);
        br.setMinimumHeight(56 * u);
        br.setPadding(0, 0, 4 * u, 0);
        br.addView(UiHelper.iconButton(this, "close", "Close selection", 0, UiHelper.TEXT, this::sclr));
        TextView tt = UiHelper.line(this, pks.size() + " selected", UiHelper.TEXT, true);
        tt.setFontFeatureSettings("tnum");
        tt.setAccessibilityHeading(true);
        br.addView(tt, new LinearLayout.LayoutParams(0, -2, 1f));
        UiHelper.Flow fw = new UiHelper.Flow(this, 8);
        fw.setPadding(12 * u, 0, 12 * u, 8 * u);
        fw.addView(sact(ur ? "Mark as read" : "Mark as unread", ur ? "marking chats read" : "marking chats unread", ps, r -> {
            if (!ur) db.sunr((Long) r[0], true);
            else if ((Integer) r[4] > 0) markRead((Long) r[0]);
        }));
        fw.addView(sact(pa ? "Unpin" : "Pin", pa ? "unpinning chats" : "pinning chats", ps, r -> {
            if (pa || (Long) r[10] == 0) db.spin((Long) r[0], !pa);
        }));
        fw.addView(sact(aa ? "Unarchive" : "Archive", aa ? "unarchiving chats" : "archiving chats", ps, r -> {
            if (aa) db.sarc((Long) r[0], 0);
            else if (!(Boolean) r[9]) db.sarc((Long) r[0], Math.max(System.currentTimeMillis(), (Long) r[3]));
        }));
        fw.addView(sact(ma ? "Unmute" : "Mute", ma ? "unmuting chats" : "muting chats", ps, r -> {
            if (ma || ((Integer) r[8] & Db.TMU) == 0) db.scmu((Long) r[0], ma ? 0 : -1);
        }));
        fw.addView(UiHelper.chip(this, "Delete", UiHelper.RAISED, UiHelper.BORDER, () -> {
            pks.clear();
            drop(dm, "Deleted " + (dm.size() == 1 ? dm.values().iterator().next() : dm.size() + " chats"));
        }));
        return UiHelper.column(this, br, fw);
    }

    /**
     * Messages (fork): opens a web page in the browser.
     * @param url the address
     */
    private void web(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (android.content.ActivityNotFoundException ex) {
            notice("No browser to open " + url);
        }
    }

    /**
     * Messages (fork): tells if any active SIM line holds a live RCS registration.
     * @return true when a line reads Registered
     */
    private boolean rcsUp() {
        try {
            List<SubscriptionInfo> ls = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
            if (ls == null) return false;
            for (SubscriptionInfo in : ls) {
                if ("Registered".equals(RcsKeep.status(this, in.getSubscriptionId()))) return true;
            }
        } catch (SecurityException | IllegalStateException ex) {
            return false;
        }
        return false;
    }

    /**
     * Messages (fork): tells if a registration is running or waits for its SMS code on any active line.
     * @return true when a line reads Registering
     */
    private boolean rcsBusy() {
        try {
            List<SubscriptionInfo> ls = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
            if (ls == null) return false;
            for (SubscriptionInfo in : ls) {
                if ("Registering".equals(RcsKeep.status(this, in.getSubscriptionId()))) return true;
            }
        } catch (SecurityException | IllegalStateException ex) {
            return false;
        }
        return false;
    }

    /** Messages (fork): registers RCS now (like Advanced > Register) and redraws Settings w/ the result. */
    private void rcsTry() {
        notice("Registering RCS");
        Context ap = getApplicationContext();
        work.execute(() -> {
            String out;
            try {
                RcsClient.SUB = "";
                out = RcsClient.act(ap, "reg", "");
            } catch (RuntimeException ex) {
                out = ex.toString();
            }
            String fo = out;
            hd.post(() -> {
                if (isDestroyed()) return;
                RcsClient.p("settings: RCS register: " + fo);
                notice(rcsUp() ? "RCS is on" : "RCS couldn't register: " + fo);
                if (vw == SETTINGS) settings();
            });
        });
    }

    /** Messages (fork): the page on screen (screen, settings page, list view, chat) and how deep it is. */
    private String pageKey;
    private int pageDepth;

    /** Messages (fork): set to open the single-chat menu instead of the selection on the next hold. */
    private boolean ymenu;

    /**
     * Messages (fork): the Material 3 selection top bar: close, the count, archive, delete and an
     * overflow menu w/ the other actions (and the full chat menu when one chat is picked).
     */
    private View ysbar(ArrayList<Object[]> ps, LinkedHashMap<Long, String> dm, boolean ur, boolean pa, boolean aa,
            boolean ma) {
        LinkedHashMap<String, Runnable> m = new LinkedHashMap<>();
        m.put(ur ? "Mark as read" : "Mark as unread", () -> {
            lact(ur ? "marking chats read" : "marking chats unread", () -> ps.forEach(r -> {
                if (!ur) db.sunr((Long) r[0], true);
                else if ((Integer) r[4] > 0) markRead((Long) r[0]);
            }));
            sclr();
        });
        m.put(pa ? "Unpin" : "Pin", () -> {
            lact(pa ? "unpinning chats" : "pinning chats", () -> ps.forEach(r -> {
                if (pa || (Long) r[10] == 0) db.spin((Long) r[0], !pa);
            }));
            sclr();
        });
        m.put(ma ? "Unmute" : "Mute", () -> {
            lact(ma ? "unmuting chats" : "muting chats", () -> ps.forEach(r -> {
                if (ma || ((Integer) r[8] & Db.TMU) == 0) db.scmu((Long) r[0], ma ? 0 : -1);
            }));
            sclr();
        });
        if (ps.size() == 1) {
            long one = (Long) ps.get(0)[0];
            m.put("More options for this chat", () -> {
                sclr();
                ymenu = true;
                hold(one);
            });
        }
        UiHelper.Press more = UiHelper.iconButton(this, "more", "More options", 0, UiHelper.TEXT, null);
        more.setOnClickListener(v -> popm(more, m));
        // Messages (fork): the Trash page restores what's picked (the same call as the chat menu's Restore)
        if (trcv) {
            View restore = UiHelper.iconButton(this, "restore", "Restore", 0, UiHelper.TEXT, () -> {
                lact("restoring chats", () -> ps.forEach(r -> db.strash((Long) r[0], 0)));
                sclr();
            });
            View forever = UiHelper.iconButton(this, "delete", "Delete forever", 0, UiHelper.TEXT, () -> {
                pks.clear();
                drop(dm, "Deleted " + (dm.size() == 1 ? dm.values().iterator().next() : dm.size() + " chats"));
            });
            LinearLayout tb = UiHelper.bar(this, this::sclr, "Close selection", null, String.valueOf(pks.size()), restore, forever);
            UiHelper.swap(tb.getChildAt(0), "close");
            ((TextView) tb.getChildAt(1)).setFontFeatureSettings("tnum");
            return tb;
        }
        // Messages (fork): on the Archived page the button is an explicit Restore (unarchive)
        View arch = UiHelper.iconButton(this, aa ? "unarchive" : "archive", aa ? (arcv ? "Restore" : "Unarchive") : "Archive", 0, UiHelper.TEXT, () -> {
            lact(aa ? "unarchiving chats" : "archiving chats", () -> ps.forEach(r -> {
                if (aa) db.sarc((Long) r[0], 0);
                else if (!(Boolean) r[9]) db.sarc((Long) r[0], Math.max(System.currentTimeMillis(), (Long) r[3]));
            }));
            sclr();
        });
        View del = UiHelper.iconButton(this, "delete", "Delete", 0, UiHelper.TEXT, () -> {
            pks.clear();
            // Messages (fork): like Delete chat, picked chats go to the trash; only the Trash page deletes for good
            if (trcv) drop(dm, "Deleted " + (dm.size() == 1 ? dm.values().iterator().next() : dm.size() + " chats"));
            else trash(dm);
        });
        LinearLayout br = UiHelper.bar(this, this::sclr, "Close selection", null, String.valueOf(pks.size()), arch, del, more);
        UiHelper.swap(br.getChildAt(0), "close");
        ((TextView) br.getChildAt(1)).setFontFeatureSettings("tnum");
        return br;
    }

    /**
     * Builds a select bar chip that runs a store change on each picked chat and ends the select mode.
     * @param lb the chip label
     * @param wh what the change does, for the error text (for example "muting chats")
     * @param ps the picked rows
     * @param go the change for a row
     * @return the chip
     */
    private View sact(String lb, String wh, List<Object[]> ps, Consumer<Object[]> go) {
        return UiHelper.chip(this, lb, UiHelper.RAISED, UiHelper.BORDER, () -> {
            lact(wh, () -> ps.forEach(go));
            sclr();
        });
    }

    /**
     * Picks / unpicks a chat in the select mode.
     * @param t the thread id
     */
    private void ptog(long t) {
        if (!pks.remove(t)) pks.add(t);
        refl();
    }

    /** Ends the select mode. */
    private void sclr() {
        pks.clear();
        refl();
    }

    /**
     * Finds the row of a chat in the chat list.
     * @param t the thread id
     * @return the row, or null when the list has none for {@code t}
     */
    private View rfind(long t) {
        if (box == null) return null; // Messages (fork): the search page has no chat list
        for (int k = 0; k < box.getChildCount(); k++) {
            View v = box.getChildAt(k);
            if (v.getTag() instanceof Object[] && (Long) ((Object[]) v.getTag())[2] == t) return v;
        }
        return null;
    }

    /**
     * Handles a long press on a chat row.
     * @param t the thread id
     */
    private void hold(long t) {
        if (!pks.isEmpty() || You.on && !ymenu) {
            ptog(t);
            return;
        }
        ymenu = false;
        Object[] tg = (Object[]) rfind(t).getTag();
        String[] pe = (String[]) tg[1];
        boolean one = pe.length == 1 && ((Integer) tg[3] & 1) != 0;
        work.execute(() -> {
            boolean ac = false, bk = false;
            try {
                ac = one && !(has(android.Manifest.permission.READ_CONTACTS) && Contacts.name(this, pe[0]) != null);
            } catch (IllegalStateException ex) {
                hd.post(() -> notice("error reading contact " + pe[0] + ": " + ex));
            }
            if (one) {
                try {
                    bk = BlockedNumberContract.isBlocked(this, pe[0]);
                } catch (SecurityException ex) {
                    hd.post(() -> notice("error reading block state of " + pe[0] + ": " + ex));
                }
            }
            final boolean ac2 = ac, bk2 = bk;
            hd.post(() -> {
                if (!isDestroyed() && vw == INBOX) hmenu(t, ac2, bk2);
            });
        });
    }

    /**
     * Opens the chat menu at the row of a chat.
     * @param t  the thread id
     * @param ac true to offer Add contact
     * @param bk true when the number of a 1:1 chat is blocked
     */
    private void hmenu(long t, boolean ac, boolean bk) {
        View rw = rfind(t);
        if (rw == null) return;
        Object[] tg = (Object[]) rw.getTag();
        if (trcv) {
            LinkedHashMap<String, Runnable> tm = new LinkedHashMap<>();
            tm.put("Restore", () -> lact("restoring chat", () -> db.strash(t, 0)));
            tm.put("Delete forever", () -> {
                LinkedHashMap<Long, String> dm = new LinkedHashMap<>();
                dm.put(t, (String) ((Object[]) tg[5])[1]);
                drop(dm, "Deleted " + dm.get(t));
            });
            popm(rw, tm);
            return;
        }
        String[] pe = (String[]) tg[1];
        int kd = (Integer) tg[3], uc = (Integer) tg[4];
        boolean mu = (kd & Db.TMU) != 0, ar = (Boolean) ((Object[]) tg[5])[9];
        long ts = (Long) ((Object[]) tg[5])[3];
        boolean pn = (Long) ((Object[]) tg[5])[10] > 0;
        LinkedHashMap<String, Runnable> m = new LinkedHashMap<>();
        if (uc > 0) m.put("Mark as read", () -> lact("marking chat read", () -> markRead(t)));
        else m.put("Mark as unread", () -> lact("marking chat unread", () -> db.sunr(t, true)));
        m.put(mu ? "Unmute" : "Mute", () -> lact(mu ? "unmuting chat" : "muting chat", () -> db.scmu(t, mu ? 0 : -1)));
        m.put(pn ? "Unpin" : "Pin", () -> lact(pn ? "unpinning chat" : "pinning chat", () -> db.spin(t, !pn)));
        m.put(ar ? "Unarchive" : "Archive", () -> lact(ar ? "unarchiving chat" : "archiving chat",
                () -> db.sarc(t, ar ? 0 : Math.max(System.currentTimeMillis(), ts))));
        if (ac) m.put("Add contact", () -> addc(pe[0]));
        if (pe.length > 0) m.put("Add to group", () -> {
            to.clear();
            to.addAll(Arrays.asList(pe));
            newChat();
        });
        if (pe.length == 1 && (kd & 1) != 0) m.put(bk ? "Unblock" : "Block", () -> blk(pe[0], (String) ((Object[]) tg[5])[1], !bk, true));
        m.put("Details", () -> {
            dfr = INBOX;
            details(t);
        });
        m.put("Delete chat", () -> trash(t, (String) ((Object[]) tg[5])[1]));
        m.put("Select more", () -> ptog(t));
        popm(rw, m);
    }

    /**
     * Messages (fork): deletes chats for good after one confirmation.
     * @param ts the thread ids, each to its chat name
     * @param tx the notice text
     */
    private void drop(LinkedHashMap<Long, String> ts, String tx) {
        int groups = 0;
        for (long t : ts.keySet()) if (db.grp(t)) groups++;
        String what = ts.size() == 1 ? (groups == 1 ? "group" : "chat")
                : ts.size() + (groups == ts.size() ? " groups" : " chats");
        TextView body = UiHelper.text(this, "This can't be undone.", UiHelper.TEXT, false);
        UiHelper.panel(this, "Delete " + what + "?", body, new String[]{"Delete", "Cancel"}, button -> {
            if (button == 0) dropNow(ts, tx);
            return true;
        });
    }

    /**
     * Hides chats at once and deletes them when the Undo notice closes without Undo.
     * @param ts the thread ids, each to its chat name
     * @param tx the notice text
     */
    private void dropNow(LinkedHashMap<Long, String> ts, String tx) {
        Context ap = getApplicationContext();
        dels.addAll(ts.keySet());
        refl();
        Chat.undo(notes, tx, () -> {
            dels.removeAll(ts.keySet());
            refl();
        }, () -> new Thread(() -> {
            for (Map.Entry<Long, String> e : ts.entrySet()) {
                long t = e.getKey();
                try {
                    db.tdel(t);
                    Notify.clear(ap, t);
                    hd.post(() -> dgo.add(t));
                } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                    String er = "error deleting chat " + e.getValue() + ": " + ex;
                    hd.post(() -> {
                        dels.remove(t);
                        if (isDestroyed()) {
                            RcsClient.p(er);
                            return;
                        }
                        notice(er);
                        refl();
                    });
                }
            }
            hd.post(this::reload);
        }, "jj-del").start());
    }

    /**
     * Hides a chat and moves it to the trash when the Undo notice closes without Undo.
     * @param t  the thread id
     * @param nm the chat name, for the notice
     */
    private void trash(long t, String nm) {
        Context ap = getApplicationContext();
        dels.add(t);
        refl();
        Chat.undo(notes, "Moved " + nm + " to trash", () -> {
            dels.remove(t);
            refl();
        }, () -> new Thread(() -> {
            try {
                db.strash(t, System.currentTimeMillis());
                Notify.clear(ap, t);
                // Messages (fork): a trashed chat stays in the list data (the Trash page shows it), so it
                // stops being hidden here instead of waiting to disappear like a deleted chat
                hd.post(() -> dels.remove(t));
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                String er = "error moving " + nm + " to trash: " + ex;
                hd.post(() -> {
                    dels.remove(t);
                    if (isDestroyed()) {
                        RcsClient.p(er);
                        return;
                    }
                    notice(er);
                    refl();
                });
            }
            hd.post(this::reload);
        }, "jj-trash").start());
    }

    /**
     * Messages (fork): moves picked chats to the trash when the Undo notice closes without Undo.
     * @param ts the thread ids, each to its chat name
     */
    private void trash(LinkedHashMap<Long, String> ts) {
        Context ap = getApplicationContext();
        dels.addAll(ts.keySet());
        refl();
        Chat.undo(notes, "Moved " + (ts.size() == 1 ? ts.values().iterator().next() : ts.size() + " chats") + " to trash", () -> {
            dels.removeAll(ts.keySet());
            refl();
        }, () -> new Thread(() -> {
            long now = System.currentTimeMillis();
            for (Map.Entry<Long, String> e : ts.entrySet()) {
                long t = e.getKey();
                try {
                    db.strash(t, now);
                    Notify.clear(ap, t);
                    hd.post(() -> dels.remove(t)); // Messages (fork): see trash(long, String)
                } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                    String er = "error moving " + e.getValue() + " to trash: " + ex;
                    hd.post(() -> {
                        dels.remove(t);
                        if (isDestroyed()) {
                            RcsClient.p(er);
                            return;
                        }
                        notice(er);
                        refl();
                    });
                }
            }
            hd.post(this::reload);
        }, "jj-trash").start());
    }

    /**
     * Blocks / unblocks a number on a worker.
     * @param n  the number
     * @param nm the chat name, for the notice
     * @param on true to block
     * @param un true to show a notice w/ Undo after the change
     */
    private void blk(String n, String nm, boolean on, boolean un) {
        work.execute(() -> {
            try {
                bset(n, on);
                if (un) hd.post(() -> {
                    if (!isDestroyed()) UiHelper.notice(notes, (on ? "Blocked " : "Unblocked ") + nm, "Undo",
                            () -> blk(n, nm, !on, false), "Close");
                });
            } catch (SecurityException | IllegalArgumentException ex) {
                hd.post(() -> notice("error " + (on ? "blocking " : "unblocking ") + nm + ": " + ex));
            }
        });
    }

    /**
     * Writes the block state of a number to the system block list.
     * @param n  the number
     * @param on true to block
     * @throws SecurityException        when the system refuses the write, as it does for an app
     *         that is not the default SMS app / a user that can't block numbers
     * @throws IllegalArgumentException when the block list provider is missing / refuses the number
     */
    private void bset(String n, boolean on) {
        if (!on) {
            BlockedNumberContract.unblock(this, n);
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n);
        getContentResolver().insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, cv);
    }

    /** Builds the inbox rows again from the last read list. */
    private void refl() {
        if (vw == INBOX && box != null && lst != null) fill(box, lst, lerr, lfs);
    }

    /**
     * Messages (fork): the work a swipe does on one chat, the same calls the long-press menu makes.
     * @param action   one of the SwipeActions actions
     * @param thread   the thread id
     * @param name     the chat name (for the Moved to trash notice)
     * @param archived true when the chat is archived
     * @param lastTime the time of the chat's last message
     * @param unread   true when the chat has unread messages
     * @param pinned   true when the chat is pinned
     * @param muted    true when the chat is muted
     * @return the work, or null for None
     */
    private Runnable swipeAction(String action, long thread, String name, boolean archived, long lastTime,
                                 boolean unread, boolean pinned, boolean muted) {
        switch (action) {
            case SwipeActions.ARCHIVE:
                return () -> lact(archived ? "unarchiving chat" : "archiving chat",
                        () -> db.sarc(thread, archived ? 0 : Math.max(System.currentTimeMillis(), lastTime)));
            case SwipeActions.DELETE:
                return () -> trash(thread, name);
            case SwipeActions.READ:
                return unread ? () -> lact("marking chat read", () -> markRead(thread))
                        : () -> lact("marking chat unread", () -> db.sunr(thread, true));
            case SwipeActions.PIN:
                return () -> lact(pinned ? "unpinning chat" : "pinning chat", () -> db.spin(thread, !pinned));
            case SwipeActions.MUTE:
                return () -> lact(muted ? "unmuting chat" : "muting chat", () -> db.scmu(thread, muted ? 0 : -1));
            default:
                return null;
        }
    }

    /**
     * Opens a menu at a row of the chat list.
     * @param rw the row
     * @param m  the item labels, each to its action
     */
    private void popm(View rw, LinkedHashMap<String, Runnable> m) {
        unpop();
        int u = UiHelper.unit(this);
        FrameLayout fr = (FrameLayout) notes.getParent();
        Runnable[] gs = m.values().toArray(new Runnable[0]);
        View mn = UiHelper.scroll(this, UiHelper.menu(this, m.keySet().toArray(new String[0]), ix -> {
            unpop();
            gs[ix].run();
        }));
        int[] a = new int[2], b = new int[2];
        rw.getLocationInWindow(a);
        fr.getLocationInWindow(b);
        int top = a[1] - b[1] - fr.getPaddingTop(), dn = top + rw.getHeight();
        int ah = fr.getHeight() - fr.getPaddingTop() - fr.getPaddingBottom();
        mn.measure(View.MeasureSpec.makeMeasureSpec(fr.getWidth() - fr.getPaddingLeft() - fr.getPaddingRight() - 68 * u,
                View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(ah, View.MeasureSpec.AT_MOST));
        int h = mn.getMeasuredHeight();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.setMarginStart(68 * u);
        lp.topMargin = dn + h <= ah ? dn : top >= h ? top - h : Math.max(0, ah - h);
        You.anchor(lp, rw, fr, dn);
        FrameLayout ly = new FrameLayout(this);
        ly.setClickable(true);
        ly.setOnClickListener(v -> unpop());
        ly.addView(mn, lp);
        pop = ly;
        fr.addView(ly, fr.indexOfChild(notes), new FrameLayout.LayoutParams(-1, -1));
        // Messages (fork): the menu grows from the corner next to what opened it
        boolean menuRight = (Gravity.getAbsoluteGravity(lp.gravity, fr.getLayoutDirection())
                & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT;
        Motion.menuIn(mn, menuRight, lp.topMargin >= dn);
        backs();
    }

    /**
     * Closes the chat menu.
     * @return true when a menu was open
     */
    private boolean unpop() {
        if (pop == null) return false;
        Motion.menuOut(pop); // Messages (fork): fades out
        pop = null;
        backs();
        return true;
    }

    /**
     * Runs a store change on a worker and redraws the screen.
     * @param wh what the change does, for the error text (for example "muting chat")
     * @param go the change
     */
    private void lact(String wh, Runnable go) {
        work.execute(() -> {
            try {
                go.run();
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                hd.post(() -> notice("error " + wh + ": " + ex));
            }
            hd.post(this::reload);
        });
    }

    /**
     * Opens the contacts app to save a number as a new contact.
     * @param n the number
     */
    private void addc(String n) {
        Intent in = new Intent(ContactsContract.Intents.Insert.ACTION);
        in.setType(ContactsContract.RawContacts.CONTENT_TYPE);
        in.putExtra(ContactsContract.Intents.Insert.PHONE, n);
        startActivity(in);
    }

    /**
     * Builds a warning line in the error color, w/ a copy button.
     * @param s the raw text
     * @return the view
     */
    private View warn(String s) {
        if (You.on) return You.banner(this, s, "warning", UiHelper.ERROR);
        int u = UiHelper.unit(this);
        TextView tv = UiHelper.text(this, s, UiHelper.ERROR, false);
        tv.setTextIsSelectable(true);
        LinearLayout rw = UiHelper.across(this);
        rw.setPadding(16 * u, 4 * u, 4 * u, 4 * u);
        rw.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        rw.addView(UiHelper.copy(this, s));
        return rw;
    }

    /**
     * Gives the title of a chat: the saved name, the group name, or the contact name of the one member.
     * @param nk the saved name, null / empty when none
     * @param dn the stored display name
     * @param pe the member addresses
     * @param gp true for a group
     * @return the title
     */
    private String ttl(String nk, String dn, String[] pe, boolean gp) {
        String nm = Cid.nz(nk);
        if (!nm.isEmpty()) return nm;
        if (pe.length == 0) return Cid.nz(dn);
        if (!gp && pe.length == 1) return name(pe[0]);
        String[] ns = new String[pe.length];
        for (int k = 0; k < pe.length; k++) ns[k] = name(pe[k]);
        return String.join(", ", ns);
    }

    /**
     * Checks whether a folder takes a chat out of the All tab.
     * @param kd the type bits of the chat
     * @param t  the thread id
     * @return true when the chat stays out of All
     */
    private boolean hidn(int kd, long t) {
        for (Db.Fol f : fvis()) if (f.hides(kd, t)) return true;
        // Messages (fork): a hidden folder hides its chats too; a search still finds them
        for (Db.Fol f : fls) if (fhid(f.id) && f.holds(kd, t)) return true;
        return false;
    }

    /**
     * Messages (fork): styles the Hide folder button: tonal to hide, darker w/ Unhide once hidden.
     * @param b the button
     * @param h true when the folder is hidden
     */
    private void hstyle(UiHelper.Press b, boolean h) {
        int bg = h ? You.mix(You.SEC_C, 0xff000000, .45f) : You.SEC_C;
        b.setText(h ? "Unhide folder" : "Hide folder");
        b.setTextColor(h ? 0xffffffff : You.ON_SEC_C);
        android.graphics.drawable.GradientDrawable sh = You.round(this, bg, 100);
        if (h) sh.setStroke(You.dp(this, 1), You.OUT_V);
        b.setBackground(You.ripple(sh, null));
    }

    /** Messages (fork): the pref w/ the ids of the folders the user hid. */
    private static final String FHIDE = "fhide";
    /** Messages (fork): the pref that hides all folders. */
    private static final String NOFOLD = "nofold";

    /**
     * Messages (fork): checks whether the user hid a folder.
     * @param id the folder id
     * @return true when the folder is hidden
     */
    private boolean fhid(long id) {
        return prefs().getStringSet(FHIDE, Collections.emptySet()).contains(Long.toString(id));
    }

    /**
     * Messages (fork): hides or shows a folder, saved at once.
     * @param id the folder id
     * @param h  true to hide
     */
    private void fhid(long id, boolean h) {
        HashSet<String> s = new HashSet<>(prefs().getStringSet(FHIDE, Collections.emptySet()));
        if (h) s.add(Long.toString(id));
        else s.remove(Long.toString(id));
        prefs().edit().putStringSet(FHIDE, s).apply();
        tbr = null;
    }

    /**
     * Messages (fork): the folders that show as tabs. A hidden folder has no tab and hides no chat from All.
     * @return the shown folders, empty when all folders are hidden
     */
    private List<Db.Fol> fvis() {
        if (prefs().getBoolean(NOFOLD, false)) return Collections.emptyList();
        ArrayList<Db.Fol> r = new ArrayList<>();
        for (Db.Fol f : fls) if (!fhid(f.id)) r.add(f);
        return r;
    }

    /** Hides the rows outside the picked folder / the archived view / the search text, and shows the empty line that fits. */
    private void filt() {
        if (box == null) return;
        Db.Fol f = arcv || trcv ? null : ffind(tab);
        String q = ft.trim().toLowerCase(Locale.ROOT);
        int n = 0, all = 0, tot = 0, na = 0, nt = 0;
        for (int k = 0; k < box.getChildCount(); k++) {
            View v = box.getChildAt(k);
            if (!(v.getTag() instanceof Object[])) continue;
            tot++;
            Object[] tg = (Object[]) v.getTag();
            boolean ar = (Boolean) ((Object[]) tg[5])[9];
            boolean tr = (Boolean) ((Object[]) tg[5])[11];
            if (tr) nt++;
            else if (ar) na++;
            boolean in = trcv ? tr : !tr && (arcv ? ar : !ar && (f == null ? srch && !q.isEmpty() || !hidn((Integer) tg[3], (Long) tg[2]) : f.has((Integer) tg[3], (Long) tg[2], (Integer) tg[4])));
            if (in) all++;
            boolean ok = in && (!srch || q.isEmpty() || ((String) tg[0]).contains(q) || mnum(ft.trim(), (String[]) tg[1]) != null);
            v.setVisibility(ok ? View.VISIBLE : View.GONE);
            if (ok) n++;
        }
        if (cwarn != null) cwarn.setVisibility(f != null && (f.ty & 12) != 0 ? View.VISIBLE : View.GONE);
        nfold.setVisibility(f != null && all == 0 ? View.VISIBLE : View.GONE);
        rv(arow, na + (na == 1 ? " chat" : " chats"));
        arow.setVisibility(!arcv && !trcv && !srch && f == null && na > 0 && pks.isEmpty() ? View.VISIBLE : View.GONE);
        rv(trow, nt + (nt == 1 ? " chat" : " chats"));
        trow.setVisibility(!arcv && !trcv && !srch && f == null && nt > 0 && pks.isEmpty() ? View.VISIBLE : View.GONE);
        none.setText(arcv && all == 0 ? "Chats you archive show here. To archive a chat, long press it in the inbox."
                : trcv && all == 0 ? "Chats you delete wait here for 30 days, then they go for good."
                : f == null && tot == 0 && lok ? "Texts and RCS chats on this phone show here."
                : srch && all > 0 && n == 0 && !q.isEmpty() ? "No chat matches \"" + ft.trim() + "\"." : "");
        none.setVisibility(none.length() > 0 ? View.VISIBLE : View.GONE);
        if (acard != null) {
            boolean ae = (arcv || trcv) && all == 0;
            acard.setVisibility(ae ? View.VISIBLE : View.GONE);
            if (ae) none.setVisibility(View.GONE);
        }
        if (scard != null) {
            boolean se = srch && none.getVisibility() == View.VISIBLE;
            scard.setVisibility(se ? View.VISIBLE : View.GONE);
            if (se) {
                You.emptyText(scard, none.getText());
                none.setVisibility(View.GONE);
            }
        }
        if (ycard != null) {
            boolean em = !arcv && !trcv && !srch && f == null && tot == 0 && lok && pks.isEmpty();
            ycard.setVisibility(em ? View.VISIBLE : View.GONE);
            if (em) none.setVisibility(View.GONE);
            if (fab != null && pks.isEmpty()) Motion.showButton(fab, !em); // Messages (fork)
        }
    }

    /**
     * Messages (fork): builds an avatar whose fallback colors come from the address.
     * @param address the address, or null for a group / unknown
     * @param mk      builds the avatar
     * @return the avatar
     */
    private static <V extends View> V yav(String address, java.util.function.Supplier<V> mk) {
        You.nextSeed = You.on ? (address == null ? "" : address) : null;
        try {
            return mk.get();
        } finally {
            You.nextSeed = null;
        }
    }

    /** Messages (fork): the Material 3 empty chat list card, or null. */
    private View ycard;
    /** Messages (fork): the empty Archived / Trash card, or null. */
    private View acard;
    /** Messages (fork): the no-match card while searching, or null. */
    private View scard;

    /** Draws the folder tabs w/ their unread counts. */
    private void tset() {
        if (ffind(tab) == null) tab = 0;
        List<Db.Fol> fls = fvis();
        if (fls.isEmpty()) {
            tbx.removeAllViews();
            tbr = null;
            tids = null;
            return;
        }
        String[] ls = new String[fls.size() + 1];
        long[] ids = new long[ls.length];
        int sel = 0;
        for (int k = 0; k < ls.length; k++) {
            ids[k] = k == 0 ? 0 : fls.get(k - 1).id;
            String nm = k == 0 ? "All" : fls.get(k - 1).nm;
            Integer n = tct.get(ids[k]);
            ls[k] = n == null || n == 0 ? nm : nm + " " + n;
            if (ids[k] == tab) sel = k;
        }
        if (tbr != null && Arrays.equals(ids, tids) && UiHelper.retab(tbr, ls)) return;
        tids = ids;
        tbx.removeAllViews();
        tbr = UiHelper.tabs(this, ls, sel, k -> {
            tab = ids[k];
            tbr = null;
            tset();
            filt();
            Motion.fadeIn(box, 150); // Messages (fork): the list changes w/ a quick fade
        }, k -> {
            if (k == 0 || ids[k] == Db.FCODE) return false;
            fedit(ids[k], INBOX);
            return true;
        });
        tbx.addView(tbr);
    }

    /**
     * Finds a folder in the last read list.
     * @param id the folder id
     * @return the folder, or null for All / a folder that's gone
     */
    private Db.Fol ffind(long id) {
        for (Db.Fol f : fvis()) if (f.id == id) return f;
        return null;
    }

    /**
     * Finds one member that matches digits or a number prefix with a plus.
     * @param q  the search text
     * @param pe the member addresses
     * @return the matched address, or null
     */
    private static String mnum(String q, String[] pe) {
        String qn = q.replaceAll("[\\s().-]", "");
        if (!qn.matches("[+]?[0-9]+")) return null;
        boolean plus = qn.startsWith("+");
        String dig = qn.replace("+", "");
        for (String p : pe) {
            String pn = p.replaceAll("[\\s().-]", "");
            if (!pn.matches("[+]?[0-9]+")) continue;
            if (plus ? pn.startsWith(qn) : pn.replace("+", "").contains(dig)) return p;
        }
        return null;
    }

    /**
     * Formats a message date in the phone time zone: the time for today, else the date.
     * @param ts the time in ms
     * @return the text, empty for no date
     */
    private String udate(long ts) {
        if (ts <= 0) return "";
        if (DateUtils.isToday(ts)) return DateFormat.getTimeFormat(this).format(new java.util.Date(ts));
        return DateUtils.formatDateTime(this, ts, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
    }

    /** Checks each line for new RCS messages on a worker, then reads the list again. */
    private void pull() {
        if (pulling) return;
        // Messages (fork): w/ RCS chats off (or showing off after a failed registration) there's no RCS inbox to
        // check; texts arrive on their own, so a refresh just redraws the list, w/o an RCS warning
        if (You.on && (prefs().getBoolean("norcs", false) || !rcsUp())) {
            perr = "";
            pl.state(true);
            hd.postDelayed(() -> {
                if (vw != INBOX || isDestroyed()) return;
                pl.state(false);
                lrows();
            }, 400);
            return;
        }
        pulling = true;
        pl.state(true);
        work.execute(() -> {
            String out;
            try {
                out = RcsClient.pull(getApplicationContext(), db);
            } catch (RuntimeException ex) {
                out = ex.toString();
            }
            final String r = out;
            hd.post(() -> {
                pulling = false;
                boolean ok = !r.isEmpty() && Arrays.stream(r.split("; "))
                        .allMatch(s -> s.matches(".*: pull ok, [0-9]+ message\\(s\\)"));
                perr = ok ? "" : r.isEmpty() ? "No active SIM to check for messages." : You.on ? You.pullError(r) : r;
                if (vw != INBOX || isDestroyed()) return;
                pl.state(false);
                lrows();
            });
        });
    }

    /**
     * Opens one chat.
     * @param t the thread id
     */
    private void chat(long t) {
        if (chat != null) chat.close();
        tid = t;
        dfr = CHAT;
        chat = new Chat(this, this, t);
        chat.startAt(openAtMessage); // Messages (fork)
        openAtMessage = null;
        View v = chat.view();
        show(CHAT, v);
        work.execute(() -> {
            try {
                db.sunr(t, false);
                db.unstick(t);
                Notify.clear(getApplicationContext(), t);
                RcsClient.gfill(getApplicationContext(), db, t);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                hd.post(() -> notice("error opening chat " + t + ": " + ex));
            }
        });
        work.execute(() -> {
            try {
                boolean changed = You.on ? RcsClient.recapOpen(getApplicationContext(), db, t) : RcsClient.recap(getApplicationContext(), db, t);
                // Messages (fork): redraw RCS / SMS-MMS after the check even when the check found nothing new, since
                // another lookup (e.g. while picking people for a new group) may have finished after the chat opened
                if (changed || You.on) hd.post(() -> {
                    if (vw == CHAT && chat != null && tid == t) chat.retx();
                });
                if (You.on) RcsClient.p("open: thread " + t + " looks like " + (texting(t) ? "text (SMS/MMS)" : "RCS")
                        + ", person on RCS " + RcsClient.peerRcs(db, t) + ", route: " + RcsClient.hint(this, db, t));
            } catch (IOException | SecurityException ex) {
                hd.post(() -> notice("error checking RCS: " + ex.getMessage()));
            }
        });
    }

    /**
     * Shows the new chat screen: the To field, the picked numbers, the SIM choice and contact suggestions.
     * A forward or a share keeps its text and file in fwdText and fwdUri until the chat opens.
     */
    private void newChat() {
        if (You.on) { // Messages (fork): the Material You look has its own page
            newConversation();
            return;
        }
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, fwdText != null || fwdUri != null ? "Send to" : "New chat"));
        LinearLayout bd = UiHelper.column(this);
        bd.setPadding(0, 0, 0, 16 * u);
        EditText f = UiHelper.field(this, "Name or number");
        toField = f;
        f.setSingleLine(true);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        f.setContentDescription("To");
        side(bd, UiHelper.label(this, "To", f), 8);
        side(bd, f, 4);
        toErr = UiHelper.text(this, "", UiHelper.ERROR, false);
        toErr.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        toErr.setVisibility(View.GONE);
        side(bd, toErr, 4);
        LinearLayout pk = UiHelper.column(this);
        side(bd, pk, 8);
        trows(pk);
        put(bd, sims(NEW, 0, "With", this::newChat), 8, true);
        UiHelper.Press go = UiHelper.button(this, fwdText != null || fwdUri != null ? "Send" : "Start chat", null, UiHelper.PRIMARY, UiHelper.LINK, this::start);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
        gp.topMargin = 16 * u;
        gp.setMarginStart(16 * u);
        bd.addView(go, gp);
        bd.addView(UiHelper.header(this, "Suggestions"));
        LinearLayout sg = UiHelper.column(this);
        side(bd, sg, 0);
        f.setOnEditorActionListener((v, a, e) -> {
            if (a != EditorInfo.IME_ACTION_DONE) return false;
            if (a4ck(true) != null) trows(pk);
            return true;
        });
        f.addTextChangedListener(new TextWatcher() {
            /**
             * Does nothing.
             * @param s the text
             * @param a the start
             * @param b the count of old chars
             * @param c the count of new chars
             */
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            /**
             * Does nothing.
             * @param s the text
             * @param a the start
             * @param b the count of old chars
             * @param c the count of new chars
             */
            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            /**
             * Clears the recipient error and refreshes the suggestions for the typed text.
             * @param s the edited text
             */
            @Override
            public void afterTextChanged(Editable s) {
                if (toErr.getVisibility() == View.VISIBLE) terr("");
                sugq(sg, pk, s.toString().trim());
            }
        });
        cl.addView(UiHelper.scroll(this, bd), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(NEW, cl);
        sugq(sg, pk, "");
        f.requestFocus();
        hd.post(() -> getSystemService(InputMethodManager.class).showSoftInput(f, 0));
    }

    /** Messages (fork): the New conversation page on screen, or null. */
    private NewChatPage newPage;

    /** Messages (fork): shows New conversation, Add people (to a group) or Send to (a share) in the Material You look. */
    private void newConversation() {
        boolean adding = addPeopleThread != null, sending = fwdText != null || fwdUri != null;
        boolean several = adding || sending || !to.isEmpty();
        NewChatPage page = new NewChatPage(this, new NewChatPage.Host() {
            @Override
            public ArrayList<String> picked() {
                return to;
            }

            @Override
            public String name(String number) {
                return Main.this.name(number);
            }

            @Override
            public View avatar(String number, String name, int side) {
                return yav(number, () -> UiHelper.avatar(Main.this, name, db.colr(number, name), side));
            }

            @Override
            public void search(String typed) {
                sugq(null, null, typed);
            }

            @Override
            public void openChat(String number) {
                to.clear();
                to.add(number);
                toField.setText("");
                start();
            }

            @Override
            public void finish() {
                start();
            }

            @Override
            public boolean pickTyped() {
                return a4ck(true) != null;
            }

            @Override
            public void allowContacts() {
                requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS}, PERMS);
            }
        }, this::back, adding ? "Add people" : sending ? "Send to" : several ? "New group" : "New conversation",
                adding ? "Add" : sending ? "Send" : "Start chat", several, !several,
                adding ? noSimChoice() : sims(NEW, 0, "With", this::newChat));
        newPage = page;
        toField = page.field;
        toErr = page.error;
        show(NEW, page.view);
        sugq(null, null, "");
        page.field.requestFocus();
        hd.post(() -> getSystemService(InputMethodManager.class).showSoftInput(page.field, 0));
    }

    /** Messages (fork): a hidden view for pages without a SIM choice. */
    private View noSimChoice() {
        View none = new View(this);
        none.setVisibility(View.GONE);
        return none;
    }

    /**
     * Shows or hides the recipient error under the To field.
     * @param s the error, or empty to hide it
     */
    private void terr(String s) {
        toErr.setText(s);
        toErr.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * Builds one row for each picked number with a remove control.
     * @param pk the column that holds the rows
     */
    private void trows(LinearLayout pk) {
        pk.removeAllViews();
        int u = UiHelper.unit(this);
        for (String n : new ArrayList<>(to)) {
            String nm = name(n);
            LinearLayout rw = UiHelper.across(this);
            rw.setMinimumHeight(44 * u);
            rw.setBackground(UiHelper.box(this, UiHelper.RAISED, UiHelper.BORDER, false));
            rw.setPadding(12 * u, 0, 0, 0);
            String nf = Contacts.fmt(n);
            String lb = nm.equals(nf) ? nf : nm + " " + nf;
            rw.addView(UiHelper.line(this, lb, UiHelper.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            rw.addView(UiHelper.iconButton(this, "close", "Remove " + lb, 0, UiHelper.TEXT, () -> {
                to.remove(n);
                trows(pk);
            }));
            put(pk, rw, 4, true);
        }
    }

    /**
     * Normalizes one typed address: a phone number, a short code, a star code or an e-mail address.
     * @param raw the typed text
     * @return E.164 for a global number, the dialable portion for anything shorter, the address itself for e-mail, or null when nothing dialable is left
     */
    static String a4num(String raw) {
        String s = raw.trim();
        if (s.indexOf('@') > 0) {
            return Patterns.EMAIL_ADDRESS.matcher(s).matches() ? s : null;
        }
        if (!PhoneNumberUtils.isWellFormedSmsAddress(s)) {
            return null;
        }
        String np = PhoneNumberUtils.extractNetworkPortion(s);
        return np.matches("[+]?[0-9]{7,15}") ? PhoneNumberUtils.normalizeNumber(np) : np;
    }

    /**
     * Tells a global phone number apart from a short code, a star code and an e-mail address.
     * @param ad the stored address
     * @return true when RCS, MLS and MMS can carry it
     */
    static boolean a4ph(String ad) {
        return ad != null && ad.matches("[+]?[0-9]{7,15}");
    }

    /**
     * Checks the picked numbers plus the typed text, and shows the first fault under the field.
     * @param add true to move the typed numbers into the picked list when all pass
     * @return all numbers in order, or null on a fault
     */
    private ArrayList<String> a4ck(boolean add) {
        String raw = toField.getText().toString().trim();
        ArrayList<String> tok = new ArrayList<>();
        for (String p : raw.split("[,;\\n]+")) if (!p.trim().isEmpty()) tok.add(p.trim());
        if (!raw.isEmpty() && tok.isEmpty()) {
            terr("Enter a phone number.");
            return null;
        }
        ArrayList<String> all = new ArrayList<>(to);
        all.addAll(tok);
        if (all.isEmpty()) {
            terr("Enter one or more phone numbers.");
            return null;
        }
        ArrayList<String> out = new ArrayList<>();
        for (String v : all) {
            String n = a4num(v);
            if (n == null) {
                terr("Check " + v + ". Enter a phone number, a short code or an e-mail address.");
                return null;
            }
            if (out.contains(n)) {
                terr("Remove or edit the duplicate number " + v + ".");
                return null;
            }
            out.add(n);
        }
        terr("");
        if (add && !tok.isEmpty()) {
            to.clear();
            to.addAll(out);
            toField.setText("");
        }
        return out;
    }

    /** Opens a chat with the picked numbers and puts a forward or share in its draft. */
    private void start() {
        ArrayList<String> ns = a4ck(true);
        if (ns == null) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(toField.getWindowToken(), 0);
        if (addPeopleThread != null) {
            addPickedPeople(addPeopleThread, ns);
            return;
        }
        int sub4 = nsub;
        String fwt4 = fwdText, fwu4 = fwdUri;
        ArrayList<String> rest = new ArrayList<>(fwdq); // Messages (fork): the share's other files
        if ((fwt4 != null || fwu4 != null) && ns.size() > 1) {
            shareEach(ns, sub4, fwt4, fwu4, new ArrayList<>(fwdq));
            return;
        }
        work.execute(() -> {
            try {
                long known = You.on && ns.size() == 1 ? db.chatWith(ns.get(0)) : 0L; // Messages (fork): the chat we already have
                long t = known != 0L ? known : db.lnew(String.join(", ", ns), ns.toArray(new String[0]), false);
                if (sub4 >= 0) db.ssb(t, sub4);
                if (fwt4 != null || fwu4 != null) {
                    db.draft(t, fwt4 == null ? "" : fwt4, fwu4);
                    ShareQueue.put(db, t, fwu4, rest); // Messages (fork): they wait w/ this chat's draft
                }
                hd.post(() -> {
                    if (vw != NEW || isDestroyed()) return;
                    to.clear();
                    nsub = -1;
                    fwdText = null;
                    fwdUri = null;
                    fwdq.clear();
                    chat(t);
                });
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                hd.post(() -> notice("error starting chat with " + String.join(", ", ns) + ": " + ex));
            }
        });
    }

    /**
     * Sends the shared content to each recipient as a separate chat.
     * @param ns  the recipient numbers
     * @param sb  the chosen subscription id, or -1
     * @param tx  the shared text, or null
     * @param ur  the shared file uri, or null
     * @param fq  the queued extra files
     */
    private void shareEach(ArrayList<String> ns, int sb, String tx, String ur, ArrayList<String> fq) {
        to.clear();
        nsub = -1;
        fwdText = null;
        fwdUri = null;
        fwdq.clear();
        inbox();
        work.execute(() -> {
            int ok = 0;
            String er = null;
            try {
                for (String n : ns) {
                    long t = db.lnew(n, new String[]{n}, false);
                    if (sb >= 0) db.ssb(t, sb);
                    String r = RcsClient.send(this, db, t, tx == null ? "" : tx, ur, "", "");
                    if (!Later.sent(r)) {
                        er = r;
                        continue;
                    }
                    for (String u : fq) RcsClient.send(this, db, t, "", u, "", "");
                    ok++;
                }
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                er = String.valueOf(ex);
            }
            int done = ok;
            String e4 = er;
            hd.post(() -> notice(e4 == null ? "Shared to " + done + " chats."
                    : "Shared to " + done + " chats. One or more did not send: " + e4));
        });
    }

    /** Leaves the new chat screen. A non-empty list gets an Undo notice on the inbox. */
    private void nback() {
        if (toField != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(toField.getWindowToken(), 0);
            String tx = toField.getText().toString().trim();
            if (!tx.isEmpty()) to.add(tx);
        }
        ArrayList<String> kept = new ArrayList<>(to);
        ArrayList<String> kq4 = new ArrayList<>(fwdq);
        String ft2 = fwdText, fu2 = fwdUri;
        to.clear();
        fwdText = null;
        fwdUri = null;
        fwdq.clear();
        inbox();
        if (kept.isEmpty() && ft2 == null && fu2 == null) return;
        Chat.undo(notes, "Recipient list cleared.", () -> {
            to.addAll(kept);
            fwdText = ft2;
            fwdUri = fu2;
            newChat();
            fwdq.addAll(kq4);
        }, () -> { });
    }

    /**
     * Lists contact numbers that match the typed text, or all contacts when it is empty.
     * @param sg the suggestion column
     * @param pk the picked number column
     * @param q  the typed text
     */
    private void sugq(LinearLayout sg, LinearLayout pk, String q) {
        final int g = ++sgn;
        if (!has(android.Manifest.permission.READ_CONTACTS)) {
            if (You.on) { // Messages (fork)
                newPage.showNote("Allow contacts to pick people by name", true);
                return;
            }
            sg.removeAllViews();
            sg.addView(UiHelper.text(this, "Contact suggestions need the contacts permission.", UiHelper.DIM, false));
            sg.addView(UiHelper.link(this, "Allow contacts", () ->
                    requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS}, PERMS)));
            return;
        }
        work.execute(() -> {
            ArrayList<String[]> rs = new ArrayList<>();
            ArrayList<NewChatPage.Contact> found = new ArrayList<>(); // Messages (fork)
            String er = "";
            Uri cu = q.isEmpty() ? ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                    : Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q));
            try (Cursor c = getContentResolver().query(cu, new String[]{
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.LABEL,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC")) {
                if (c == null) throw new IllegalStateException("The contacts provider returned no cursor.");
                // Messages (fork): the contact id and the number's label (Mobile, Work...) too, so a contact with
                // several numbers can show as one row
                while (c.moveToNext() && rs.size() < 60) {
                    CharSequence label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(getResources(),
                            c.isNull(3) ? 0 : c.getInt(3), Cid.nz(c.getString(4)));
                    rs.add(new String[]{Cid.nz(c.getString(0)), Cid.nz(c.getString(1))});
                    if (You.on) found.add(new NewChatPage.Contact(Cid.nz(c.getString(0)), Cid.nz(c.getString(1)),
                            Cid.nz(c.getString(2)), String.valueOf(label), contactPicture(c.getString(5))));
                }
            } catch (RuntimeException ex) {
                er = ex.toString();
                RcsClient.err("new conversation: reading contacts", ex); // Messages (fork)
            }
            final String err = er;
            hd.post(() -> {
                if (g != sgn || vw != NEW || isDestroyed()) return;
                if (You.on) { // Messages (fork)
                    if (err.isEmpty()) newPage.showContacts(found, q);
                    else newPage.showNote("Contacts didn't load", false);
                    return;
                }
                sugs(sg, pk, rs, err, q);
            });
        });
    }

    /**
     * Builds the suggestion rows. A tap adds the number to the picked list.
     * @param sg  the suggestion column
     * @param pk  the picked number column
     * @param rs  each {name, number}
     * @param err the read error, or empty
     * @param q   the typed text
     */
    private void sugs(LinearLayout sg, LinearLayout pk, List<String[]> rs, String err, String q) {
        sg.removeAllViews();
        int u = UiHelper.unit(this);
        if (!err.isEmpty()) {
            sg.addView(warn("Contacts did not load: " + err));
            return;
        }
        if (rs.isEmpty()) {
            String n = a4num(q);
            sg.addView(UiHelper.text(this, q.isEmpty() ? "Contacts with a phone number show here."
                    : n != null ? "No contact has this address. Tap Start chat to send to it."
                    : "No contact matches \"" + q + "\".", UiHelper.DIM, false));
            return;
        }
        for (String[] r : rs) {
            String nm = r[0].isEmpty() ? r[1] : r[0];
            LinearLayout rw = UiHelper.across(this);
            rw.setMinimumHeight(52 * u);
            rw.addView(yav(r[1], () -> UiHelper.avatar(this, nm, db.colr(r[1], nm), 40)));
            LinearLayout tx = UiHelper.column(this, UiHelper.line(this, nm, UiHelper.TEXT, false),
                    UiHelper.line(this, r[1], UiHelper.DIM, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginStart(12 * u);
            rw.addView(tx, lp);
            rw.setContentDescription(nm + ", " + r[1]);
            rw.setOnClickListener(v -> {
                String n = a4num(r[1]);
                if (n == null) {
                    terr("Check " + r[1] + ". Enter a phone number, a short code or an e-mail address.");
                    return;
                }
                if (!to.contains(n)) to.add(n);
                toField.setText("");
                trows(pk);
            });
            sg.addView(rw);
        }
    }

    /** Messages (fork): small contact pictures already read, by uri. */
    private final java.util.concurrent.ConcurrentHashMap<String, Bitmap> contactPictures = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Messages (fork): reads the small picture of a contact. Worker thread.
     * @param uri the picture's uri, or null
     * @return the picture, or null when there's none or it doesn't open
     */
    private Bitmap contactPicture(String uri) {
        if (uri == null) return null;
        Bitmap known = contactPictures.get(uri);
        if (known != null) return known;
        try {
            Bitmap picture = Chat.decode(this, Uri.parse(uri), You.dp(this, 40));
            contactPictures.put(uri, picture);
            return picture;
        } catch (IOException | RuntimeException ex) {
            return null; // the letter avatar takes its place
        }
    }

    /**
     * Opens the new chat screen to send a text or a file to a picked chat.
     * @param text the text, or empty
     * @param uri  the file uri, or null
     */
    public void forward(String text, String uri) {
        fwdText = text;
        fwdUri = uri;
        fwdq.clear();
        to.clear();
        newChat();
    }

    /**
     * Gives the app default SIM for new chats.
     * @return the subscription id from Settings, else the phone default, or -1
     */
    private int adef() {
        int sb = Tel.dsub(this);
        return sb < 0 ? SubscriptionManager.getDefaultSmsSubscriptionId() : sb;
    }

    /**
     * Gives the SIM that sends: the pinned SIM, else the app default.
     * @param pin the pinned subscription id, or -1
     * @return the subscription id
     * @throws IOException when that SIM is not active
     */
    private int usub(int pin) throws IOException {
        int sb = pin >= 0 ? pin : adef();
        if (sb < 0 || getSystemService(SubscriptionManager.class).getActiveSubscriptionInfo(sb) == null) {
            throw new IOException("Choose an active sending line.");
        }
        return sb;
    }

    /**
     * Names a SIM by its phone number, or by its slot while no source gave the number yet.
     * @param sb the subscription id
     * @return the number, or "Unavailable SIM" when the SIM is not active
     */
    private String uline(int sb) {
        SubscriptionManager sm = getSystemService(SubscriptionManager.class);
        SubscriptionInfo in = sm.getActiveSubscriptionInfo(sb);
        if (in == null) return "Unavailable SIM";
        String ms = Tel.line(this, sm, getSystemService(TelephonyManager.class).createForSubscriptionId(sb), sb);
        return ms.isEmpty() ? "Slot " + (in.getSimSlotIndex() + 1) + ", number not known yet" : You.on ? You.phone(ms) : ms;
    }

    /**
     * Builds a SIM choice row.
     * @param kind  CHAT for one chat, NEW for the new chat screen, SETTINGS for the app default
     * @param th    the thread id for CHAT
     * @param title the row title
     * @param redo  draws the screen again after a change
     * @return the row
     */
    private View sims(int kind, long th, String title, Runnable redo) {
        List<SubscriptionInfo> ls;
        try {
            ls = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        } catch (SecurityException ex) {
            return UiHelper.row(this, title, "Phone access required: " + ex.getMessage(), null, null);
        }
        if (ls == null || ls.isEmpty()) return UiHelper.row(this, title, "No active SIM", null, null);
        if (You.on && ls.size() == 1) {
            View no = new View(this);
            no.setVisibility(View.GONE);
            return no;
        }
        int cur = kind == CHAT ? db.sbi(th) : kind == NEW ? nsub : Tel.dsub(this);
        ArrayList<Integer> ids = new ArrayList<>();
        ArrayList<String> nms = new ArrayList<>();
        ids.add(-1);
        String def = kind == SETTINGS ? "Phone default" : "App default";
        int ds = kind == SETTINGS ? SubscriptionManager.getDefaultSmsSubscriptionId() : adef();
        def += ds >= 0 ? ": " + uline(ds) : " (no SIM)";
        nms.add(def);
        for (SubscriptionInfo in : ls) {
            ids.add(in.getSubscriptionId());
            nms.add(uline(in.getSubscriptionId()));
        }
        int ix = ids.indexOf(cur);
        if (ix < 0) {
            ix = ids.size();
            ids.add(cur);
            nms.add("Removed SIM");
        }
        return UiHelper.choiceRow(this, title, nms.toArray(new String[0]), ix, k -> {
            int sb = ids.get(k);
            if (kind == CHAT) db.ssb(th, sb);
            else if (kind == NEW) nsub = sb;
            else prefs().edit().putString("sub", sb < 0 ? "" : Integer.toString(sb)).apply();
            redo.run();
        });
    }

    /** Shows Settings. */
    private void settings() {
        if (!spg.isEmpty()) {
            spage();
            return;
        }
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, "Settings"));
        LinearLayout bd = UiHelper.column(this);
        if (You.on) { // Messages (fork): what changed in this version
            if (WhatsNew.shown(this)) bd.addView(whatsNewCard(), new LinearLayout.LayoutParams(-1, -2));
            bd.addView(You.gap(this));
        }
        bd.addView(You.lead(srow("Messaging", "SIM cards, RCS, resend as text", () -> sopen("send")), "sim"));
        bd.addView(You.lead(srow("Chats", You.on ? "Encryption, receipts, typing, folders" : "Receipts, typing, folders", () -> sopen("chat")), "chat"));
        bd.addView(You.lead(srow("Notifications", "Chat bubbles", () -> sopen("note")), "bell"));
        if (You.on) bd.addView(You.gap(this));
        bd.addView(You.lead(srow("Appearance", You.on ? "Theme, text size, bubble colors" : "Theme, bubbles, font", () -> sopen("look")), "palette"));
        bd.addView(You.lead(srow("Stickers and reactions", "Packs and quick reactions", () -> sopen("stik")), "mood"));
        if (You.on) bd.addView(You.gap(this));
        bd.addView(You.lead(srow("Privacy and safety", You.on ? "Location on media, device identifiers" : "Device identifiers", () -> sopen("priv")), "shield"));
        if (!You.on || prefs().getBoolean("adv", false)) {
            bd.addView(You.lead(srow("Advanced", You.on ? "Registration and keys" : "Registration, keys, diagnostics",
                    () -> advanced(sect)), "tune"));
        }
        bd.addView(You.lead(srow("About", You.on ? "Version, credits, bug reports" : "Version and bug report", () -> sopen("abot")), "info"));
        if (Info.ERR != null) side(bd, UiHelper.text(this, Info.ERR, UiHelper.ERROR, false), 0);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(SETTINGS, cl);
    }

    /**
     * Opens one settings page.
     * @param p the page key
     */
    private void sopen(String p) {
        spg = p;
        settings();
    }

    /**
     * Builds a settings row w/ a title, a line of detail under it, and a chevron.
     * @param t   the title
     * @param sub the detail line
     * @param go  what the tap runs
     * @return the row
     */
    private View srow(String t, String sub, Runnable go) {
        int u = UiHelper.unit(this);
        LinearLayout rw = UiHelper.across(this);
        rw.setGravity(Gravity.CENTER_VERTICAL);
        rw.setMinimumHeight(56 * u);
        rw.setPadding(16 * u, 8 * u, 16 * u, 8 * u);
        rw.setOnClickListener(v -> go.run());
        rw.setContentDescription(t + ". " + sub);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.line(this, t, UiHelper.TEXT, false));
        TextView st = UiHelper.line(this, sub, UiHelper.DIM, false);
        if (You.on) UiHelper.size(st, 14);
        cl.addView(st);
        rw.addView(cl, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!You.on) rw.addView(chev());
        return rw;
    }

    /** Messages (fork): the What's New card. Holding it offers to hide it; the switch in About brings it back. */
    private View whatsNewCard() {
        View card = WhatsNew.card(this, () -> sopen("news"));
        card.setOnLongClickListener(v -> {
            You.popup(v, new String[]{"Hide for this update", "Hide permanently"}, choice -> {
                if (choice == 0) WhatsNew.hideForThisUpdate(this);
                else WhatsNew.show(this, false);
                settings();
                notice("What's New is hidden. You can turn it back on in About.");
            });
            return true;
        });
        card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Hide"));
            }
        });
        return card;
    }

    /** Builds the settings page named by {@code spg}. */
    private void spage() {
        SharedPreferences sp = prefs();
        LinearLayout bd = UiHelper.column(this);
        LinearLayout sims = null;
        String ttl;
        switch (spg) {
            case "news": // Messages (fork)
                ttl = "What's New";
                WhatsNew.fill(this, bd, p -> {
                    fromNews = true;
                    sopen(p);
                }, this::web);
                break;
            case "look":
                ttl = "Appearance";
                if (You.on) {
                    int tm = You.mode(this);
                    bd.addView(UiHelper.choiceRow(this, "Theme", new String[]{"Follow the system", "Light", "Dark",
                            "Pitch black"}, tm + 1, k -> You.mode(this, k - 1)));
                    bd.addView(UiHelper.choiceRow(this, "Message text size",
                            new String[]{"Small", "Normal", "Large"}, sp.getInt("tsz", 1), k -> {
                                sp.edit().putInt("tsz", k).apply();
                                Motion.beforeThemeChange(this); // Messages (fork): fades instead of jumping
                                recreate();
                            }));
                    // Messages (fork): bubble style, picked from two side-by-side previews (Classic | Minimal)
                    bd.addView(UiHelper.header(this, "Message bubbles"));
                    bd.addView(BubbleStyle.picker(this));
                    bd.addView(UiHelper.switchRow(this, "Bubble tails", You.tails(this), v -> {
                        sp.edit().putBoolean("bubble_tails", v).apply();
                        BubbleColors.version++; // open chats redraw their bubbles
                        BubbleColors.updatePreviewTails(this); // the color preview shows the tails too, in place
                        BubbleStyle.updatePicker(this); // and so do both style previews
                    }));
                    // Messages (fork): sent bubble colors for every chat (a chat can override them in Details)
                    bd.addView(UiHelper.header(this, "Message colors"));
                    BubbleColors.addRows(this, bd, 0, () -> sopen("look"));
                    // Messages (fork): launcher icon: the color one or a black-and-white one (no gray)
                    bd.addView(UiHelper.header(this, "Icon"));
                    bd.addView(UiHelper.choiceRow(this, "App icon", new String[]{"Color", "Black and white"},
                            VerifyKeys.icon(this), k -> {
                                VerifyKeys.icon(this, k); // Android closes the app; it opens w/ the new icon next time
                            }));
                    break;
                }
                bd.addView(UiHelper.choiceRow(this, "Message bubbles",
                        new String[]{"Theme default", "Square", "Rounded"}, shdx(), k -> {
                            sp.edit().putString("shape", k == 1 ? "sq" : k == 2 ? "tl" : "").apply();
                            recreate();
                        }));
                bd.addView(UiHelper.choiceRow(this, "Message text size",
                        new String[]{"Small", "Normal", "Large"}, sp.getInt("tsz", 1), k -> {
                            sp.edit().putInt("tsz", k).apply();
                            recreate();
                        }));
                String fk = sp.getString("font", Theme.font(theme()));
                bd.addView(UiHelper.row(this, "Font", fk.equals("sys") ? "System font"
                        : fk.equals("file") ? sp.getString("fontn", "Custom font") : "Pixel Operator",
                        chev(), this::fpick));
                break;
            case "chat":
                ttl = "Chats";
                bd.addView(UiHelper.switchRow(this, "End-to-end encryption", !sp.getBoolean("noe2ee", false), v -> {
                    sp.edit().putBoolean("noe2ee", !v).apply();
                    RcsClient.p("settings: end-to-end encryption " + (v ? "on" : "off"));
                }));
                side(bd, UiHelper.text(this, "When off, the RCS messages and files you send aren't end-to-end encrypted. "
                        + "Chats you set to Encrypted RCS stay encrypted, and encrypted messages you get still open.",
                        UiHelper.DIM, false), 0);
                bd.addView(UiHelper.switchRow(this, "Send read receipts", Tgm.rcon(this, 2, ""),
                        v -> Tgm.rcst(this, 2, "", v)));
                bd.addView(UiHelper.switchRow(this, "Send typing indicators", Tgm.typingGlobal(this, true),
                        v -> Tgm.typingSet(this, true, v)));
                bd.addView(UiHelper.switchRow(this, "Receive typing indicators", Tgm.typingGlobal(this, false),
                        v -> Tgm.typingSet(this, false, v)));
                bd.addView(UiHelper.switchRow(this, "Voice messages", !sp.getBoolean("novoice", false),
                        v -> sp.edit().putBoolean("novoice", !v).apply()));
                side(bd, UiHelper.text(this, "When off, the mic button and Record audio are hidden, so a voice "
                        + "message can't be sent by accident.", UiHelper.DIM, false), 0);
                // Messages (fork): Sent / Delivered under your newest text message (SMS/MMS), off by default
                if (You.on) bd.addView(UiHelper.switchRow(this, "Sent and delivered for SMS/MMS",
                        sp.getBoolean("sms_receipts", false), v -> {
                            sp.edit().putBoolean("sms_receipts", v).apply();
                            BubbleColors.version++;
                        }));
                bd.addView(UiHelper.row(this, "Folders", null, chev(), this::flist));
                // Messages (fork): what swiping a chat in the chat list does
                bd.addView(UiHelper.header(this, "Swipe actions"));
                bd.addView(UiHelper.choiceRow(this, "Swipe right", SwipeActions.ACTION_NAMES,
                        SwipeActions.indexOf(SwipeActions.right(this)), k -> SwipeActions.save(this, true, k)));
                bd.addView(UiHelper.choiceRow(this, "Swipe left", SwipeActions.ACTION_NAMES,
                        SwipeActions.indexOf(SwipeActions.left(this)), k -> SwipeActions.save(this, false, k)));
                break;
            case "note":
                ttl = "Notifications";
                int bp = bubp();
                bd.addView(UiHelper.row(this, "Chat bubbles",
                        bp == NotificationManager.BUBBLE_PREFERENCE_ALL ? "All chats"
                                : bp == NotificationManager.BUBBLE_PREFERENCE_SELECTED ? "Selected chats" : "Off",
                        chev(), () -> startActivity(bubbles())));
                if (You.on) {
                    bd.addView(UiHelper.row(this, "App notifications", "Sounds, pop-ups and lock screen", chev(),
                            () -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))));
                }
                break;
            case "send":
                ttl = "Messaging";
                sims = UiHelper.column(this);
                sims.addView(UiHelper.row(this, "Checking SIM cards", null, null, null));
                bd.addView(UiHelper.header(this, "SIM cards"));
                bd.addView(sims);
                sco = sims;
                bd.addView(sims(SETTINGS, 0, "New chats use", this::settings));
                boolean up = !You.on || rcsUp();
                bd.addView(UiHelper.switchRow(this, "RCS chats", !sp.getBoolean("norcs", false), v -> {
                    sp.edit().putBoolean("norcs", !v).apply();
                    RcsKeep.start(getApplicationContext());
                    if (!v) RcsKeep.disr(getApplicationContext());
                    if (v && RcsKeep.need(this)) rcsPage();
                    else if (v && You.on && !rcsUp()) rcsTry();
                    else settings();
                }));
                if (You.on && !up && !sp.getBoolean("norcs", false)) {
                    boolean busy = rcsBusy();
                    bd.addView(UiHelper.switchRow(this, "Automatic retry", sp.getBoolean("rcsauto", true),
                            v -> sp.edit().putBoolean("rcsauto", v).apply()));
                    side(bd, UiHelper.text(this, busy
                            ? "Setting up RCS. Until it's done, chats go as SMS/MMS."
                            : "RCS isn't registered right now, so chats go as SMS/MMS. With Automatic retry, Messages "
                            + "tries again on its own, waiting longer after each failed try.", UiHelper.DIM, false), 0);
                }
                bd.addView(UiHelper.switchRow(this, "Automatically resend as text (SMS/\u2060MMS)",
                        sp.getBoolean(RcsAuto.AFB, false), v -> {
                            sp.edit().putBoolean(RcsAuto.AFB, v).apply();
                            RcsAuto.plan(getApplicationContext(), db);
                        }));
                side(bd, UiHelper.text(this, "Text messages (SMS) aren't end-to-end encrypted and don't preserve "
                        + "media clarity. Carrier charges may apply.", UiHelper.WARNING, false), 0);
                break;
            case "stik":
                ttl = "Stickers and reactions";
                bd.addView(UiHelper.row(this, "Sticker packs", null, chev(), this::stickers));
                bd.addView(UiHelper.row(this, "Reactions", null, chev(), this::reacts));
                break;
            case "priv":
                ttl = "Privacy and safety";
                // Messages (fork): takes the place a photo or video was taken out of the copy that's sent, on by default
                bd.addView(UiHelper.switchRow(this, "Remove location metadata on media", LocationData.removes(this), v -> LocationData.removes(this, v)));
                side(bd, UiHelper.text(this, "Photos and videos are sent without the place they were taken.",
                        UiHelper.DIM, false), 0);
                bd.addView(UiHelper.switchRow(this, "Spoof device identifiers", Tel.spoofOn(this),
                        v -> Tel.setSpoof(this, v)));
                if (You.on) side(bd, UiHelper.text(this, "Sends a made-up serial number and IMEI to Google when you set "
                        + "up RCS. Your phone model and Android version are still sent as they are. Best changed before "
                        + "you register, not on a number that's already registered.", UiHelper.DIM, false), 0);
                break;
            default:
                ttl = "About";
                bd.addView(UiHelper.row(this, "Version", Info.ver(this), null, null));
                bd.addView(srow("Based on JivingJibe by oddbyte", "oddbyte.dev/git/oddbyte/jivingjibe",
                        () -> web("https://oddbyte.dev/git/oddbyte/jivingjibe")));
                bd.addView(srow("Source code", "github.com/kururin625/RCS-Messages, GPL-3.0-or-later",
                        () -> web("https://github.com/kururin625/RCS-Messages")));
                boolean adv = sp.getBoolean("adv", false);
                if (You.on) bd.addView(You.gap(this));
                if (You.on) bd.addView(UiHelper.switchRow(this, "Show What's New in Settings", WhatsNew.shown(this), v -> WhatsNew.show(this, v))); // Messages (fork)
                bd.addView(UiHelper.switchRow(this, "Show advanced options", adv, v -> {
                    sp.edit().putBoolean("adv", v).apply();
                    settings();
                }));
                if (You.on) bd.addView(You.gap(this));
                bd.addView(UiHelper.row(this, "Share RCS log", "Private info is removed first", null,
                        () -> startActivityForResult(LogShare.pick(), LOGS)));
                bd.addView(UiHelper.row(this, "Save a bug report", null, null, () -> {
                    // Messages (fork): say what's in it before saving
                    TextView wt = UiHelper.text(this, "The bug report holds this app's logs, settings and carrier info. "
                            + "Message text, phone numbers, tokens and keys are removed as well as the app can, and it holds "
                            + "no messages or keys. Some private details can still slip through, so read it before you "
                            + "share it, and only share it with someone you trust.", UiHelper.TEXT, false);
                    UiHelper.panel(this, "Save a bug report?", wt, new String[]{"Save", "Cancel"}, k -> {
                        if (k == 0) {
                            Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                    .setType("application/zip")
                                    .putExtra(Intent.EXTRA_TITLE,
                                            "messages-bug-report-" + System.currentTimeMillis() / 1000L + ".zip");
                            startActivityForResult(it, DUMP);
                        }
                        return true;
                    });
                }));
                break;
        }
        if (Info.ERR != null) side(bd, UiHelper.text(this, Info.ERR, UiHelper.ERROR, false), 0);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, ttl));
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(SETTINGS, cl);
        if (sims != null) lines(sims);
    }

    /**
     * Reads the bubble shape choice.
     * @return 0 for the theme shape, 1 for square, 2 for rounded
     */
    private int shdx() {
        String s4 = prefs().getString("shape", "");
        return s4.equals("sq") ? 1 : s4.equals("tl") ? 2 : 0;
    }

    /**
     * Builds the dim chevron for the end of a row.
     * @return the glyph view
     */
    private View chev() {
        return UiHelper.glyphView(this, "chevron", UiHelper.DIM, 1);
    }

    /**
     * Sets the value text on a row from {@link UiHelper#row} that has a value.
     * @param rw the row
     * @param s  the new value
     */
    private static void rv(LinearLayout rw, String s) {
        UiHelper.val(rw).setText(s);
    }

    /** Shows the folder list w/ move controls and the add button. */
    private void flist() {
        int u = UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, "Folders"));
        LinearLayout bd = UiHelper.column(this);
        if (You.on) {
            bd.addView(UiHelper.switchRow(this, "Hide folders", prefs().getBoolean(NOFOLD, false), v -> {
                prefs().edit().putBoolean(NOFOLD, v).apply();
                tbr = null;
            }));
            side(bd, UiHelper.text(this, "Hides the folder tabs above the chat list. All chats show in All.",
                    UiHelper.DIM, false), 0);
        }
        ArrayList<Db.Fol> ls = db.fols();
        int nu = (int) ls.stream().filter(x -> x.id != Db.FCODE).count();
        for (int k = 0; k < ls.size(); k++) {
            Db.Fol f = ls.get(k);
            if (f.id == Db.FCODE) {
                bd.addView(UiHelper.row(this, f.nm, You.on && fhid(f.id) ? "Hidden" : null, chev(), () -> fedit(Db.FCODE, FOLD)));
                continue;
            }
            LinearLayout rw = UiHelper.across(this);
            rw.setMinimumHeight(52 * u);
            rw.setPadding(16 * u, 0, 4 * u, 0);
            rw.setOnClickListener(v -> fedit(f.id, FOLD));
            rw.setContentDescription(f.nm + ", edit folder");
            if (You.on && fhid(f.id)) {
                LinearLayout nc = UiHelper.column(this);
                nc.addView(UiHelper.line(this, f.nm, UiHelper.TEXT, false));
                TextView hv = UiHelper.line(this, "Hidden", UiHelper.DIM, false);
                UiHelper.size(hv, 14);
                nc.addView(hv);
                rw.addView(nc, new LinearLayout.LayoutParams(0, -2, 1f));
            } else rw.addView(UiHelper.line(this, f.nm, UiHelper.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
            UiHelper.Press up = UiHelper.iconButton(this, "up", "Move up", 0, UiHelper.TEXT, () -> fmove(f.id, -1));
            up.setEnabled(k > 0);
            UiHelper.Press dn = UiHelper.iconButton(this, "down", "Move down", 0, UiHelper.TEXT, () -> fmove(f.id, 1));
            dn.setEnabled(k < nu - 1);
            rw.addView(up);
            rw.addView(dn);
            bd.addView(rw);
        }
        LinearLayout ab = UiHelper.column(this);
        ab.setPadding(16 * u, 16 * u, 16 * u, 16 * u);
        put(ab, UiHelper.button(this, "Add folder", null, UiHelper.PRIMARY, UiHelper.LINK, () -> fedit(0, FOLD)), 0, false);
        bd.addView(ab);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(FOLD, cl);
    }

    /**
     * Moves a user folder a spot in the bar, then draws the list again.
     * @param id the folder id
     * @param dr -1 for up, 1 for down
     */
    private void fmove(long id, int dr) {
        try {
            db.fmov(id, dr);
        } catch (IndexOutOfBoundsException | android.database.SQLException ex) {
            notice("error moving folder: " + ex);
            return;
        }
        flist();
    }

    /**
     * Opens the folder editor on a working copy.
     * @param id the folder id, 0 for a new folder
     * @param fr the screen Back returns to, {@code INBOX} or {@code FOLD}
     */
    private void fedit(long id, int fr) {
        Db.Fol f = id == 0 ? new Db.Fol() : db.fol(id);
        if (f == null) {
            notice("error opening folder: folder " + id + " is gone");
            return;
        }
        efr = fr;
        fcp = f;
        fnm = null;
        fdraw();
    }

    /** Draws the folder editor from the working copy. */
    private void fdraw() {
        int u = UiHelper.unit(this);
        Db.Fol f = fcp;
        boolean cd = f.id == Db.FCODE;
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, f.id == 0 ? "New folder" : "Edit folder"));
        LinearLayout bd = UiHelper.column(this);
        bd.setPadding(0, 0, 0, 24 * u);
        if (cd) {
            fnm = null;
            bd.addView(UiHelper.row(this, "Name", f.nm, null, null));
        } else {
            fnm = UiHelper.field(this, "Folder name");
            fnm.setSingleLine(true);
            fnm.setText(f.nm);
            side(bd, UiHelper.label(this, "Name", fnm), 8);
            side(bd, fnm, 4);
        }
        ferr = UiHelper.text(this, "", UiHelper.ERROR, false);
        ferr.setVisibility(View.GONE);
        side(bd, ferr, 4);
        bd.addView(UiHelper.header(this, "Chat types"));
        for (int k = 0; k < Db.FTN.length; k++) {
            int b = 1 << k;
            bd.addView(UiHelper.switchRow(this, Db.FTN[k], (f.ty & b) != 0, v -> f.ty = v ? f.ty | b : f.ty & ~b));
        }
        bd.addView(UiHelper.header(this, "Chats"));
        LinearLayout[] cr = new LinearLayout[2];
        cr[0] = UiHelper.row(this, "Add chats", cnt(f.inc), chev(), () -> cpick(true, cr[0], cr[1]));
        cr[1] = UiHelper.row(this, "Leave out chats", cnt(f.exc), chev(), () -> cpick(false, cr[0], cr[1]));
        bd.addView(cr[0]);
        bd.addView(cr[1]);
        bd.addView(UiHelper.header(this, "Notifications"));
        LinearLayout[] nr = new LinearLayout[3];
        nr[0] = UiHelper.row(this, "Alert", AN[f.al], chev(), () -> opick(nr[0]));
        nr[1] = UiHelper.row(this, "Quiet hours", qtx(f), chev(), () -> qpick(nr[1]));
        nr[2] = UiHelper.row(this, "Always alert for words", wtx(f), chev(), () -> wpick(nr[2]));
        bd.addView(nr[0]);
        if (You.on && cd) side(bd, UiHelper.text(this, "RCS verification codes are only for setting up RCS, so they don't "
                + "notify you unless you change Alert.", UiHelper.DIM, false), 0);
        bd.addView(UiHelper.row(this, "Sound and vibration", "Phone settings", chev(), this::fsnd));
        bd.addView(nr[1]);
        bd.addView(nr[2]);
        bd.addView(mrow("Mute for a time", f.mu, v -> f.mu = v));
        bd.addView(UiHelper.switchRow(this, "Only unread chats", f.unr, v -> f.unr = v));
        bd.addView(UiHelper.switchRow(this, "Hide these chats from All", f.hid, v -> f.hid = v));
        LinearLayout ac = UiHelper.across(this);
        ac.setPadding(16 * u, 16 * u, 16 * u, 0);
        ac.addView(UiHelper.button(this, "Save", null, UiHelper.PRIMARY, UiHelper.LINK, () -> {
            if (fsave()) fdone();
        }));
        if (You.on && f.id != 0) {
            UiHelper.Press[] hd = new UiHelper.Press[1];
            hd[0] = You.button(this, "Hide folder", null, UiHelper.RAISED, () -> {
                fhid(f.id, !fhid(f.id));
                hstyle(hd[0], fhid(f.id));
            });
            hstyle(hd[0], fhid(f.id));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
            hp.setMarginStart(12 * u);
            ac.addView(hd[0], hp);
        }
        if (!cd && f.id != 0) {
            UiHelper.Press dl = UiHelper.link(this, "Delete folder", this::fdelx);
            dl.setTextColor(new android.content.res.ColorStateList(new int[][]{
                    {android.R.attr.state_pressed}, {}}, new int[]{UiHelper.TEXT, UiHelper.ERROR}));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(16 * u);
            ac.addView(dl, lp);
        }
        if (You.on) {
            ac.setPadding(0, You.dp(this, 20), 0, 0);
            FrameLayout af = new FrameLayout(this);
            af.addView(ac);
            bd.addView(af);
        } else bd.addView(ac);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(FEDIT, cl);
    }

    /**
     * Writes the working copy and its notification channels.
     * @return true when the folder got saved, false on a missing name / a write error
     */
    private boolean fsave() {
        if (fnm != null) fcp.nm = fnm.getText().toString().trim();
        if (fcp.nm.isEmpty()) {
            ferr.setText("Give the folder a name.");
            ferr.setVisibility(View.VISIBLE);
            return false;
        }
        ferr.setVisibility(View.GONE);
        try {
            db.fput(fcp);
        } catch (android.database.SQLException ex) {
            notice("error saving folder: " + ex);
            return false;
        }
        Notify.fch(this, fcp, false);
        return true;
    }

    /** Opens the phone sound and vibration settings for the folder channel, w/ a new folder saved first. */
    private void fsnd() {
        boolean nw = fcp.id == 0;
        if (nw && !fsave()) return;
        String ch = Notify.fch(this, db.fol(fcp.id), false);
        if (nw) fdraw();
        try {
            startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, ch));
        } catch (android.content.ActivityNotFoundException ex) {
            notice("error opening sound settings: " + ex);
        }
    }

    /** Leaves the folder editor w/o saving and opens the screen it came from. */
    private void fdone() {
        fcp = null;
        fnm = null;
        ferr = null;
        if (efr == INBOX) inbox();
        else flist();
    }

    /** Deletes the edited folder and its channels at once, w/ an Undo notice for 10 secs. */
    private void fdelx() {
        Db.Fol bk = db.fol(fcp.id);
        if (bk == null) {
            notice("error deleting folder: folder " + fcp.id + " is gone");
            return;
        }
        try {
            db.fdel(bk.id);
        } catch (android.database.SQLException ex) {
            notice("error deleting folder: " + ex);
            return;
        }
        Notify.fdrop(this, bk);
        boolean pk = tab == bk.id;
        fdone();
        UiHelper.notice(notes, "Deleted the " + bk.nm + " folder", "Undo", () -> {
            try {
                db.fput(bk);
            } catch (android.database.SQLException ex) {
                notice("error restoring folder: " + ex);
                return;
            }
            Notify.fch(this, bk, false);
            if (pk) tab = bk.id;
            if (vw == INBOX) lrows();
            else if (vw == FOLD) flist();
        }, "Close", 10000);
    }

    /**
     * Gives the row value for a chat list.
     * @param st the thread ids
     * @return "None", "1 chat", or the count of chats
     */
    private static String cnt(HashSet<Long> st) {
        return st.isEmpty() ? "None" : st.size() == 1 ? "1 chat" : st.size() + " chats";
    }

    /**
     * Formats a time of day in the phone format.
     * @param m the minutes after midnight
     * @return the time, for example 10:00 PM
     */
    private String hm(int m) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(java.util.Calendar.HOUR_OF_DAY, m / 60);
        c.set(java.util.Calendar.MINUTE, m % 60);
        return DateFormat.getTimeFormat(this).format(c.getTime());
    }

    /**
     * Gives the row value for the quiet hours of a folder.
     * @param f the folder
     * @return "Off", or the start and end times
     */
    private String qtx(Db.Fol f) {
        return f.qon ? hm(f.qs) + " to " + hm(f.qe) : "Off";
    }

    /**
     * Gives the row value for the alert words of a folder.
     * @param f the folder
     * @return "None", or the comma list
     */
    private static String wtx(Db.Fol f) {
        return f.wd.isEmpty() ? "None" : f.wd;
    }

    /**
     * Gives the row value for a mute.
     * @param v 0 for none, -1 for until it's turned back on, else the end time in ms
     * @return "Off", "Until I turn it back on", or the end time
     */
    private String mtx(long v) {
        if (v == -1) return MO[4];
        if (!Db.muo(v, System.currentTimeMillis())) return MO[0];
        return "Until " + DateUtils.formatDateTime(this, v, DateUtils.FORMAT_SHOW_TIME
                | (DateUtils.isToday(v) ? 0 : DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY));
    }

    /**
     * Builds a mute row w/ its choice list.
     * @param title the row title, also the list title
     * @param cur   the stored mute, 0 for none, -1 for until it's turned back on, else the end time in ms
     * @param set   runs with the new mute value
     * @return the row
     */
    private LinearLayout mrow(String title, long cur, LongConsumer set) {
        long[] cv = {cur};
        LinearLayout[] rw = new LinearLayout[1];
        rw[0] = UiHelper.row(this, title, mtx(cur), chev(), () -> UiHelper.choose(this, title, MO,
                cv[0] == -1 ? 4 : Db.muo(cv[0], System.currentTimeMillis()) ? -1 : 0, k -> {
                    cv[0] = k == 0 ? 0 : k == 4 ? -1 : System.currentTimeMillis() + MS[k];
                    set.accept(cv[0]);
                    rv(rw[0], mtx(cv[0]));
                }));
        return rw[0];
    }

    /**
     * Shows the alert choices for the edited folder: Sound, Silent, and No notifications.
     * @param rw the Alert row, which gets the new value
     */
    private void opick(LinearLayout rw) {
        Db.Fol f = fcp;
        int u = UiHelper.unit(this);
        LinearLayout ls = UiHelper.column(this);
        final android.app.Dialog[] dl = new android.app.Dialog[1];
        for (int k = 0; k < AN.length; k++) {
            final int ix = k;
            LinearLayout it = UiHelper.column(this);
            it.setPadding(16 * u, 8 * u, 16 * u, 8 * u);
            it.setMinimumHeight(44 * u);
            it.setGravity(Gravity.CENTER_VERTICAL);
            boolean on = k == f.al;
            it.addView(UiHelper.text(this, AN[k], on ? UiHelper.LINK : UiHelper.TEXT, on));
            it.addView(UiHelper.line(this, AD[k], UiHelper.DIM, false));
            it.setContentDescription(AN[k] + ", " + AD[k]);
            if (on) it.setStateDescription("Chosen");
            it.setOnClickListener(v -> {
                dl[0].dismiss();
                f.al = ix;
                rv(rw, AN[ix]);
            });
            ls.addView(it, new LinearLayout.LayoutParams(-1, -2));
        }
        dl[0] = UiHelper.panel(this, "Alert", ls, new String[0], n -> true);
    }

    /**
     * Shows the quiet hours panel for the edited folder.
     * @param rw the Quiet hours row, which gets the new value when the panel closes
     */
    private void qpick(LinearLayout rw) {
        Db.Fol f = fcp;
        String[] hs = new String[24];
        for (int k = 0; k < 24; k++) hs[k] = hm(k * 60);
        LinearLayout bx = UiHelper.column(this);
        LinearLayout sw = UiHelper.switchRow(this, "Silent between these times", f.qon, v -> f.qon = v);
        LinearLayout[] se = new LinearLayout[2];
        se[0] = UiHelper.row(this, "Start", hm(f.qs), chev(), () -> UiHelper.choose(this, "Start", hs,
                f.qs % 60 == 0 ? f.qs / 60 : -1, k -> {
                    f.qs = k * 60;
                    rv(se[0], hm(f.qs));
                }));
        se[1] = UiHelper.row(this, "End", hm(f.qe), chev(), () -> UiHelper.choose(this, "End", hs,
                f.qe % 60 == 0 ? f.qe / 60 : -1, k -> {
                    f.qe = k * 60;
                    rv(se[1], hm(f.qe));
                }));
        for (LinearLayout r : new LinearLayout[]{sw, se[0], se[1]}) {
            r.setPadding(0, 0, 0, 0);
            bx.addView(r);
        }
        UiHelper.panel(this, "Quiet hours", bx, new String[]{"Done"}, k -> true)
                .setOnDismissListener(d -> rv(rw, qtx(f)));
    }

    /**
     * Opens the alert words panel for the edited folder.
     * @param rw the Always alert for words row, which gets the new value
     */
    private void wpick(LinearLayout rw) {
        Db.Fol f = fcp;
        EditText ed = UiHelper.field(this, "urgent, help");
        ed.setSingleLine(true);
        ed.setText(f.wd);
        ed.setSelection(ed.length());
        LinearLayout bx = UiHelper.column(this, UiHelper.label(this, "Words, split by commas", ed), ed);
        UiHelper.panel(this, "Always alert for words", bx, new String[]{"Save", "Cancel"}, k -> {
            if (k == 0) {
                StringBuilder sb = new StringBuilder();
                for (String w : ed.getText().toString().split(",")) {
                    if (!w.trim().isEmpty()) sb.append(sb.length() == 0 ? "" : ", ").append(w.trim());
                }
                f.wd = sb.toString();
                rv(rw, wtx(f));
            }
            return true;
        });
        ed.requestFocus();
    }

    /**
     * Reads the chat list on a worker, then opens the pick list for the added / left-out chats.
     * @param in true for the added chats, false for the left-out chats
     * @param ra the Add chats row
     * @param rx the Leave out chats row
     */
    private void cpick(boolean in, LinearLayout ra, LinearLayout rx) {
        Db.Fol f = fcp;
        work.execute(() -> {
            ArrayList<Object[]> ls = new ArrayList<>();
            String er;
            boolean ok = true;
            try (Cursor rs = db.thrs()) {
                er = Cid.nz(rs.getExtras().getString("error"));
                if (!er.isEmpty()) er = "Phone message history did not load: " + er;
                while (rs.moveToNext()) {
                    String ms = Cid.nz(rs.getString(10));
                    String[] pe = ms.isEmpty() ? new String[0] : ms.split("\u001f", -1);
                    long t = rs.getLong(0);
                    ls.add(new Object[]{t, ttl(rs.getString(12), rs.getString(1), pe, !rs.isNull(6) && rs.getInt(6) == 1)});
                }
            } catch (RuntimeException ex) {
                er = "error reading chats: " + ex;
                ok = false;
            }
            String e2 = er;
            boolean o2 = ok;
            hd.post(() -> {
                if (vw != FEDIT || fcp != f || isDestroyed()) return;
                if (!e2.isEmpty()) notice(e2);
                if (o2) cpanel(f, in, ls, ra, rx);
            });
        });
    }

    /**
     * Shows the pick list of chats w/ a check mark on each chosen chat.
     * @param f  the edited folder
     * @param in true for the added chats, false for the left-out chats
     * @param ls each {tid, title}
     * @param ra the Add chats row, which gets the new count when the list closes
     * @param rx the Leave out chats row, which gets the new count when the list closes
     */
    private void cpanel(Db.Fol f, boolean in, List<Object[]> ls, LinearLayout ra, LinearLayout rx) {
        int u = UiHelper.unit(this);
        HashSet<Long> st = in ? f.inc : f.exc, ot = in ? f.exc : f.inc;
        LinearLayout bx = UiHelper.column(this);
        for (Object[] c : ls) {
            long t = (Long) c[0];
            String nm = (String) c[1];
            LinearLayout it = UiHelper.across(this);
            it.setMinimumHeight(44 * u);
            it.addView(UiHelper.line(this, nm, UiHelper.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            View ck = UiHelper.glyphView(this, "done", UiHelper.LINK, 1);
            ((LinearLayout.LayoutParams) ck.getLayoutParams()).setMarginStart(8 * u);
            ck.setVisibility(st.contains(t) ? View.VISIBLE : View.INVISIBLE);
            it.addView(ck);
            it.setContentDescription(nm);
            it.setStateDescription(st.contains(t) ? "Chosen" : "Not chosen");
            it.setOnClickListener(v -> {
                boolean on = !st.contains(t);
                if (on) {
                    st.add(t);
                    ot.remove(t);
                } else {
                    st.remove(t);
                }
                ck.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                it.setStateDescription(on ? "Chosen" : "Not chosen");
            });
            bx.addView(it, new LinearLayout.LayoutParams(-1, -2));
        }
        if (ls.isEmpty()) bx.addView(UiHelper.text(this, "Texts and RCS chats on this phone show here.", UiHelper.DIM, false));
        UiHelper.panel(this, in ? "Add chats" : "Leave out chats", bx, new String[]{"Done"}, k -> true)
                .setOnDismissListener(d -> {
                    rv(ra, cnt(f.inc));
                    rv(rx, cnt(f.exc));
                });
    }

    /**
     * Reads each SIM and its RCS state on a worker, then builds one row per SIM.
     * A SIM that is not registered gets a Register chip.
     * @param dest the SIM column
     */
    private void lines(LinearLayout dest) {
        Context ap = getApplicationContext();
        work.execute(() -> {
            ArrayList<String[]> rs = new ArrayList<>();
            String er = "";
            try {
                List<SubscriptionInfo> ls = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
                if (ls != null) for (SubscriptionInfo in : ls) {
                    int sb = in.getSubscriptionId();
                    rs.add(new String[]{uline(sb), RcsKeep.status(ap, sb), Integer.toString(sb)});
                }
            } catch (RuntimeException ex) {
                er = ex.toString();
            }
            final String err = er;
            hd.post(() -> {
                if (vw != SETTINGS || isDestroyed()) return;
                dest.removeAllViews();
                if (!err.isEmpty()) dest.addView(warn("SIM cards did not load: " + err));
                else if (rs.isEmpty()) dest.addView(UiHelper.row(this, "No active SIM", null, null, null));
                boolean off = prefs().getBoolean("norcs", false);
                for (String[] r : rs) {
                    String st = off ? "RCS is off" : r[1];
                    boolean reg = st.startsWith("Registered") || st.startsWith("Registering")
                            || st.equals(RcsKeep.NONUM) || off;
                    int sb = Integer.parseInt(r[2]);
                    View end = reg ? null : UiHelper.chip(this, You.on && st.startsWith(RcsKeep.FAIL) ? "Try again" : "Register",
                            RCS_FILL, RCS_LIGHT, () -> {
                        if (RcsKeep.blk(this, RcsClient.tsb(this, sb).msis)) {
                            rcsPage();
                            return;
                        }
                        if (Dcl.blocked(this)) {
                            dclPage();
                            return;
                        }
                        Context ac = getApplicationContext();
                        work.execute(() -> {
                            try {
                                RcsKeep.register(ac, sb);
                            } catch (RuntimeException ex) {
                                hd.post(() -> notice("Register failed: " + Tgm.fe(ac, String.valueOf(ex))));
                                return;
                            }
                            hd.post(() -> {
                                if (vw == SETTINGS && !isDestroyed()) settings();
                            });
                        });
                    });
                    boolean fl = st.startsWith(RcsKeep.FAIL);
                    dest.addView(UiHelper.row(this, r[0], fl ? RcsKeep.FAIL.substring(0, RcsKeep.FAIL.length() - 2) : st, end, null));
                    if (fl) dest.addView(warn(st.substring(RcsKeep.FAIL.length())));
                }
            });
        });
    }

    /** Shows the sticker pack screen. */
    private void stickers() {
        show(STICKERS, Stickers.screen(this, this::back));
    }

    /** Shows the Reactions screen. */
    private void reacts() {
        show(REACTS, Chat.rscr(this, this::back));
    }

    /**
     * Shows the advanced options.
     * @param last the last result text, or empty
     */
    private void advanced(String last) {
        int u = UiHelper.unit(this);
        SharedPreferences sp = prefs();
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, "Advanced"));
        LinearLayout bd = UiHelper.column(this);
        bd.setPadding(0, 0, 0, 16 * u);
        res = UiHelper.text(this, last, UiHelper.TEXT, false);
        res.setTextIsSelectable(true);
        res.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        res.setBackground(UiHelper.box(this, UiHelper.RAISED, UiHelper.DIVIDER, false));
        res.setPadding(12 * u, 8 * u, 12 * u, 8 * u);
        res.setVisibility(last.isEmpty() ? View.GONE : View.VISIBLE);
        bd.addView(UiHelper.header(this, "Receipts"));
        bd.addView(UiHelper.switchRow(this, "Send delivered receipts", Tgm.rcon(this, 1, ""), v -> Tgm.rcst(this, 1, "", v)));
        side(bd, UiHelper.text(this, "Off: a message from Google Messages can show twice. The sender sees it as not "
                + "delivered, and their app can send it again by SMS.", UiHelper.WARNING, false), 0);
        bd.addView(UiHelper.switchRow(this, "Receive delivered receipts", Tgm.rcon(this, 3, ""), v -> Tgm.rcst(this, 3, "", v)));
        side(bd, UiHelper.text(this, "Off: your sent messages stay at Sent.", UiHelper.WARNING, false), 0);
        bd.addView(UiHelper.switchRow(this, "Per chat delivered receipts", sp.getBoolean(Tgm.RCPC, false),
                v -> sp.edit().putBoolean(Tgm.RCPC, v).apply()));
        bd.addView(UiHelper.divider(this));
        side(bd, res, 8);
        side(bd, UiHelper.text(this, (You.on ? "" : "Register sends an SMS code. ") + "Number check sends one SMS to a short "
                + "code and refuses a third run in a short window.", UiHelper.WARNING, false), 8);
        EditText cd = UiHelper.field(this, "Six digit code");
        cd.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText pn = UiHelper.field(this, "Phone number");
        pn.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        if (You.on) grp(bd, "Registration", chip("Renew", "refresh", null));
        else grp(bd, "Registration", chip("Register", "reg", null), chip("Renew", "refresh", null));
        bd.addView(UiHelper.switchRow(this, "Skip the Google instance ID", sp.getBoolean("noiid", false),
                v -> sp.edit().putBoolean("noiid", v).apply()));
        bd.addView(UiHelper.switchRow(this, "Send the RCS feature tags", sp.getBoolean("ftags", true),
                v -> sp.edit().putBoolean("ftags", v).apply()));
        SharedPreferences rp = getSharedPreferences("rcsc", 0);
        for (Tel t5 : RcsClient.lns(this)) {
            String mk = "imeis:" + t5.msis;
            bd.addView(UiHelper.switchRow(this, "Send the IMEI in setup for " + Contacts.fmt(t5.msis),
                    rp.getBoolean(mk, false), v -> rp.edit().putBoolean(mk, v).apply()));
        }
        side(bd, UiHelper.label(this, "Code from SMS", cd), 16);
        side(bd, cd, 4);
        grp(bd, null, chip("Verify code", "verify", cd));
        side(bd, UiHelper.label(this, "Any phone number", pn), 16);
        side(bd, pn, 4);
        grp(bd, null, UiHelper.chip(this, "Look up", UiHelper.RAISED, UiHelper.BORDER, () -> {
            String ad = pn.getText().toString().trim();
            run("Look up", () -> RcsClient.tinf(getApplicationContext(), ad));
        }), chip("Fetch their keys", "gpk", pn));
        grp(bd, "Keys and messages", chip("Publish my keys", "spk", null), chip("Check for new", "pull", null));
        grp(bd, "Number check", chip("Number check", "cns", null), chip("Drop number check", "cnsclr", null));
        grp(bd, "Reset", chip("Drop registration", "clear", null),
                chip("Delete keys", "wipe", null), chip("Turn off RCS on server", "acsoff", null));
        grp(bd, "Group encryption", chip("RCS sign-in", "rreg", null),
                chip("RCS record sign-in", "rregr", null), chip("Refresh RCS config", "prov", null),
                chip("Drop RCS config", "acsclr", null),
                chip("Get certificate", "cert", pn),
                chip("Publish packages", "mlsup", null), chip("Claim packages", "mlscl", pn),
                chip("Send MLS test", "mlsgo", pn));
        grp(bd, "Details", UiHelper.chip(this, "Advanced info", UiHelper.RAISED, UiHelper.BORDER, this::info),
                UiHelper.chip(this, "Technical details", UiHelper.RAISED, UiHelper.BORDER,
                () -> run("Technical details", () -> RcsClient.state(getApplicationContext()))), chip("Restore a token", "seed", null));
        java.util.List<android.telephony.SubscriptionInfo> sl = getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        if (sl != null && !sl.isEmpty()) {
            View[] tv = new View[sl.size()];
            for (int k = 0; k < tv.length; k++) {
                int sub = sl.get(k).getSubscriptionId();
                tv[k] = UiHelper.chip(this, "SIM " + (sl.get(k).getSimSlotIndex() + 1), UiHelper.RAISED, UiHelper.BORDER, () -> ts43(sub));
            }
            grp(bd, "Carrier sign-in test (TS.43)", tv);
        }
        put(bd, UiHelper.choiceRow(this, "Default transport", Db.XN, sp.getInt("defmode", Db.AUTO),
                k -> sp.edit().putInt("defmode", k).apply()), 16, true);
        bd.addView(UiHelper.switchRow(this, "Show encryption pathway", Db.fpon(this),
                v -> sp.edit().putBoolean("fpshow", v).apply()));
        bd.addView(UiHelper.header(this, "Errors"));
        bd.addView(UiHelper.switchRow(this, "Show raw errors", sp.getBoolean("rawerr", false),
                v -> sp.edit().putBoolean("rawerr", v).apply()));
        caps(bd, "Sign-in features, fixed after Register", "cap16", RcsClient.XV, RcsClient.XN, Tgm.C16);
        caps(bd, "Device features, first list", "cap09", RcsClient.FV, RcsClient.FN, new long[0]);
        caps(bd, "Device features, second list", "cap30", RcsClient.FV, RcsClient.FN, Tgm.C30);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(ADV, cl);
    }

    /**
     * Adds a full width view to a column with a gap above it and the row inset on both sides.
     * @param cl  the column
     * @param v   the view
     * @param gap the gap in style pixels
     */
    private void side(LinearLayout cl, View v, int gap) {
        int u = UiHelper.unit(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = gap * u;
        lp.setMarginStart(16 * u);
        lp.setMarginEnd(16 * u);
        cl.addView(v, lp);
    }

    /**
     * Adds an optional header and the action chips, which wrap onto more lines when needed.
     * @param bd   the column
     * @param head the header, or null
     * @param cs   the chips
     */
    private void grp(LinearLayout bd, String head, View... cs) {
        if (head != null) bd.addView(UiHelper.header(this, head));
        UiHelper.Flow fw = new UiHelper.Flow(this, 8);
        for (View c : cs) fw.addView(c);
        side(bd, fw, head == null ? 8 : 4);
    }

    /**
     * Builds a chip that runs one RcsClient action and shows the result in the result box.
     * @param label the chip text
     * @param a     the action name
     * @param arg   the field that holds the argument, or null
     * @return the chip
     */
    private View chip(String label, String a, EditText arg) {
        return UiHelper.chip(this, label, UiHelper.RAISED, UiHelper.BORDER, () -> {
            String p = arg == null ? "" : arg.getText().toString().trim();
            Context ap = getApplicationContext();
            run(label, () -> {
                if (RcsClient.mkds(a)) return RcsClient.mrun(ap, a, p, "");
                RcsClient.SUB = "";
                return RcsClient.act(ap, a, p);
            });
        });
    }

    /**
     * Runs one advanced task on a worker and puts its raw result in the result box.
     * @param label the task name
     * @param job   the task
     */
    private void run(String label, java.util.function.Supplier<String> job) {
        res.setVisibility(View.VISIBLE);
        res.setText(label + ": running");
        res.setTextColor(UiHelper.DIM);
        work.execute(() -> {
            String out;
            try {
                out = job.get();
            } catch (RuntimeException ex) {
                out = ex.toString();
            }
            final String r = label + ": " + out;
            hd.post(() -> {
                sect = r;
                if (vw != ADV || isDestroyed()) return;
                res.setText(r);
                res.setTextColor(UiHelper.TEXT);
            });
        });
    }

    /**
     * Adds one switch per capability value. Each switch edits a stored comma list.
     * @param bd   the column
     * @param head the header
     * @param key  the setting key
     * @param vs   the values
     * @param ns   the names
     * @param def  the list while the setting is absent
     */
    private void caps(LinearLayout bd, String head, String key, long[] vs, String[] ns, long[] def) {
        bd.addView(UiHelper.header(this, head));
        for (int k = 0; k < vs.length; k++) {
            long v = vs[k];
            boolean on = Arrays.stream(Tgm.cvals(key, def)).anyMatch(x -> x == v);
            bd.addView(UiHelper.switchRow(this, ns[k], on, set -> {
                StringBuilder sb = new StringBuilder();
                for (long x : Tgm.cvals(key, def)) if (x != v) sb.append(sb.length() == 0 ? "" : ",").append(x);
                if (set) sb.append(sb.length() == 0 ? "" : ",").append(v);
                prefs().edit().putString(key, sb.toString()).apply();
            }));
        }
    }

    /**
     * Shows the chat details.
     * @param t the thread id
     */
    public void details(long t) {
        if (chat != null) chat.close();
        chat = null;
        tid = t;
        final int g = ++dgn;
        int side = 64 * UiHelper.unit(this);
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, "Details"));
        LinearLayout bd = UiHelper.column(this);
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(DETAILS, cl);
        work.execute(() -> {
            Dv dv = new Dv();
            String er = null;
            try {
                dv.ad = Cid.nz(db.addr(t));
                dv.pe = db.drec(t);
                dv.gp = db.grp(t);
                dv.nm = title(t);
                boolean one = !dv.gp && dv.pe.length == 1;
                dv.fc = one ? db.colr(dv.pe[0], dv.nm) : Chat.fill(dv.nm);
                Uri pu = one ? photo(dv.pe[0]) : null;
                if (pu != null) {
                    try {
                        dv.ph = Chat.decode(this, pu, side);
                    } catch (IOException ex) {
                        dv.perr = "Contact photo not loaded: " + ex.getMessage();
                    }
                }
                dv.tys = Tgm.typingOn(this, true, t);
                dv.tyr = Tgm.typingOn(this, false, t);
                dv.mu = db.cmu(t);
                dv.archived = !db.gv("ar:" + t).isEmpty(); // Messages (fork)
                if (one) {
                    try {
                        dv.blocked = BlockedNumberContract.isBlocked(this, dv.pe[0]);
                    } catch (SecurityException ex) {
                        RcsClient.p("details: block state of thread " + t + " not read: " + ex);
                    }
                }
                dv.md = db.mode(t);
                dv.fp = db.fp(t);
                dv.rcsGroup = dv.gp && !RcsClient.gidt(db, t).isEmpty(); // Messages (fork)
                dv.notInGroup = dv.rcsGroup && GroupChat.notInGroup(db, t);
                dv.pns = new String[dv.pe.length];
                dv.pcs = new int[dv.pe.length];
                for (int k = 0; k < dv.pe.length; k++) {
                    dv.pns[k] = name(dv.pe[k]);
                    dv.pcs[k] = db.colr(dv.pe[k], dv.pns[k]);
                }
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                er = "error loading chat details: " + ex;
            }
            String e2 = er;
            hd.post(() -> {
                if (g != dgn || vw != DETAILS || tid != t || isDestroyed()) return;
                if (e2 != null) {
                    bd.addView(warn(e2));
                    return;
                }
                dshow(t, bd, dv);
                if (dv.perr != null) notice(dv.perr);
            });
            // Messages (fork): the server knows who's really in the group, so the page follows it
            if (er == null && dv.rcsGroup && !dv.notInGroup && RcsClient.readGroupMembers(this, db, t)
                    && !Arrays.equals(dv.pe, db.drec(t))) {
                hd.post(() -> {
                    if (g == dgn && vw == DETAILS && tid == t && !isDestroyed()) details(t);
                });
            }
        });
    }

    /** Holds the chat details that {@link #details} reads on a worker. */
    private static final class Dv {
        String ad, nm, perr;
        String[] pe, pns;
        int[] pcs;
        boolean gp, tys, tyr, rcsGroup, notInGroup, archived, blocked;
        int fc, md, fp;
        long mu;
        Bitmap ph;
    }

    /**
     * Draws the chat details from the read data.
     * @param t  the thread id
     * @param bd the screen column
     * @param dv the read data
     */
    private void dshow(long t, LinearLayout bd, Dv dv) {
        int u = UiHelper.unit(this);
        String ad = dv.ad, nm = dv.nm;
        String[] pe = dv.pe;
        boolean gp = dv.gp;
        LinearLayout who = UiHelper.column(this);
        who.setGravity(Gravity.CENTER_HORIZONTAL);
        who.setPadding(16 * u, 8 * u, 16 * u, 16 * u);
        View av = dv.ph != null ? UiHelper.photo(this, dv.ph, 64)
                : yav(!gp && pe.length == 1 ? pe[0] : null, () -> UiHelper.avatar(this, nm, dv.fc, 64));
        who.addView(av);
        TextView tn = UiHelper.text(this, nm, UiHelper.TEXT, true);
        UiHelper.size(tn, 24);
        tn.setGravity(Gravity.CENTER);
        put(who, tn, 8, false);
        if (!gp && pe.length == 1 && !nm.equals(Contacts.fmt(pe[0]))) put(who, UiHelper.text(this, Contacts.fmt(pe[0]), UiHelper.DIM, false), 4, false);
        if (dv.rcsGroup && !dv.notInGroup) put(who, UiHelper.link(this, "Edit group name", () -> editGroupName(t)), 8, false);
        else put(who, UiHelper.link(this, "Edit name", () -> rename(t)), 8, false);
        bd.addView(who);
        bd.addView(sims(CHAT, t, "Send from", () -> details(t)));
        if (prefs().getBoolean(Tgm.RCPC, false)) {
            bd.addView(UiHelper.switchRow(this, "Send delivered receipts", Tgm.rcon(this, 1, ad), v -> Tgm.rcst(this, 1, ad, v)));
            bd.addView(UiHelper.switchRow(this, "Receive delivered receipts", Tgm.rcon(this, 3, ad), v -> Tgm.rcst(this, 3, ad, v)));
        }
        bd.addView(UiHelper.switchRow(this, "Send read receipts", Tgm.rcon(this, 2, ad), v -> Tgm.rcst(this, 2, ad, v)));
        bd.addView(UiHelper.switchRow(this, "Send typing indicators", dv.tys,
                v -> db.setTypingChat(t, true, v ? "1" : "0")));
        bd.addView(UiHelper.switchRow(this, "Receive typing indicators", dv.tyr,
                v -> db.setTypingChat(t, false, v ? "1" : "0")));
        bd.addView(mrow("Mute", dv.mu, v -> db.scmu(t, v)));
        LinearLayout sec = UiHelper.across(this);
        sec.setPadding(16 * u, 12 * u, 16 * u, 12 * u);
        if (prefs().getBoolean("adv", false)) {
            bd.addView(UiHelper.choiceRow(this, "Transport", Db.XN, dv.md, k -> {
                db.smod(t, k);
                foot(sec, t);
            }));
            if (Db.fpon(this)) bd.addView(UiHelper.choiceRow(this, "Encryption pathway", Db.PN, dv.fp, k -> {
                db.sfp(t, k);
                foot(sec, t);
            }));
        } else {
            bd.addView(UiHelper.switchRow(this, "Texts only (SMS/MMS)", dv.md == Db.SMSMMS, v -> {
                db.smod(t, v ? Db.SMSMMS : Db.AUTO);
                foot(sec, t);
            }));
        }
        foot(sec, t);
        bd.addView(sec);
        if (You.on) { // Messages (fork): this chat's own sent bubble colors
            bd.addView(UiHelper.header(this, "Chat theme"));
            BubbleColors.addRows(this, bd, t, () -> details(t));
            // Messages (fork): Verify encryption, Archive, Block, Move to trash
            bd.addView(UiHelper.header(this, "Chat"));
            boolean one = !gp && pe.length == 1;
            if (one) bd.addView(UiHelper.row(this, "Verify encryption", "Compare a code to check encryption", null, () -> verify(t)));
            bd.addView(UiHelper.row(this, dv.archived ? "Unarchive" : "Archive", null, null, () -> {
                lact(dv.archived ? "unarchiving chat" : "archiving chat", () -> db.sarc(t, dv.archived ? 0 : System.currentTimeMillis()));
                details(t);
            }));
            if (one) bd.addView(UiHelper.row(this, dv.blocked ? "Unblock" : "Block", null, null, () -> {
                blk(pe[0], nm, !dv.blocked, true);
                hd.postDelayed(() -> {
                    if (vw == DETAILS && tid == t) details(t);
                }, 300);
            }));
            bd.addView(UiHelper.row(this, "Move to trash", null, null, () -> {
                inbox();
                trash(t, nm);
            }));
        }
        bd.addView(UiHelper.header(this, pe.length == 1 ? "1 other person" : pe.length + " other people"));
        // Messages (fork): an RCS group you're in can be managed here (Add people, remove, Leave group)
        boolean canManageGroup = dv.rcsGroup && !dv.notInGroup && You.on;
        if (canManageGroup) bd.addView(groupActionRow("person-add", "Add people", false, () -> openAddPeople(t)));
        for (int k = 0; k < pe.length; k++) {
            String p = pe[k], pn = dv.pns[k];
            LinearLayout rw = UiHelper.across(this);
            rw.setMinimumHeight(52 * u);
            rw.setPadding(16 * u, 0, 16 * u, 0);
            rw.setOnClickListener(x -> person(p));
            rw.setContentDescription(pn + ", open profile");
            if (canManageGroup) {
                // Long-press a member (or the accessibility action) to remove them
                rw.setOnLongClickListener(x -> {
                    You.popup(x, new String[]{"Remove from group"}, item -> confirmRemovePerson(t, p, pn));
                    return true;
                });
                rw.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override
                    public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                                android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Remove from group"));
                    }
                });
            }
            int pc = dv.pcs[k];
            rw.addView(yav(p, () -> UiHelper.avatar(this, pn, pc, 40)));
            LinearLayout tx = UiHelper.column(this, UiHelper.line(this, pn, UiHelper.TEXT, false));
            String pf = Contacts.fmt(p);
            if (!pn.equals(pf)) tx.addView(UiHelper.line(this, pf, UiHelper.DIM, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginStart(12 * u);
            rw.addView(tx, lp);
            bd.addView(rw);
        }
        if (canManageGroup) bd.addView(groupActionRow("leave", "Leave group", true, () -> confirmLeaveGroup(t)));
        else if (dv.notInGroup) side(bd, UiHelper.text(this, "You're not in this group anymore.", UiHelper.DIM, false), 12);
    }

    // ---- Messages (fork): group chat management on the Details screen -----------------------------------------

    /**
     * Builds one group action row ("Add people", "Leave group"), lined up with the member rows.
     * @param icon      the glyph name
     * @param label     the words
     * @param dangerous true for the red "Leave group" row
     * @param onTap     what a tap does
     * @return the row
     */
    private View groupActionRow(String icon, String label, boolean dangerous, Runnable onTap) {
        int u = UiHelper.unit(this);
        LinearLayout row = UiHelper.across(this);
        row.setMinimumHeight(56 * u);
        row.setPadding(16 * u, 0, 16 * u, 0);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout iconCircle = new android.widget.FrameLayout(this);
        iconCircle.setBackground(You.round(this, dangerous ? 0 : You.SEC_C, 20));
        View glyph = UiHelper.glyphView(this, icon, dangerous ? UiHelper.ERROR : You.ON_SEC_C, 1);
        iconCircle.addView(glyph, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        row.addView(iconCircle, new LinearLayout.LayoutParams(40 * u, 40 * u));
        TextView text = UiHelper.line(this, label, dangerous ? UiHelper.ERROR : UiHelper.TEXT, false);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        textParams.setMarginStart(12 * u);
        row.addView(text, textParams);
        row.setBackground(You.ripple(null, new android.graphics.drawable.ColorDrawable(0xffffffff)));
        row.setOnClickListener(v -> onTap.run());
        row.setContentDescription(label);
        return row;
    }

    /**
     * The group chat that the "Add people" screen adds to, or null when it's the normal New conversation screen.
     * Groups made on this phone have a negative id, so no number can stand for "none".
     */
    private Long addPeopleThread;

    /**
     * Opens "Add people": the New conversation picker, with an Add button that adds to this group.
     * @param t the thread id
     */
    private void openAddPeople(long t) {
        addPeopleThread = t;
        to.clear();
        newChat();
    }

    /**
     * Adds the picked people to the group, then goes back to its Details.
     * @param t       the thread id
     * @param picked  the picked numbers
     */
    private void addPickedPeople(long t, ArrayList<String> picked) {
        ArrayList<String> numbers = new ArrayList<>();
        for (String number : picked) {
            // a contact saved without the country code gets the SIM's, like when a group is made
            String full = number;
            try {
                full = RcsAuto.nums(this, RcsClient.asub(this, db, t), new String[]{number})[0];
            } catch (IOException ex) {
                RcsClient.p("group: " + number + " has no full form: " + ex.getMessage());
            }
            if (!full.matches("\\+[1-9][0-9]{6,14}")) {
                terr("Check " + number + ". Group members need a full phone number with the country code.");
                return;
            }
            if (!numbers.contains(full)) numbers.add(full);
        }
        notice(numbers.size() == 1 ? "Adding " + name(numbers.get(0)) + "\u2026" : "Adding " + numbers.size() + " people\u2026");
        runGroupRequest(t, () -> GroupChat.addPeople(this, db, t, numbers.toArray(new String[0])), "Couldn't add", () -> {
            addPeopleThread = null;
            to.clear();
            details(t);
        });
    }

    /**
     * Asks, then removes one person from the group.
     * @param t      the thread id
     * @param number their number
     * @param name   their name
     */
    private void confirmRemovePerson(long t, String number, String name) {
        TextView body = UiHelper.text(this, name + " won't get new messages from this group.", UiHelper.TEXT, false);
        UiHelper.panel(this, "Remove " + name + "?", body, new String[]{"Remove", "Cancel"}, button -> {
            if (button == 0) {
                runGroupRequest(t, () -> GroupChat.removePerson(this, db, t, number), "Couldn't remove " + name, () -> {
                    if (vw == DETAILS && tid == t) details(t);
                });
            }
            return true;
        });
    }

    /**
     * Asks, then leaves the group and opens the chat (which then shows "You're not in this group anymore").
     * @param t the thread id
     */
    private void confirmLeaveGroup(long t) {
        TextView body = UiHelper.text(this, "You won't get messages from this group anymore.", UiHelper.TEXT, false);
        UiHelper.panel(this, "Leave group?", body, new String[]{"Leave", "Cancel"}, button -> {
            if (button == 0) runGroupRequest(t, () -> GroupChat.leave(this, db, t), "Couldn't leave the group", () -> chat(t));
            return true;
        });
    }

    /**
     * Asks for a new group name and renames the group for everyone.
     * @param t the thread id
     */
    private void editGroupName(long t) {
        EditText field = UiHelper.field(this, "Group name");
        field.setSingleLine(true);
        field.setText(db.gv("nm:" + t));
        field.setSelection(field.length());
        TextView hint = UiHelper.text(this, "Everyone in the group sees this name.", UiHelper.DIM, false);
        hint.setPadding(0, 8 * UiHelper.unit(this), 0, 0);
        UiHelper.panel(this, "Group name", UiHelper.column(this, field, hint), new String[]{"Save", "Cancel"}, button -> {
            String name = field.getText().toString().trim();
            boolean changed = !name.isEmpty() && !name.equals(db.gv("nm:" + t));
            if (button == 0 && changed) {
                runGroupRequest(t, () -> GroupChat.rename(this, db, t, name), "Couldn't rename the group", () -> {
                    if (vw == DETAILS && tid == t) details(t);
                });
            }
            return true;
        });
        field.requestFocus();
    }

    /** A group request that talks to the server and may fail. */
    private interface GroupRequest {
        void run() throws IOException;
    }

    /**
     * Runs a group request in the background, then shows the error or runs {@code onDone}.
     * @param t          the thread id
     * @param request    the request
     * @param failPrefix the words before the error, e.g. "Couldn't leave the group"
     * @param onDone     what to do after it worked (on the main thread)
     */
    private void runGroupRequest(long t, GroupRequest request, String failPrefix, Runnable onDone) {
        work.execute(() -> {
            String error = null;
            try {
                request.run();
            } catch (IOException ex) {
                error = ex.getMessage();
                RcsClient.err("group request for thread " + t + " failed", ex);
            }
            String shownError = error;
            hd.post(() -> {
                if (isDestroyed()) return;
                if (shownError != null) notice(failPrefix + ": " + shownError);
                else onDone.run();
            });
        });
    }

    /**
     * Fills the Details footer with the send path of a chat: a lock line for MLS, else the
     * path in plain words. A change of the transport or the path calls it again.
     * @param sec the footer row, emptied first
     * @param t   the thread id
     */
    private void foot(LinearLayout sec, long t) {
        final int g = ++fgn;
        work.execute(() -> {
            String h = "", er = null;
            try {
                h = RcsClient.hint(this, db, t);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                er = "error reading the send path: " + ex;
            }
            // Messages (fork): "End-to-end encrypted" only when confirmed: the route is encrypted AND the newest RCS
            // message in the chat really went encrypted (same rule as the compose field's lock)
            if (er == null && h.startsWith("MLS encrypted RCS") && !newestRcsEncrypted(t)) h = NOT_CONFIRMED;
            // Messages (fork): "Keys verified" only while the code marked as verified still matches today's code
            boolean verifiedNow = false;
            String marked = VerifyKeys.verified(this, t);
            if (er == null && marked != null && h.startsWith("MLS encrypted RCS")) {
                try {
                    verifiedNow = marked.equals(safety(t).split("\n", 2)[0].trim());
                } catch (IOException | RuntimeException ex) {
                    RcsClient.p("details: thread " + t + " safety code not read: " + ex);
                }
            }
            boolean v2 = verifiedNow;
            String h2 = h, e2 = er;
            hd.post(() -> {
                if (g != fgn || vw != DETAILS || isDestroyed()) return;
                if (e2 == null) {
                    fpth(sec, h2, v2);
                } else {
                    sec.removeAllViews();
                    sec.addView(warn(e2), new LinearLayout.LayoutParams(0, -2, 1f));
                }
            });
        });
    }

    /**
     * Messages (fork): tells if the newest RCS message of a chat (sent or received) went end-to-end encrypted.
     * Worker thread.
     * @param t the thread id
     * @return false when it went plain or the chat has no RCS message in its newest 200
     */
    /** Messages (fork): footer state for an encrypted route whose newest RCS message went plain / doesn't exist. */
    private static final String NOT_CONFIRMED = "\u0000not confirmed";

    private boolean newestRcsEncrypted(long t) {
        try (Cursor c = db.msgs(t, null, null, 200, true)) {
            if (c == null || !c.moveToLast()) return false;
            do {
                int wire = You.wire(c.getInt(4));
                if (wire == 3) return true;
                if (wire == 2) return false;
            } while (c.moveToPrevious());
        } catch (IllegalStateException | android.database.SQLException ex) {
            RcsClient.p("details: thread " + t + " messages not read: " + ex);
        }
        return false;
    }

    /**
     * Draws the Details footer from a send path hint.
     * @param sec the footer row, emptied first
     * @param h   the hint from {@link RcsClient#hint}
     * @param verified true when the user verified this chat's keys and they still match
     */
    private void fpth(LinearLayout sec, String h, boolean verified) {
        sec.removeAllViews();
        if (h.startsWith("MLS encrypted RCS")) {
            sec.addView(UiHelper.glyphView(this, "lock", UiHelper.SUCCESS, 1));
            TextView st = UiHelper.text(this, verified ? "End-to-end encrypted \u2013 Keys verified" : "End-to-end encrypted",
                    UiHelper.SUCCESS, false);
            st.setPadding(8 * UiHelper.unit(this), 0, 0, 0);
            sec.addView(st);
        } else if (h.equals(NOT_CONFIRMED)) { // Messages (fork)
            sec.addView(UiHelper.text(this, "Not end-to-end encrypted yet", UiHelper.DIM, false));
        } else {
            sec.addView(UiHelper.text(this, "Not end-to-end encrypted. " + h, UiHelper.DIM, false));
        }
    }

    /**
     * Opens the name panel for a chat. Save stores the name just on this phone.
     * @param t the thread id
     */
    private void rename(long t) {
        EditText ed = UiHelper.field(this, "Conversation name");
        ed.setSingleLine(true);
        ed.setText(db.gv("nm:" + t));
        ed.setSelection(ed.length());
        LinearLayout bx = UiHelper.column(this, UiHelper.label(this, "Name on this phone", ed), ed);
        UiHelper.panel(this, "Edit name", bx, new String[]{"Save", "Cancel"}, k -> {
            if (k == 0) {
                db.sv("nm:" + t, ed.getText().toString().trim());
                if (vw == DETAILS && tid == t) details(t);
            }
            return true;
        });
        ed.requestFocus();
    }

    /**
     * Passes a permission answer to the screen that asked.
     * @param rq the request code
     * @param ps the permissions
     * @param gr the grant results
     */
    @Override
    public void onRequestPermissionsResult(int rq, String[] ps, int[] gr) {
        super.onRequestPermissionsResult(rq, ps, gr);
        boolean ok = gr.length > 0 && Arrays.stream(gr).allMatch(x -> x == PackageManager.PERMISSION_GRANTED);
        if (rq == 44 && chat != null) chat.result(44, ok ? RESULT_OK : RESULT_CANCELED, null);
        else if (rq == PERMS && vw == NEW) newChat();
        else if (rq == PERMS && vw == INBOX) lrows();
    }

    /**
     * Reads a page of messages from a thread.
     * @param t  the thread id
     * @param lo the oldest bound (inclusive), or null for none
     * @param hi the newest bound (inclusive), or null for none
     * @param n  the most rows to read
     * @param nw true to keep the newest {@code n} rows in range, false to keep the oldest
     * @return the message rows
     */
    @Override
    public Cursor messages(long t, long[] lo, long[] hi, int n, boolean nw) {
        return db.msgs(t, lo, hi, n, nw);
    }

    /**
     * Finds the messages of a thread whose text holds a query.
     * @param t the thread id
     * @param q the text to find
     * @return the bounds of the matches as {@code {ts, src, id}}, newest first
     */
    @Override
    public List<long[]> find(long t, String q) {
        return db.find(t, q);
    }

    /**
     * Sends a message over the line that fits the thread, and the files a share of many files queued.
     * @param t    the thread id
     * @param text the text, or empty
     * @param uri  the attachment uri, or null
     * @param rq   the row key this one answers, or an empty string
     * @param wi   the wire id for an RCS row, or an empty string for a fresh one
     * @return the raw send result
     */
    @Override
    public String send(long t, String text, String uri, String rq, String wi) {
        String r4 = RcsClient.send(getApplicationContext(), db, t, text, uri, rq, wi);
        // Messages (fork): the other files of a share go out only after the share's first file went out of the chat it
        // was shared to (see ShareQueue). When that send fails, they keep waiting w/ the draft for the next try.
        if (!Later.held(r4)) return r4;
        int bad = 0;
        for (String u4 : ShareQueue.take(db, t, uri)) {
            RcsClient.p("share of many files: sending the queued file " + u4);
            if (!Later.held(RcsClient.send(getApplicationContext(), db, t, "", u4, "", ""))) bad++;
        }
        if (bad > 0) {
            String tx = bad == 1 ? "1 shared file wasn't sent" : bad + " shared files weren't sent";
            hd.post(() -> {
                if (!isDestroyed()) notice(tx);
            });
        }
        return r4;
    }

    /**
     * Sends a failed RCS message again under its saved wire id.
     * @param t   the thread id
     * @param key the row key
     * @return the raw send result
     */
    @Override
    public String resend(long t, String key) {
        return RcsAuto.again(getApplicationContext(), db, t, key, true);
    }

    /**
     * Sends a sent RCS message as SMS / MMS.
     * @param t   the thread id
     * @param key the row key
     * @return the raw send result
     */
    @Override
    public String text(long t, String key) {
        return RcsAuto.text(getApplicationContext(), db, t, key);
    }

    /**
     * Tells if the not delivered tracker waits on a message.
     * @param key the row key
     * @return true while the tracker holds an entry for the row
     */
    @Override
    public boolean late(String key) {
        return !db.gv("nd:" + key).isEmpty();
    }

    /**
     * Sends or removes a reaction over RCS, or as SMS / MMS text.
     * @param t      the thread id
     * @param key    the row key
     * @param wire   the wire id
     * @param emoji  the emoji
     * @param body   the text of the target message
     * @param remove true to remove the reaction
     * @return the raw result
     */
    @Override
    public String react(long t, String key, String wire, String emoji, String body, boolean remove) {
        return RcsClient.rea(getApplicationContext(), db, t, key, wire == null ? "" : wire, body, emoji, remove);
    }

    /**
     * Gives the line hint for a thread in the words the screen shows.
     * @param t the thread id
     * @return the hint
     */
    @Override
    public String hint(long t) {
        return RcsClient.hint(this, db, t);
    }

    /**
     * Checks whether a thread sends as SMS or MMS.
     * @param t the thread id
     * @return true for SMS or MMS
     */
    @Override
    public boolean texting(long t) {
        return texting(t, RcsClient.hint(this, db, t));
    }

    /** Messages (fork): chat list route marks: none (texting / unknown), RCS, or end-to-end encrypted RCS. */
    static final int ROUTE_TEXT = 0, ROUTE_RCS = 1, ROUTE_ENCRYPTED = 2;

    /** Messages (fork): route of each chat in the list, by thread id: {last message time, route, worked out at}. */
    private final java.util.concurrent.ConcurrentHashMap<Long, long[]> routes = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Messages (fork): works out how a chat in the list sends, for its avatar badge. Reuses the last answer while
     * the chat has no new message and the answer is under a minute old. Worker thread.
     * @param t  the thread id
     * @param ts the chat's last message time
     * @return {@link #ROUTE_TEXT}, {@link #ROUTE_RCS} or {@link #ROUTE_ENCRYPTED}
     */
    private int routeOf(long t, long ts) {
        long now = System.currentTimeMillis();
        long[] known = routes.get(t);
        if (known != null && known[0] == ts && now - known[2] < 60_000L) return (int) known[1];
        int route;
        try {
            String h = RcsClient.hint(this, db, t);
            boolean encrypted = h.startsWith("MLS encrypted RCS") || h.startsWith("Waiting for encrypted file");
            route = encrypted ? ROUTE_ENCRYPTED : texting(t, h) ? ROUTE_TEXT : ROUTE_RCS;
        } catch (RuntimeException ex) {
            route = ROUTE_TEXT;
        }
        routes.put(t, new long[]{ts, route, now});
        return route;
    }

    /**
     * Tells if a thread sends as SMS or MMS, from its route hint.
     * @param t the thread id
     * @param h the route hint from {@link RcsClient#hint}
     * @return true for SMS or MMS
     */
    private boolean texting(long t, String h) {
        if (You.on) {
            // Messages (fork): "Text message" until RCS is confirmed (looked-up caps, a live MLS link, an RCS
            // group); unknown caps and "waiting" states count as texting
            boolean ok = h.startsWith("MLS encrypted RCS") || h.startsWith("Waiting for encrypted file")
                    || h.startsWith("Legacy encryption") || h.startsWith("RCS without MLS") && !h.contains("no RCS");
            // a 1:1 chat whose person the RCS lookup found counts as RCS too, unless the route is plain text
            // or this phone has no RCS registration (an encrypted chat that waits for its setup never goes as SMS)
            if (!ok && RcsClient.peerRcs(db, t) && !h.startsWith("SMS") && !h.startsWith("MMS")
                    && !h.startsWith("Waiting for RCS registration") && !h.startsWith("Check the sending line")) ok = true;
            return db.mode(t) == Db.SMSMMS || !ok;
        }
        return db.mode(t) == Db.SMSMMS || h.startsWith("SMS") || h.startsWith("MMS");
    }

    /**
     * Checks whether a thread is a group.
     * @param t the thread id
     * @return true for a group
     */
    @Override
    public boolean group(long t) {
        return db.grp(t);
    }

    /**
     * Gives the title of a thread.
     * @param t the thread id
     * @return the title
     */
    @Override
    public String title(long t) {
        return ttl(db.gv("nm:" + t), db.dname(t), db.drec(t), db.grp(t));
    }

    /**
     * Names a number: the contact name, else the number in the phone's format.
     * Without the contacts permission it gives the formatted number.
     * @param n the number
     * @return the name
     */
    @Override
    public String name(String n) {
        if (Db.isUnknownSender(n)) return "Unknown sender"; // Messages (fork): Android's placeholder address
        String c = has(android.Manifest.permission.READ_CONTACTS) ? Contacts.name(this, n) : null;
        if (c != null) return c;
        return Contacts.fmt(n);
    }

    /**
     * Gives the contact photo of a number.
     * @param n the number
     * @return the photo uri, or null w/o the contacts perm / a photo
     */
    @Override
    public Uri photo(String n) {
        return has(android.Manifest.permission.READ_CONTACTS) ? Contacts.photo(this, n) : null;
    }

    /**
     * Gets the avatar color of a number from the store.
     * @param n  the number
     * @param nm the display name
     * @return the fill color
     */
    @Override
    public int color(String n, String nm) {
        return db.colr(n, nm);
    }

    /**
     * Opens the profile page of a person.
     * @param n the person's number
     */
    @Override
    public void person(String n) {
        if (vw != PERSON) pfr = vw;
        if (chat != null) chat.close();
        chat = null;
        pnum = n;
        int u = UiHelper.unit(this);
        String nm = name(n), nf = Contacts.fmt(n), e = Db.ckey(n);
        boolean kn = has(android.Manifest.permission.READ_CONTACTS) && Contacts.name(this, n) != null;
        LinearLayout cl = UiHelper.column(this);
        cl.addView(UiHelper.bar(this, this::back, "Back", null, ""));
        LinearLayout bd = UiHelper.column(this);
        LinearLayout who = UiHelper.column(this);
        who.setGravity(Gravity.CENTER_HORIZONTAL);
        who.setPadding(16 * u, 8 * u, 16 * u, 16 * u);
        View av = yav(n, () -> UiHelper.avatar(this, nm, db.colr(n, nm), 64));
        Uri pu = photo(n);
        if (pu != null) {
            try {
                av = UiHelper.photo(this, Chat.decode(this, pu, 64 * u), 64);
            } catch (IOException ex) {
                notice("Contact photo not loaded: " + ex.getMessage());
            }
        }
        who.addView(av);
        TextView tn = UiHelper.text(this, nm, UiHelper.TEXT, true);
        UiHelper.size(tn, 24);
        tn.setGravity(Gravity.CENTER);
        put(who, tn, 8, false);
        if (!nm.equals(nf)) put(who, UiHelper.text(this, nf, UiHelper.DIM, false), 4, false);
        bd.addView(who);
        LinearLayout acts = UiHelper.across(this);
        acts.setGravity(Gravity.TOP);
        acts.setPadding(16 * u, 0, 16 * u, 16 * u);
        pact(acts, "call", "Call", () -> startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", n, null))));
        pact(acts, "send", "Message", () -> work.execute(() -> {
            try {
                long t = db.tid(n, 0);
                hd.post(() -> {
                    if (!isDestroyed()) chat(t);
                });
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                hd.post(() -> notice("error opening chat with " + n + ": " + ex));
            }
        }));
        if (!kn) pact(acts, "contact", "Add contact", () -> addc(n));
        bd.addView(acts);
        TextView cq = UiHelper.text(this, "Colour", UiHelper.DIM, false);
        cq.setPadding(16 * u, 0, 16 * u, 0);
        bd.addView(cq);
        LinearLayout cr = UiHelper.across(this);
        cr.setPadding(16 * u, 8 * u, 16 * u, 16 * u);
        int cc = db.colr(n, nm);
        for (int d = 0; d < Db.PAL.length; d++) {
            View sw = new View(this);
            sw.setBackground(new UiHelper.Box(this, Db.PAL[d], UiHelper.DIVIDER, UiHelper.GROUND, false));
            sw.setContentDescription("Colour " + (d + 1));
            int fd = d;
            sw.setOnClickListener(vz -> {
                db.colr(n, fd);
                person(n);
            });
            FrameLayout rg = new FrameLayout(this);
            if (Db.PAL[d] == cc) rg.setBackground(new UiHelper.Box(this, UiHelper.BORDER, 0, 0, false));
            rg.setPadding(2 * u, 2 * u, 2 * u, 2 * u);
            rg.addView(sw, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(40 * u, 40 * u);
            sp.setMarginStart(d == 0 ? 0 : 8 * u);
            cr.addView(rg, sp);
        }
        bd.addView(cr);
        LinearLayout rr = UiHelper.row(this, "RCS chats", "Checking", null, null);
        TextView rv = UiHelper.val(rr);
        bd.addView(rr);
        boolean ml = db.mlsw(e);
        bd.addView(UiHelper.row(this, "End-to-end encryption", ml ? "On" : "Off", null, null));
        bd.addView(UiHelper.row(this, "In your contacts", kn ? "Yes" : "No", null, null));
        int gw = db.gwith(e);
        bd.addView(UiHelper.row(this, "Group chats with you", gw == 0 ? "None" : Integer.toString(gw), null, null));
        cl.addView(UiHelper.scroll(this, You.cards(bd)), new LinearLayout.LayoutParams(-1, 0, 1f));
        show(PERSON, cl);
        work.execute(() -> {
            String rs;
            try {
                int cp = RcsClient.rcap(getApplicationContext(), n);
                rs = cp < 0 ? "Unknown, RCS isn't set up on this phone" : (cp & 1) != 0 ? "Yes" : "No";
            } catch (IOException ex) {
                rs = "Couldn't check RCS: " + Tgm.fe(getApplicationContext(), String.valueOf(ex.getMessage()));
            }
            String r2 = rs;
            hd.post(() -> {
                if (vw == PERSON && n.equals(pnum)) rv.setText(r2);
            });
        });
    }

    /**
     * Adds a profile action to a row: an icon button with its name under it.
     * @param row the action row
     * @param g   the glyph name
     * @param nm  the action name, for the label and the tooltip
     * @param go  the action
     */
    private void pact(LinearLayout row, String g, String nm, Runnable go) {
        int u = UiHelper.unit(this);
        LinearLayout c = UiHelper.column(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(UiHelper.iconButton(this, g, nm, UiHelper.RAISED, UiHelper.BORDER, go), new LinearLayout.LayoutParams(-2, -2));
        TextView tl = UiHelper.text(this, nm, UiHelper.DIM, false);
        tl.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = 8 * u;
        c.addView(tl, tp);
        row.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    /**
     * Gives the addresses of the thread members.
     * @param t the thread id
     * @return the addresses
     */
    @Override
    public String[] members(long t) {
        return db.drec(t);
    }

    /**
     * Tells if a single contact thread reaches a contact with a birthday today.
     * @param t the thread id
     * @return true when the thread has one member and that contact has a birthday today
     */
    /**
     * Tells if a message is starred.
     * @param key the message row key
     * @return true when the message is starred
     */
    @Override
    public boolean starred(String key) {
        return !db.gv("sr:" + key).isEmpty();
    }

    /**
     * Stars or unstars a message.
     * @param key the message row key
     * @param on  true to star, false to unstar
     */
    @Override
    public void star(String key, boolean on) {
        if (on) db.sv("sr:" + key, "1");
        else db.del("sr:" + key);
    }

    /**
     * Reads the saved colour choice of a thread.
     * @param tid the thread id
     * @return the colour index as text, or "" for the default
     */
    @Override
    public String tint(long tid) {
        return db.gv("col:" + tid);
    }

    /**
     * Builds the Key Verifier code of a 1:1 thread.
     * @param tid the thread id
     * @return 60 digits, in 12 groups of 5 separated by a space
     * @throws IOException when the thread isn't 1:1 / the key lookup fails / a side has no keys
     */
    @Override
    public String safety(long tid) throws IOException {
        return RcsClient.scode(this, db, tid);
    }

    /** Messages (fork): opens the Verify encryption page of a chat. */
    @Override
    public void verify(long t) {
        VerifyKeys.open(this, t, title(t), () -> safety(t), () -> {
            if (vw == DETAILS && tid == t && !isDestroyed()) details(t);
        });
    }

    /**
     * Messages (fork): the chat screen menu's chat actions, w/ the same effects as the chat list's long-press
     * menu (Move to trash = trash w/ Undo, like Delete chat there).
     */
    @Override
    public void chatActions(long t, java.util.function.Consumer<LinkedHashMap<String, Runnable>> show) {
        work.execute(() -> {
            LinkedHashMap<String, Runnable> m = new LinkedHashMap<>();
            try {
                String[] pe = db.drec(t);
                boolean one = !db.grp(t) && pe.length == 1;
                String nm = title(t);
                long mv = db.cmu(t);
                boolean mu = mv == -1 || Db.muo(mv, System.currentTimeMillis());
                boolean ar = !db.gv("ar:" + t).isEmpty();
                boolean bk = false;
                if (one) {
                    try {
                        bk = BlockedNumberContract.isBlocked(this, pe[0]);
                    } catch (SecurityException ex) {
                        RcsClient.p("chat menu: block state of thread " + t + " not read: " + ex);
                    }
                }
                boolean bk2 = bk;
                m.put(mu ? "Unmute" : "Mute", () -> lact(mu ? "unmuting chat" : "muting chat", () -> db.scmu(t, mu ? 0 : -1)));
                m.put(ar ? "Unarchive" : "Archive", () -> {
                    lact(ar ? "unarchiving chat" : "archiving chat", () -> db.sarc(t, ar ? 0 : System.currentTimeMillis()));
                    if (!ar) back(); // an archived chat closes
                });
                if (one) m.put(bk ? "Unblock" : "Block", () -> blk(pe[0], nm, !bk2, true));
                m.put("Move to trash", () -> {
                    back();
                    if (vw == INBOX) trash(t, nm);
                });
            } catch (IllegalStateException | IllegalArgumentException | SecurityException | android.database.SQLException ex) {
                RcsClient.p("chat menu: thread " + t + " actions not read: " + ex);
            }
            hd.post(() -> show.accept(m));
        });
    }

    /**
     * Saves the colour choice of a thread.
     * @param tid the thread id
     * @param hex the colour index as text, or "" for the default
     */
    @Override
    public void tint(long tid, String hex) {
        if (hex == null || hex.isEmpty()) db.del("col:" + tid);
        else db.sv("col:" + tid, hex);
    }

    /**
     * Reads the saved background choice of a thread.
     * @param tid the thread id
     * @return the stored choice, or "" when the thread keeps the theme ground
     */
    @Override
    public String wall(long tid) {
        return db.gv("bg:" + tid);
    }

    /**
     * Saves the background choice of a thread.
     * @param tid the thread id
     * @param w4  the choice, or "" to go back to the theme ground
     */
    @Override
    public void wall(long tid, String w4) {
        if (w4 == null || w4.isEmpty()) db.del("bg:" + tid);
        else db.sv("bg:" + tid, w4);
    }

    /**
     * Tells if a single contact thread reaches a contact with a birthday today.
     * @param t the thread id
     * @return true when the thread has one member and that contact has a birthday today
     */
    @Override
    public boolean birthday(long t) {
        String[] mb = db.drec(t);
        if (mb.length != 1 || !has(android.Manifest.permission.READ_CONTACTS)) return false;
        try {
            return Contacts.bday(this, mb[0]);
        } catch (SecurityException | IllegalStateException ex) {
            RcsClient.err("reading the birthday of " + mb[0], ex);
            return false;
        }
    }

    /**
     * Gives the subscription that sends in a thread.
     * @param t the thread id
     * @return the line, or -1 when no line can send
     */
    @Override
    public int line(long t) {
        try {
            return usub(db.sbi(t));
        } catch (IOException ex) {
            return -1;
        }
    }

    /**
     * Reads the saved draft of a thread.
     * @param t the thread id
     * @return the text and the attachment uri (null when there's none)
     */
    @Override
    public String[] draft(long t) {
        return db.draft(t);
    }

    /**
     * Saves the draft of a thread.
     * @param t    the thread id
     * @param text the text
     * @param uri  the attachment uri, or null
     */
    @Override
    public void draft(long t, String text, String uri) {
        db.draft(t, text, uri);
    }

    /**
     * Reads the saved reply target of a thread.
     * @param t the thread id
     * @return the row key, or an empty string
     */
    @Override
    public String replyDraft(long t) {
        return db.replyDraft(t);
    }

    /**
     * Saves the reply target of a thread.
     * @param t   the thread id
     * @param key the row key, or an empty string for none
     */
    @Override
    public void replyDraft(long t, String key) {
        db.setReplyDraft(t, key);
    }

    /**
     * Reads the saved MMS subject of a thread.
     * @param t the thread id
     * @return the subject, or an empty string
     */
    @Override
    public String subjDraft(long t) {
        return db.gv("subj:" + t);
    }

    /**
     * Saves the MMS subject of a thread.
     * @param t the thread id
     * @param s the subject, or an empty string for none
     */
    @Override
    public void subjDraft(long t, String s) {
        db.sv("subj:" + t, s);
    }

    /**
     * Counts the reactions on a set of messages.
     * @param keys the row keys
     * @return each row key w/ reactions and its emoji counts
     */
    @Override
    public Map<String, ? extends Map<String, Integer>> reactions(java.util.Collection<String> keys) {
        return db.reactions(keys);
    }

    /**
     * Gives my reaction on a message.
     * @param key the row key
     * @return the emoji, or an empty string for none
     */
    @Override
    public String myReaction(String key) {
        return db.myReaction(key);
    }

    /**
     * Gives the members that are typing in a thread.
     * @param t the thread id
     * @return the addresses
     */
    @Override
    public String[] typing(long t) {
        return Tgm.typing(t);
    }

    /**
     * Tells the other side that I'm typing.
     * @param t the thread id
     */
    @Override
    public void typed(long t) {
        Tgm.typed(this, t);
    }

    /**
     * Tells the other side that I stopped typing.
     * @param t the thread id
     */
    @Override
    public void typingStop(long t) {
        Tgm.typingStop(this, t);
    }

    /**
     * Sets the typing listener, which runs on the main thread.
     * @param on the listener that gets the thread id, or null to clear it
     */
    @Override
    public void typingListen(LongConsumer on) {
        Tgm.onTyping(on == null ? null : id -> hd.post(() -> on.accept(id)));
    }

    /**
     * Clears the notification of a thread and marks it read.
     * @param t the thread id
     */
    @Override
    public void markRead(long t) {
        Notify.clear(getApplicationContext(), t);
        db.markRead(t);
    }

    /**
     * Sends the read receipt of a thread in the background (when the thread has a receipt target).
     * @param t the thread id
     */
    @Override
    public void readReceipt(long t) {
        String ad = RcsClient.rdto(this, db, t);
        if (ad == null) return;
        Context ap = getApplicationContext();
        work.execute(() -> RcsClient.p("read receipt " + ad + ": " + RcsClient.act(ap, "rdsnd", ad, db.sbi(t))));
    }

    /**
     * Deletes a message.
     * @param key the row key
     * @return the row count
     */
    @Override
    public int delete(String key) {
        return db.delete(key);
    }

    /**
     * Finds a one time code in a message.
     * @param body the message text
     * @return the code, or null
     */
    @Override
    public String otp(String body) {
        return Notify.otp(body);
    }

    /**
     * Goes back to the inbox.
     */
    @Override
    public void close() {
        inbox();
    }

    /** Sets the shared context and opens the logs in each process of the app. */
    public static final class App extends Application {
        /** Sets the shared context and opens the logs before any component starts. */
        @Override
        public void onCreate() {
            super.onCreate();
            RcsClient.CTX = this;
            Info.open(this);
        }
    }

    /** Takes an SMS_DELIVER broadcast. Android sends it to the default SMS app. */
    public static final class SmsRx extends BroadcastReceiver {
        /**
         * Passes the SMS to the SMS handler.
         * @param cx the context
         * @param it the broadcast intent
         */
        @Override
        public void onReceive(Context cx, Intent it) {
            SmsIn.receive(cx, it);
        }
    }

    /** Takes a WAP_PUSH_DELIVER broadcast for MMS. Android sends it to the default SMS app. */
    public static final class MmsRx extends BroadcastReceiver {
        /**
         * Passes the MMS push to the MMS handler.
         * @param cx the context
         * @param it the broadcast intent
         */
        @Override
        public void onReceive(Context cx, Intent it) {
            MmsIn.receive(cx, it);
        }
    }

    /**
     * Sends a quick reply for the phone app when a call gets declined with a message.
     * The intent holds an sms, smsto, mms or mmsto uri and EXTRA_TEXT.
     */
    public static final class Rvm extends Service {
        private final ExecutorService ex = Executors.newSingleThreadExecutor();

        /**
         * Sends the quick reply to each number in the intent.
         * @param it the intent w/ the uri and the text
         * @param fl the start flags
         * @param id the start id
         * @return {@code START_NOT_STICKY}
         */
        @Override
        public int onStartCommand(Intent it, int fl, int id) {
            Uri d = it == null ? null : it.getData();
            String tx = it == null ? null : it.getStringExtra(Intent.EXTRA_TEXT);
            if (d == null || tx == null || tx.isEmpty()) {
                RcsClient.p("respond via message without a number or text: " + it);
                stopSelf(id);
                return START_NOT_STICKY;
            }
            String sj = it.getStringExtra(Intent.EXTRA_SUBJECT);
            if (sj != null && !sj.trim().isEmpty()) {
                RcsClient.p("respond via message carries the subject \"" + sj.trim() + "\", sending it as the first line");
                tx = sj.trim() + "\n" + tx;
            }
            final String bd = tx;
            ArrayList<String> ns = new ArrayList<>();
            for (String p : d.getSchemeSpecificPart().replaceFirst("^//", "").replaceFirst("\\?.*$", "").split("[,;]")) {
                String n = a4num(p);
                if (n != null) ns.add(n);
            }
            if (ns.isEmpty()) {
                RcsClient.p("respond via message with no valid number: " + d);
                stopSelf(id);
                return START_NOT_STICKY;
            }
            Context cx = getApplicationContext();
            ex.execute(() -> {
                Db db = Db.one(cx);
                try {
                    long t = db.lnew(String.join(", ", ns), ns.toArray(new String[0]), false);
                    String r = RcsClient.send(cx, db, t, bd, null, "", "");
                    if (!Later.sent(r)) Notify.failed(cx, t, r);
                } finally {
                    stopSelf(id);
                }
            });
            return START_NOT_STICKY;
        }

        /**
         * Stops the send executor.
         */
        @Override
        public void onDestroy() {
            ex.shutdown();
            super.onDestroy();
        }

        /**
         * Gives no binding.
         * @param it the intent
         * @return null
         */
        @Override
        public IBinder onBind(Intent it) {
            return null;
        }
    }
}
