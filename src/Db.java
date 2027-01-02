// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.Bundle;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.provider.Telephony;
import android.util.Base64;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;

/**
 * The message store facade.
 * Every message row lives in the system telephony provider, so any other messaging app and
 * any backup tool reads the same history. This class just keeps what the provider has no
 * column for: the per thread transport choice, the end to end encryption state, and the chat folders.
 */
final class Db extends SQLiteOpenHelper {
    static final String NM = "jj.db";
    static final int VN = 8;

    static final int AUTO = 0;
    static final int SMSMMS = 1;
    static final int RCS = 2;
    static final int E2EE = 3;

    static final int PNONE = 0;
    static final int PMLS = 1;
    static final int PETF = 2;

    static final int WSMS = 1;
    static final int WMMS = 2;
    static final int WRCS = 3;
    static final int WETF = 4;
    static final int WMLS = 5;

    static final long FCODE = -2;
    static final String FCN = "RCS Verification Codes";
    static final String[] FTN = {"1:1 chats", "Groups", "Saved contacts", "Unknown senders",
            "Short codes and businesses", "RCS chats", "Text chats (SMS/MMS)",
            "End-to-end encrypted chats", "Muted chats"};
    static final int TMU = 1 << 8;
    static final int TVC = 1 << 9;

    static final int RNONE = 0;
    static final int RDLV = 1;
    static final int RDSP = 2;

    static final int SNONE = 0;
    static final int SSEND = 1;
    static final int SSENT = 2;
    static final int SDLV = 3;
    static final int SREAD = 4;
    static final int SFAIL = 5;

    static final String[] XN = {"Automatic", "SMS/MMS", "Plaintext RCS", "Encrypted RCS"};
    static final String[] PN = {"Automatic", "MLS Encrypted RCS (GSMA standard)",
            "Google Messages' Encrypted RCS (Etouffee) (Legacy)"};
    static final String[] WN = {"none", "SMS", "MMS", "RCS", "Etouffee (Legacy E2EE RCS)", "MLS"};

    static final Uri CV = Uri.parse("content://mms-sms/conversations?simple=true");
    static final Uri CA = Uri.parse("content://mms-sms/canonical-address/");
    static final Uri MM = Uri.parse("content://mms");
    static final String TAG = "jj1?";
    /** Title for a group with no known member names. */
    static final String GCHAT = "Group chat";
    /** Lock for read-merge-write on the group member store. */
    private static final Object GML = new Object();
    /** Contact colors: art purple, gold, gray, dark gold, and app green. */
    static final int[] PAL = {0xff6c3295, 0xffffbf13, 0xffb4b4b4, 0xffa14f00, 0xff19b106};
    /** Picks the palette slot for a new contact. */
    private static final java.security.SecureRandom RND = new java.security.SecureRandom();
    /** Lock for the read-seed-write on contact colors. */
    private static final Object CLK = new Object();

    private final Context cx;
    private static volatile Runnable WT;
    private static volatile Db ONE;

    /**
     * Opens the settings store and keeps the context for provider access.
     * @param c4 any context, used for its database path and its content resolver
     */
    Db(Context c4) {
        super(c4, NM, null, VN);
        this.cx = c4;
        setWriteAheadLoggingEnabled(true);
    }

    /**
     * Gets the process-wide store, opened on the app context.
     * @param c4 any context
     * @return the store, which you must not close
     */
    static Db one(Context c4) {
        Db d4 = ONE;
        if (d4 != null) return d4;
        synchronized (Db.class) {
            if (ONE == null) ONE = new Db(c4.getApplicationContext());
            return ONE;
        }
    }

    /**
     * Creates the key value, local message, reaction, and folder tables.
     * @param d4 the new database
     */
    @Override
    public void onCreate(SQLiteDatabase d4) {
        d4.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)");
        d4.execSQL("CREATE TABLE local_msg(tid INTEGER, line TEXT, mid TEXT, sender TEXT, body TEXT, outgoing INTEGER, ts INTEGER, rd INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(tid,line,mid))");
        d4.execSQL("CREATE TABLE react(rk TEXT, sender TEXT, emoji TEXT, ts INTEGER, PRIMARY KEY(rk,sender))");
        fdb(d4);
    }

    /**
     * Creates the folder tables and the code folder row.
     * @param d4 the database
     */
    private static void fdb(SQLiteDatabase d4) {
        d4.execSQL("CREATE TABLE IF NOT EXISTS fold(id INTEGER PRIMARY KEY AUTOINCREMENT, nm TEXT, pos INTEGER, ty INTEGER, unr INTEGER, al INTEGER, qs INTEGER, qe INTEGER, qon INTEGER, wd TEXT, mu INTEGER, gen INTEGER, hid INTEGER NOT NULL DEFAULT 0)");
        d4.execSQL("CREATE TABLE IF NOT EXISTS fmem(fid INTEGER, tid INTEGER, inc INTEGER, PRIMARY KEY(fid,tid))");
        d4.execSQL("INSERT OR IGNORE INTO fold(id, nm, pos, ty, unr, al, qs, qe, qon, wd, mu, gen, hid) VALUES(?, ?, 0, ?, 0, 2, 1320, 420, 0, '', 0, 0, 1)",
                new Object[]{FCODE, FCN, TVC});
    }

    /**
     * Drops the old message tables and keeps the key value rows.
     * Version 1 and 2 held thr and msg. Those rows now live in the system provider, so the
     * tables go. The kv table survives untouched, because it carries the prekeys and the
     * ratchet state, and losing those would break every open session.
     * Version 5 adds the read flag of local rows, where old rows count as read, and the
     * reaction table. It also rewrites each old nonzero status, a grpc or HTTP code, to SFAIL.
     * Version 6 adds the folder tables and the code folder row.
     * Version 7 adds the hide-from-All flag of a folder, true for the code folder.
     * Version 8 turns off notifications for the code folder.
     * @param d4 the database
     * @param o4 the version on disk
     * @param n4 the version this build wants
     */
    @Override
    public void onUpgrade(SQLiteDatabase d4, int o4, int n4) {
        if (o4 < 3) {
            d4.execSQL("DROP TABLE IF EXISTS msg");
            d4.execSQL("DROP TABLE IF EXISTS thr");
            d4.execSQL("CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT)");
        }
        if (o4 < 4) {
            d4.execSQL("CREATE TABLE IF NOT EXISTS local_msg(tid INTEGER, line TEXT, mid TEXT, sender TEXT, body TEXT, outgoing INTEGER, ts INTEGER, PRIMARY KEY(tid,line,mid))");
        }
        if (o4 < 5) {
            d4.execSQL("ALTER TABLE local_msg ADD COLUMN rd INTEGER NOT NULL DEFAULT 1");
            d4.execSQL("CREATE TABLE IF NOT EXISTS react(rk TEXT, sender TEXT, emoji TEXT, ts INTEGER, PRIMARY KEY(rk,sender))");
            ArrayList<String[]> ls = new ArrayList<>();
            Cursor c4 = d4.rawQuery("SELECT k, v FROM kv WHERE k LIKE 'm:%' OR k LIKE 'n:%'", null);
            try {
                while (c4.moveToNext()) {
                    String[] mt = Cid.nz(c4.getString(1)).split(",", -1);
                    if (mt.length > 1 && !mt[1].isEmpty() && !"0".equals(mt[1])) {
                        mt[1] = Integer.toString(SFAIL);
                        ls.add(new String[]{c4.getString(0), String.join(",", mt)});
                    }
                }
            } finally {
                c4.close();
            }
            for (String[] kv : ls) {
                ContentValues cv = new ContentValues();
                cv.put("v", kv[1]);
                d4.update("kv", cv, "k=?", new String[]{kv[0]});
            }
        }
        if (o4 < 6) {
            fdb(d4);
        } else if (o4 < 7) {
            d4.execSQL("ALTER TABLE fold ADD COLUMN hid INTEGER NOT NULL DEFAULT 0");
            d4.execSQL("UPDATE fold SET hid = 1 WHERE id = " + FCODE);
        }
        if (o4 >= 6 && o4 < 8) {
            d4.execSQL("UPDATE fold SET al = 2 WHERE id = " + FCODE);
        }
    }

    /**
     * Finds or creates a local (MLS) thread for a recipient set.
     * @param ad  the address, which must be non-empty
     * @param pe  the recipient addresses, which must be non-empty
     * @param req true to force the encrypted mode on the thread
     * @return the local thread id
     * @throws IllegalArgumentException when the address / the recipients are empty
     */
    long lnew(String ad, String[] pe, boolean req) {
        if (ad == null || ad.isEmpty() || pe == null || pe.length == 0) {
            throw new IllegalArgumentException("address and recipients are required");
        }
        pe = pe.clone();
        java.util.Arrays.sort(pe);
        ad = String.join(", ",pe);
        long old = lfind(ad);
        if (old != 0L) {
            if (req) {
                smod(old, E2EE);
                sfp(old, PMLS);
            }
            return old;
        }
        long t4 = java.util.UUID.randomUUID().getMostSignificantBits() | Long.MIN_VALUE;
        sv("lc:" + t4, "1");
        sv("ad:" + t4, ad);
        StringBuilder sb = new StringBuilder();
        for (String s4 : pe) {
            if (sb.length() != 0) {
                sb.append(',');
            }
            sb.append(s4);
        }
        sv("pr:" + t4, sb.toString());
        smod(t4, req ? E2EE : AUTO);
        sfp(t4, req ? PMLS : PNONE);
        return t4;
    }

    /**
     * Checks whether a thread has any local history.
     * @param th the local thread id
     * @return true when the thread is sealed / has a local row
     */
    boolean seen(long th) {
        if ("1".equals(gv("se:" + th))) return true;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM local_msg WHERE tid=? LIMIT 1",new String[]{Long.toString(th)})) { return c.moveToFirst(); }
    }

    /**
     * Marks a thread as having history.
     * @param th the local thread id
     */
    void seal(long th) { sv("se:" + th,"1"); }

    /**
     * Maps a local thread to a provider thread for an address.
     * @param th the thread id
     * @param ad the peer address, or the group id for a group
     * @return the provider thread id, or {@code th} when it isn't local
     * @throws IllegalArgumentException when the address doesn't match the thread
     */
    long proxy(long th, String ad) {
        if (!loc(th)) return th;
        boolean group = !ad.isEmpty() && ad.equals(rgid(th));
        if (!group && !(rec(th).length == 1 && ad.equals(rec(th)[0]))) throw new IllegalArgumentException("Wrong conversation address");
        long id = map(th,java.util.Collections.singleton(ad));
        sv("ad:" + id,ad);
        if (group) sv("gp:" + id,"1");
        return id;
    }

    /**
     * Maps a local thread to a provider thread for a recipient set.
     * @param th the thread id
     * @param pe the recipient addresses
     * @return the provider thread id, or {@code th} when it isn't local
     * @throws IllegalArgumentException when the set differs from the thread recipients
     */
    long proxy(long th, String[] pe) {
        java.util.Set<String> all = new java.util.TreeSet<>(java.util.Arrays.asList(pe));
        if (all.isEmpty() || !all.equals(new java.util.TreeSet<>(java.util.Arrays.asList(rec(th))))) throw new IllegalArgumentException("Recipient list differs from conversation");
        return loc(th) ? map(th,all) : th;
    }

    /**
     * Gets or creates the provider thread for a recipient set and links it to a local thread.
     * @param th the local thread id
     * @param pe the recipient addresses
     * @return the provider thread id
     * @throws IllegalStateException when the provider thread links to another local thread
     */
    private long map(long th, java.util.Set<String> pe) {
        long id = Telephony.Threads.getOrCreateThreadId(cx,pe);
        String key = "pxr:" + id;
        String own = gv(key);
        if (!own.isEmpty() && !Long.toString(th).equals(own)) throw new IllegalStateException("Provider thread already belongs to another conversation");
        sv(key,Long.toString(th));
        if (sbi(th) >= 0) ssb(id,sbi(th));
        return id;
    }

    /**
     * Messages (fork): finds the chat that already has messages with one person, so New conversation opens it
     * instead of an empty second one. It creates nothing.
     * @param number the person's number or email address
     * @return the chat id, or 0 when there are no messages yet
     */
    long chatWith(String number) {
        long own = lfind(number);
        if (own != 0L && seen(own)) return own;
        boolean mail = number.indexOf('@') > 0;
        try (Cursor c = cx.getContentResolver().query(CV, new String[]{"_id", "recipient_ids"}, "message_count>0", null, "date DESC")) {
            if (c == null) return 0L;
            java.util.Map<String, String> addresses = cmap();
            while (c.moveToNext()) {
                String[] people = rset(c.getString(1), addresses);
                if (people.length != 1) continue;
                if (mail ? number.equalsIgnoreCase(people[0]) : android.telephony.PhoneNumberUtils.compare(cx, number, people[0])) return chatOf(c.getLong(0));
            }
        }
        return 0L;
    }

    /**
     * Messages (fork): the chat that shows a provider thread: its local chat when one links it (kv pxr:),
     * else the thread itself. Typing states are kept under this id, the one the chat screen and the chat list use.
     * @param px the provider thread id
     * @return the chat id
     */
    long chatOf(long px) {
        String own = gv("pxr:" + px);
        if (own.isEmpty()) return px;
        try {
            return Long.parseLong(own);
        } catch (NumberFormatException e) {
            return px;
        }
    }

    /**
     * Messages (fork): the provider threads a chat shows (see {@link #mapped}).
     * @param th the thread id
     * @return the provider thread ids, or just {@code th} when it isn't local
     */
    java.util.ArrayList<Long> shown(long th) {
        return mapped(th);
    }

    /**
     * Lists the provider threads that link to a local thread.
     * @param th the thread id
     * @return the provider thread ids, or just {@code th} when it isn't local
     */
    private java.util.ArrayList<Long> mapped(long th) {
        java.util.ArrayList<Long> ids = new java.util.ArrayList<>();
        if (!loc(th)) { ids.add(th); return ids; }
        try (Cursor c = getReadableDatabase().rawQuery("SELECT k FROM kv WHERE k>='pxr:' AND k<'pxr;' AND v=?",new String[]{Long.toString(th)})) {
            while (c.moveToNext()) ids.add(Long.parseLong(c.getString(0).substring(4)));
        }
        return ids;
    }

    /**
     * Stores one local MLS message once, and refuses a second row with the same id but other
     * content. An inbound row starts unread and an outbound row starts read.
     * @param t4     the local thread id
     * @param ln     the line msisdn
     * @param mid    the MLS message id
     * @param sender the sender address, empty for this line
     * @param body   the text body
     * @param out    true for an outbound row
     * @throws IllegalArgumentException when the message id is empty
     * @throws IllegalStateException    when the id names a stored row with other content
     */
    void mrow(long t4, String ln, String mid, String sender, String body, boolean out) {
        String line = Cid.nz(ln);
        String id = Cid.nz(mid);
        String from = Cid.nz(sender);
        String text = Cid.nz(body);
        if (id.isEmpty()) {
            throw new IllegalArgumentException("message id is empty");
        }
        SQLiteDatabase d4 = getWritableDatabase();
        d4.beginTransaction();
        try {
            Cursor c4 = d4.query("local_msg", new String[]{"sender", "body", "outgoing"},
                    "tid=? AND line=? AND mid=?", new String[]{Long.toString(t4), line, id},
                    null, null, null);
            try {
                if (c4.moveToFirst()) {
                    if (!from.equals(c4.getString(0)) || !text.equals(c4.getString(1))
                            || (out ? 1 : 0) != c4.getInt(2)) {
                        throw new IllegalStateException("message id conflicts with stored content");
                    }
                } else {
                    ContentValues cv = new ContentValues();
                    cv.put("tid", Long.valueOf(t4));
                    cv.put("line", line);
                    cv.put("mid", id);
                    cv.put("sender", from);
                    cv.put("body", text);
                    cv.put("outgoing", Integer.valueOf(out ? 1 : 0));
                    cv.put("ts", Long.valueOf(System.currentTimeMillis()));
                    cv.put("rd", Integer.valueOf(out ? 1 : 0));
                    d4.insertOrThrow("local_msg", null, cv);
                }
            } finally {
                c4.close();
            }
            d4.setTransactionSuccessful();
        } finally {
            d4.endTransaction();
        }
        fire();
    }

    /**
     * Sets the one listener that hears each change of the shown history.
     * It runs on the thread that made the change, after a local row lands, a provider row
     * lands, a receipt lands, a reaction changes, the read state changes or a row goes.
     * @param r the listener, or null to clear it
     */
    static void watch(Runnable r) {
        WT = r;
    }

    /** Runs the listener that watch set, when one is set. */
    static void fire() {
        Runnable r = WT;
        if (r != null) r.run();
    }

    /**
     * Finds the local thread for an address.
     * @param ad the address
     * @return the local thread id, or 0 when there's none
     */
    long lfind(String ad) {
        Cursor c4 = getReadableDatabase().query("kv", new String[]{"k", "v"},
                "k like ?", new String[]{"ad:%"}, null, null, null);
        try {
            while (c4.moveToNext()) {
                String k4 = c4.getString(0);
                if (k4.startsWith("ad:") && ad.equals(c4.getString(1))) {
                    long t4 = Long.parseLong(k4.substring(3));
                    if (loc(t4)) {
                        return t4;
                    }
                }
            }
        } finally {
            c4.close();
        }
        return 0L;
    }

    /**
     * Checks whether a thread is local.
     * @param t4 the thread id
     * @return true when it's a local (MLS) thread
     */
    boolean loc(long t4) {
        return "1".equals(gv("lc:" + t4));
    }

    /**
     * Reads the recipient addresses of a thread.
     * @param t4 the local or provider thread id
     * @return the addresses, or an empty array when they're unknown
     */
    String[] rec(long t4) {
        if (loc(t4)) { String s = gv("pr:" + t4); return s.isEmpty() ? new String[0] : s.split(","); }
        try (Cursor c = cx.getContentResolver().query(CV,new String[]{"recipient_ids"},"_id=?",new String[]{Long.toString(t4)},null)) {
            if (c == null || !c.moveToFirst() || c.isNull(0) || c.getString(0).trim().isEmpty()) return new String[0];
            String[] pe = c.getString(0).trim().split("\\s+");
            for (int n=0; n<pe.length; n++) {
                pe[n] = rcp(pe[n]);
                if (pe[n].isEmpty()) return new String[0];
            }
            return pe;
        }
    }

    /**
     * Messages (fork): the other people in a chat right now. A group made on this phone keeps the numbers it was made
     * with (pr:), so once it's an RCS group its member list counts, which follows who was added and removed.
     * @param thread the thread id
     * @return their numbers, as {@link #rec} gives them for every other chat
     */
    String[] currentPeople(long thread) {
        String group = loc(thread) ? rgid(thread) : "";
        return group.isEmpty() || gmem(group).length == 0 ? rec(thread) : gfb(thread, new String[0]);
    }

    /**
     * Reads a roster for display without changing the send recipient path.
     * @param t4 the local or provider thread id
     * @return resolved display addresses, or an empty array when unknown
     */
    String[] drec(long t4) {
        String[] pe;
        if (loc(t4)) {
            pe = currentPeople(t4);
        } else {
            try (Cursor c4 = cx.getContentResolver().query(CV,
                    new String[]{"recipient_ids"}, "_id=?", new String[]{Long.toString(t4)}, null)) {
                pe = c4 == null || !c4.moveToFirst() || c4.isNull(0)
                        ? new String[0] : rset(c4.getString(0));
            } catch (SecurityException ex) {
                RcsClient.p("member list unavailable: " + ex);
                return new String[0];
            }
        }
        String[] hm = dfil(pe, rgid(t4));
        return hm.length == 0 ? gfb(t4, pe) : hm;
    }

    /**
     * Gets the avatar color of a number, picking a random one at first contact.
     * @param n  the number
     * @param nm the display name, for numbers known before colors existed
     * @return the fill color
     * @throws IllegalStateException when the canonical address table doesn't open
     */
    int colr(String n, String nm) {
        String k4 = "co:" + ckey(n);
        String v4;
        synchronized (CLK) {
            v4 = gv(k4);
            if (v4.isEmpty() && gv("co_seed").isEmpty()) {
                cseed();
                v4 = gv(k4);
            }
            if (v4.isEmpty()) {
                v4 = Integer.toString(RND.nextInt(PAL.length));
                sv(k4, v4);
            }
        }
        return v4.equals("x") ? Chat.fill(nm) : PAL[Integer.parseInt(v4)];
    }

    /**
     * Saves the color choice of a person.
     * @param n  the person's number
     * @param ix the slot in {@code PAL}
     */
    void colr(String n, int ix) {
        synchronized (CLK) {
            sv("co:" + ckey(n), Integer.toString(ix));
        }
    }

    /**
     * Seeds the known number colors from the canonical addresses, once per app data.
     * @throws IllegalStateException when the canonical address table doesn't open
     */
    void seed() {
        synchronized (CLK) {
            if (gv("co_seed").isEmpty()) cseed();
        }
    }

    /**
     * Marks every number already on the phone as known, so it keeps its old color.
     * @throws IllegalStateException when the canonical address table doesn't open
     */
    private void cseed() {
        Cursor c4 = cx.getContentResolver().query(Uri.parse("content://mms-sms/canonical-addresses"),
                new String[]{"address"}, null, null, null);
        if (c4 == null) throw new IllegalStateException("error reading canonical addresses: no cursor");
        SQLiteDatabase d4 = getWritableDatabase();
        d4.beginTransaction();
        try {
            int ac = c4.getColumnIndexOrThrow("address");
            while (c4.moveToNext()) {
                String a4 = c4.getString(ac);
                if (a4 == null || a4.isEmpty()) continue;
                ContentValues cv = new ContentValues();
                cv.put("k", "co:" + ckey(a4));
                cv.put("v", "x");
                d4.insertWithOnConflict("kv", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            }
            ContentValues cv = new ContentValues();
            cv.put("k", "co_seed");
            cv.put("v", "1");
            d4.replaceOrThrow("kv", null, cv);
            d4.setTransactionSuccessful();
        } finally {
            d4.endTransaction();
            c4.close();
        }
    }

    /**
     * Builds the color key of an address: E.164 for phone numbers, lower case for anything else.
     * @param n the address
     * @return the key
     */
    static String ckey(String n) {
        if (!n.matches("\\+?[0-9()\\- .]{3,}")) return n.toLowerCase(java.util.Locale.ROOT);
        String e = android.telephony.PhoneNumberUtils.formatNumberToE164(n, java.util.Locale.getDefault().getCountry());
        return e == null ? android.telephony.PhoneNumberUtils.normalizeNumber(n) : e;
    }

    /**
     * Counts the group chats a number is in.
     * @param e the number in E.164
     * @return   the group count
     */
    int gwith(String e) {
        try (Cursor c4 = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM kv WHERE k LIKE 'gm:%' AND (',' || v || ',') LIKE ?", new String[]{"%," + e + ",%"})) {
            return c4.moveToFirst() ? c4.getInt(0) : 0;
        }
    }

    /**
     * Tells if any line has an MLS group with a number.
     * @param e the number in E.164
     * @return   true when a stored MLS group id exists for the number
     */
    boolean mlsw(String e) {
        try (Cursor c4 = getReadableDatabase().rawQuery("SELECT 1 FROM kv WHERE k LIKE 'mg:%' AND substr(k, length(k) - length(?) + 1) = ? AND v <> '' LIMIT 1", new String[]{e, e})) {
            return c4.moveToFirst();
        }
    }

    /**
     * Reads the stored members of a group.
     * @param gi the group id
     * @return the members in E.164, empty when none are stored
     */
    String[] gmem(String gi) {
        String s4 = gv("gm:" + gi);
        return s4.isEmpty() ? new String[0] : s4.split(",");
    }

    /**
     * Merges members into the stored member list of a group and redraws on a change.
     * @param gi the group id
     * @param rp true to replace the stored list, false to add to it
     * @param ns the numbers to store (non-E.164 ones get skipped)
     */
    void gadd(String gi, boolean rp, String... ns) {
        synchronized (GML) {
            java.util.LinkedHashSet<String> st = new java.util.LinkedHashSet<>();
            if (!rp) Collections.addAll(st, gmem(gi));
            for (String n4 : ns) if (n4.matches("\\+[1-9][0-9]{1,14}")) st.add(n4);
            String v4 = String.join(",", st);
            if (v4.equals(gv("gm:" + gi))) return;
            sv("gm:" + gi, v4);
        }
        fire();
    }

    /**
     * Gets the members of a group thread from the member store, minus the lines on this phone.
     * @param t4  the thread id
     * @param raw the thread recipients, which hold the group id
     * @return the other members, empty when the store has none
     */
    private String[] gfb(long t4, String[] raw) {
        String gi = rgid(t4);
        for (String p4 : raw) if (p4.matches("[0-9a-f]{32}")) gi = p4;
        if (gi.isEmpty()) return new String[0];
        java.util.Map<String, ?> kv = cx.getSharedPreferences(Cid.PRF, 0).getAll();
        HashSet<String> own = new HashSet<>();
        Object me = kv.get("msis:" + sbi(t4));
        if (me != null) own.add((String) me);
        else for (java.util.Map.Entry<String, ?> e4 : kv.entrySet()) if (e4.getKey().startsWith("msis:")) own.add((String) e4.getValue());
        ArrayList<String> out = new ArrayList<>();
        for (String n4 : gmem(gi)) if (!own.contains(n4)) out.add(n4);
        return out.toArray(new String[0]);
    }

    /**
     * Removes service addresses from a roster used for titles and details.
     * @param pe the resolved recipient addresses
     * @param id the stored service group id
     * @return the human recipient addresses
     */
    private String[] dfil(String[] pe, String id) {
        ArrayList<String> out = new ArrayList<>();
        for (String p4 : pe) {
            if (!p4.equals(id) && !dskip(p4)) out.add(p4);
        }
        return out.toArray(new String[out.size()]);
    }

    /**
     * Messages (fork): the placeholder address Android's SMS backup gives messages that have no sender.
     * It is a fixed string, the same in every language.
     */
    static final String UNKNOWN_SENDER = "\u02BCUNKNOWN_SENDER!\u02BC";

    /**
     * Messages (fork): checks for Android's "no sender" placeholder address.
     * @param address the address
     * @return true for the placeholder
     */
    static boolean isUnknownSender(String address) {
        return UNKNOWN_SENDER.equals(address);
    }

    /**
     * Checks for a known service address format.
     * @param ad the resolved address
     * @return true for a service id or prekey manager address
     */
    private boolean dskip(String ad) {
        return "prekey_manager".equalsIgnoreCase(ad)
                || ad.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                || ad.matches("[0-9a-f]{32}");
    }

    /**
     * Resolves each provider recipient id into a display address.
     * @param ids the provider's whitespace-separated recipient ids
     * @return resolved display addresses, or an empty array when any address is unknown
     */
    private String[] rset(String ids) {
        if (ids == null || ids.trim().isEmpty()) return new String[0];
        String[] ids4 = ids.trim().split("\\s+");
        String[] pe = new String[ids4.length];
        for (int n4 = 0; n4 < ids4.length; n4++) {
            pe[n4] = rcp(ids4[n4]);
            if (pe[n4].isEmpty()) return new String[0];
        }
        return pe;
    }

    /**
     * Builds a human title from the conversation's full recipient set.
     * @param t4 the local or provider thread id
     * @return the recipient addresses or a neutral title when the roster is unknown
     */
    String dname(long t4) {
        return dname(t4, drec(t4), kvs(java.util.Arrays.asList("nm:" + t4, "rg:" + t4, "lc:" + t4,
                "gp:" + t4, "pr:" + t4)));
    }

    /**
     * Stores the group id of a thread.
     * @param t4 the thread id
     * @param id the group id
     */
    void rgid(long t4, String id) {
        sv("rg:" + t4, id);
    }

    /**
     * Reads the group id of a thread.
     * @param t4 the thread id
     * @return the group id, or an empty string
     */
    String rgid(long t4) {
        return gv("rg:" + t4);
    }

    /**
     * Stores the draft of a thread.
     * @param t4 the thread id
     * @param tx the draft text
     * @param ur the attachment uri, or null
     */
    void draft(long t4, String tx, String ur) {
        sv("dr:" + t4, android.util.Base64.encodeToString(
                tx.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP));
        sv("du:" + t4, Cid.nz(ur));
    }

    /**
     * Reads the draft of a thread.
     * @param t4 the thread id
     * @return the draft text and the attachment uri (null when there's none)
     */
    String[] draft(long t4) {
        return dcode(gv("dr:" + t4), gv("du:" + t4));
    }

    /**
     * Decodes a stored draft.
     * @param s4 the dr: value, empty when none
     * @param ur the du: value, empty when none
     * @return the draft text and the attachment uri (null when there's none)
     */
    private static String[] dcode(String s4, String ur) {
        String tx = s4.isEmpty() ? "" : new String(Base64.decode(s4, Base64.NO_WRAP),
                java.nio.charset.StandardCharsets.UTF_8);
        return new String[]{tx, ur.isEmpty() ? null : ur};
    }

    /**
     * Finds the system thread id for an address, creating the thread when it is absent.
     * @param ad the peer address
     * @param gp 1 for a group thread, 0 for one to one
     * @return the system thread id
     */
    long tid(String ad, int gp) {
        if (gp != 0) {
            try (Cursor c4 = getReadableDatabase().rawQuery("SELECT k FROM kv WHERE k LIKE 'rg:%' AND v=?", new String[]{ad})) {
                while (c4.moveToNext()) {
                    long r4 = Long.parseLong(c4.getString(0).substring(3));
                    if (!loc(r4)) return r4;
                }
            }
        }
        long t4 = Telephony.Threads.getOrCreateThreadId(this.cx, ad);
        sv("ad:" + t4, ad);
        if (gp != 0) {
            sv("gp:" + t4, "1");
        }
        return t4;
    }

    /**
     * Reads the peer address of a thread.
     * It prefers the address this client stored, then falls back to the canonical address
     * table, which covers a thread another messaging app created.
     * @param t4 the system thread id
     * @return the address, or an empty string when the thread holds none
     */
    String addr(long t4) {
        String s4 = gv("ad:" + t4);
        if (loc(t4)) {
            return s4;
        }
        if (!s4.isEmpty()) {
            return s4;
        }
        Cursor c4 = this.cx.getContentResolver().query(CV,
                new String[]{"recipient_ids"}, "_id=?",
                new String[]{Long.toString(t4)}, null);
        if (c4 == null) {
            return "";
        }
        try {
            if (!c4.moveToFirst()) {
                return "";
            }
            return rcp(c4.getString(0));
        } finally {
            c4.close();
        }
    }

    /**
     * Turns a recipient id list into the first real address.
     * @param id the space separated recipient id list from the conversations table
     * @return the address, or an empty string when the lookup finds none
     */
    String rcp(String id) {
        if (id == null || id.trim().isEmpty()) {
            return "";
        }
        String f4 = id.trim().split("\\s+")[0];
        Cursor c4 = this.cx.getContentResolver().query(
                Uri.withAppendedPath(CA, f4), new String[]{"address"}, null, null, null);
        if (c4 == null) {
            return "";
        }
        try {
            return c4.moveToFirst() ? Cid.nz(c4.getString(0)) : "";
        } finally {
            c4.close();
        }
    }
    /**
     * Reads the subscription that carries one thread.
     * A thread with no stored line answers -1, and the caller then falls back to the chosen line.
     * @param t4 the system thread id
     * @return the subscription id, or -1 when the thread carries no line yet
     */
    int sbi(long t4) {
        int sb = gi("sb:" + t4, -1), nw = Tel.swap(cx, sb);
        if (nw != sb) ssb(t4, nw);
        return nw;
    }

    /**
     * Binds one thread to one subscription.
     * Every later send, receipt and provider row of that thread rides that line.
     * @param t4 the system thread id
     * @param s4 the subscription id to bind
     */
    void ssb(long t4, int s4) {
        sv("sb:" + t4, Integer.toString(s4));
    }


    /**
     * Reads the transport mode of one thread.
     * @param t4 the system thread id
     * @return one of AUTO, SMSMMS, RCS or E2EE
     */
    int mode(long t4) {
        return gi("md:" + t4, loc(t4) ? E2EE : AUTO);
    }

    /**
     * Writes the transport mode of one thread.
     * @param t4 the system thread id
     * @param v4 one of AUTO, SMSMMS, RCS or E2EE
     */
    void smod(long t4, int v4) {
        sv("md:" + t4, Integer.toString(v4));
    }

    /**
     * Reads the forced encryption pathway of one thread.
     * @param t4 the system thread id
     * @return one of PNONE, PMLS or PETF
     */
    int fp(long t4) {
        int d4 = loc(t4) ? PMLS : PNONE;
        return fpon(cx) ? gi("fp:" + t4, d4) : d4;
    }

    /**
     * Checks whether the Encryption pathway option shows (Advanced options switch).
     * @param c4 any context
     * @return true when the stored pathway counts
     */
    static boolean fpon(Context c4) {
        return c4.getSharedPreferences(Cid.PRF, 0).getBoolean("fpshow", false);
    }

    /**
     * Writes the forced encryption pathway of one thread.
     * @param t4 the system thread id
     * @param v4 one of PNONE, PMLS or PETF
     */
    void sfp(long t4, int v4) {
        sv("fp:" + t4, Integer.toString(v4));
    }

    /**
     * Reads whether a thread is a group thread.
     * @param t4 the system thread id
     * @return true for a group thread
     */
    boolean grp(long t4) {
        return loc(t4) ? rec(t4).length > 1 : "1".equals(gv("gp:" + t4));
    }

    /**
     * Lists conversations and resolved human members by the latest message time.
     * @return a cursor of _id, ad, md, ts, unread, dr, gp, draft, pv, error, members (empty
     *         when unknown), uc (the count of unread inbound rows), and nm (the nickname, empty when none)
     * @throws SecurityException when the provider denies a roster or history read
     */
    Cursor thrs() {
        ArrayList<Object[]> rows = new ArrayList<>();
        java.util.HashMap<Long, Object[]> lm = new java.util.HashMap<>();
        java.util.HashMap<Long, Object[]> pm = new java.util.HashMap<>();
        java.util.HashMap<Long, Object[]> tm = new java.util.HashMap<>();
        java.util.HashMap<String, String> kv = new java.util.HashMap<>();
        for (String pf : new String[]{"nm:", "md:", "gp:", "rg:", "dr:", "du:", "pxr:", "pr:", "rdf:"}) kv.putAll(kvm(pf));
        java.util.Map<String, String> lc = kvm("lc:");
        kv.putAll(lc);
        for (String k4 : lc.keySet()) {
            long t4 = Long.parseLong(k4.substring(3));
            String pr = Cid.nz(kv.get("pr:" + t4));
            String[] rw = pr.isEmpty() ? new String[0] : pr.split(",");
            String[] pe = dfil(Cid.nz(kv.get("rg:" + t4)).isEmpty() ? rw : currentPeople(t4), Cid.nz(kv.get("rg:" + t4))); // Messages (fork)
            if (pe.length == 0) pe = gfb(t4, rw);
            String[] ds = dcode(Cid.nz(kv.get("dr:" + t4)), Cid.nz(kv.get("du:" + t4)));
            String pv = !ds[0].isEmpty() ? ds[0] : ds[1] != null ? "Attachment" : "";
            Integer gp = pe.length > 1 || rw.length > 1 || "1".equals(kv.get("gp:" + t4))
                    ? Integer.valueOf(1) : pe.length == 1 ? Integer.valueOf(0) : null;
            Object[] row = new Object[]{Long.valueOf(t4), dname(t4, pe, kv), Integer.valueOf(kmod(kv, t4)),
                    Long.valueOf(0L), null, null, gp, Integer.valueOf(pv.isEmpty() ? 0 : 1),
                    pv, null, Boolean.valueOf(!pv.isEmpty()), Long.valueOf(0L), Cid.nz(kv.get("nm:" + t4)),
                    String.join("\u001f", pe), Integer.valueOf(0)};
            rows.add(row);
            lm.put(Long.valueOf(t4), row);
        }
        for (java.util.Map.Entry<String, String> en : kv.entrySet()) {
            if (!en.getKey().startsWith("pxr:")) continue;
            if (en.getValue().isEmpty()) continue;
            Object[] row = lm.get(Long.valueOf(Long.parseLong(en.getValue())));
            if (row != null) pm.put(Long.valueOf(Long.parseLong(en.getKey().substring(4))), row);
        }
        Cursor z4 = getReadableDatabase().rawQuery(
                "SELECT tid, body, outgoing, ts FROM local_msg AS m WHERE m.rowid=("
                        + "SELECT rowid FROM local_msg WHERE tid=m.tid "
                        + "ORDER BY ts DESC, rowid DESC LIMIT 1)", null);
        try {
            while (z4.moveToNext()) {
                Object[] row = lm.get(Long.valueOf(z4.getLong(0)));
                if (row == null || ((Long) row[11]).longValue() >= z4.getLong(3)) continue;
                row[11] = Long.valueOf(z4.getLong(3));
                row[5] = Integer.valueOf(z4.getInt(2) == 0 ? 0 : 1);
                if (!((Boolean) row[10]).booleanValue()) row[8] = Cid.nz(z4.getString(1));
            }
        } finally {
            z4.close();
        }
        Cursor u4 = getReadableDatabase().rawQuery(
                "SELECT tid, COUNT(*) FROM local_msg WHERE rd=0 AND outgoing=0 GROUP BY tid", null);
        try {
            while (u4.moveToNext()) {
                Object[] row = lm.get(Long.valueOf(u4.getLong(0)));
                if (row != null) row[14] = Integer.valueOf(u4.getInt(1));
            }
        } finally {
            u4.close();
        }
        String err = null;
        Cursor c4;
        try {
            c4 = this.cx.getContentResolver().query(CV,
                    new String[]{"_id", "recipient_ids", "date", "read", "snippet",
                            "has_attachment", "message_count"}, null, null, "date DESC");
        } catch (SecurityException e4) {
            err = e4.toString();
            c4 = null;
        }
        if (c4 != null) {
            try {
                java.util.Map<String, String> ca = c4.getCount() == 0 ? new java.util.HashMap<>() : cmap();
                while (c4.moveToNext()) {
                    long t4 = c4.getLong(0);
                    Object[] row = pm.get(Long.valueOf(t4));
                    if (row == null) {
                        if (!Cid.nz(kv.get("pxr:" + t4)).isEmpty()) continue;
                        String[] rw = rset(c4.getString(1), ca);
                        // Messages (fork): Android's SMS backup makes an empty chat with a placeholder address
                        // on every backup run; it holds no messages, so it stays out of the list
                        if (rw.length == 1 && isUnknownSender(rw[0]) && c4.getInt(6) == 0) continue;
                        String[] pe = dfil(rw, Cid.nz(kv.get("rg:" + t4)));
                        boolean fb = pe.length == 0;
                        if (fb) pe = gfb(t4, rw);
                        Integer gp = pe.length > 1 || fb && pe.length > 0 || "1".equals(kv.get("gp:" + t4))
                                ? Integer.valueOf(1) : pe.length == 1 ? Integer.valueOf(0) : null;
                        String[] ds = dcode(Cid.nz(kv.get("dr:" + t4)), Cid.nz(kv.get("du:" + t4)));
                        String pv = !ds[0].isEmpty() ? ds[0] : ds[1] != null ? "Attachment" : "";
                        row = new Object[]{Long.valueOf(t4), dname(t4, pe, kv),
                                Integer.valueOf(kmod(kv, t4)), Long.valueOf(0L), null, null, gp,
                                Integer.valueOf(pv.isEmpty() ? 0 : 1), pv, null,
                                Boolean.valueOf(!pv.isEmpty()), Long.valueOf(0L), Cid.nz(kv.get("nm:" + t4)),
                                String.join("\u001f", pe), Integer.valueOf(0)};
                        rows.add(row);
                    }
                    tm.put(Long.valueOf(t4), row);
                    long ts = c4.isNull(2) ? 0L : c4.getLong(2);
                    if (ts >= ((Long) row[11]).longValue()) {
                        if (ts > ((Long) row[11]).longValue()) row[11] = Long.valueOf(ts);
                        row[5] = null;
                        row[4] = c4.isNull(3) ? null
                                : Integer.valueOf(c4.getInt(3) == 0
                                        && RcsClient.pl(Cid.nz(kv.get("rdf:" + t4)), 0L) < ts ? 1 : 0);
                        if (!((Boolean) row[10]).booleanValue()) {
                            row[8] = Cid.nz(c4.getString(4));
                            if (row[8].toString().isEmpty() && !c4.isNull(5)
                                    && c4.getInt(5) != 0) row[8] = "Attachment";
                        }
                    } else {
                        row[4] = null;
                    }
                    row[3] = row[11];
                }
            } catch (SecurityException e4) {
                err = e4.toString();
            } finally {
                c4.close();
            }
        }
        if (err == null && !tm.isEmpty()) {
            try {
                mdir(tm);
                munr(tm);
            } catch (SecurityException e4) {
                err = e4.toString();
            }
        }
        for (Object[] row : rows) {
            row[9] = err;
            row[3] = row[11];
        }
        Collections.sort(rows, new Comparator<Object[]>() {
            /**
             * Orders conversation rows by timestamp, newest first.
             * @param a4 the first row
             * @param b4 the second row
             * @return a negative / zero / positive value, as {@code Comparator} says
             */
            @Override
            public int compare(Object[] a4, Object[] b4) {
                return Long.compare(((Long) b4[3]).longValue(), ((Long) a4[3]).longValue());
            }
        });
        MatrixCursor m4 = new MatrixCursor(new String[]{"_id", "ad", "md", "ts", "unread",
                "dr", "gp", "draft", "pv", "error", "members", "uc", "nm"});
        for (Object[] row : rows) m4.addRow(new Object[]{row[0], row[1], row[2], row[3], row[4],
                row[5], row[6], row[7], row[8], row[9], row[13], row[14], row[12]});
        Bundle b4 = new Bundle();
        if (err != null) b4.putString("error", err);
        m4.setExtras(b4);
        return m4;
    }

    /**
     * Reads the transport mode of a thread from a key value snapshot.
     * @param kv the snapshot, with the md: and lc: rows
     * @param t4 the thread id
     * @return one of AUTO, SMSMMS, RCS or E2EE
     */
    private static int kmod(java.util.Map<String, String> kv, long t4) {
        return pint(kv.get("md:" + t4), "1".equals(kv.get("lc:" + t4)) ? E2EE : AUTO, "md:" + t4);
    }

    /**
     * Reads the whole canonical address table.
     * @return each address id and its address
     * @throws SecurityException when the provider denies the read
     */
    private java.util.Map<String, String> cmap() {
        java.util.HashMap<String, String> m4 = new java.util.HashMap<>();
        Cursor c4 = cx.getContentResolver().query(Uri.parse("content://mms-sms/canonical-addresses"),
                new String[]{"_id", "address"}, null, null, null);
        if (c4 == null) return m4;
        try {
            int ic = c4.getColumnIndexOrThrow("_id"), ac = c4.getColumnIndexOrThrow("address");
            while (c4.moveToNext()) m4.put(Long.toString(c4.getLong(ic)), Cid.nz(c4.getString(ac)));
        } finally {
            c4.close();
        }
        return m4;
    }

    /**
     * Resolves each provider recipient id into a display address from a canonical address map.
     * @param ids the provider's whitespace-separated recipient ids
     * @param ca  the map that {@code cmap} read
     * @return resolved display addresses, or an empty array when any address is unknown
     */
    private static String[] rset(String ids, java.util.Map<String, String> ca) {
        if (ids == null || ids.trim().isEmpty()) return new String[0];
        String[] ids4 = ids.trim().split("\\s+");
        String[] pe = new String[ids4.length];
        for (int n4 = 0; n4 < ids4.length; n4++) {
            pe[n4] = Cid.nz(ca.get(ids4[n4]));
            if (pe[n4].isEmpty()) return new String[0];
        }
        return pe;
    }

    /**
     * Reads the latest direction per thread in a provider query.
     * When the latest row is a multimedia row with a text part, that text becomes the preview,
     * because the provider snippet of a multimedia row is empty. An MMS that isn't downloaded yet shows its download state.
     * @param map provider thread ids and their merged display rows
     * @throws SecurityException when the provider denies the read
     */
    private void mdir(java.util.HashMap<Long, Object[]> map) {
        java.util.HashMap<Long, Object[]> mm = new java.util.HashMap<>();
        Cursor c4 = cx.getContentResolver().query(Uri.parse("content://mms-sms/conversations"),
                new String[]{"thread_id", "date", "msg_box", "type", "_id", "m_type", "st"}, null, null, null);
        if (c4 == null) return;
        try {
            while (c4.moveToNext()) {
                Object[] row = map.get(Long.valueOf(c4.getLong(0)));
                if (row == null) continue;
                boolean ms = !c4.isNull(2);
                long ts = ms ? c4.getLong(1) * 1000L : c4.getLong(1);
                if (ts + (ms ? 1000L : 0L) < ((Long) row[11]).longValue()) continue;
                int ty = ms ? c4.getInt(2) : c4.getInt(3);
                row[5] = ms ? ty == Telephony.Mms.MESSAGE_BOX_INBOX ? Integer.valueOf(0)
                        : ty == Telephony.Mms.MESSAGE_BOX_SENT || ty == Telephony.Mms.MESSAGE_BOX_OUTBOX
                        || ty == Telephony.Mms.MESSAGE_BOX_FAILED ? Integer.valueOf(1) : null
                        : ty == Telephony.Sms.MESSAGE_TYPE_INBOX ? Integer.valueOf(0)
                        : ty == Telephony.Sms.MESSAGE_TYPE_SENT || ty == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                        || ty == Telephony.Sms.MESSAGE_TYPE_FAILED || ty == Telephony.Sms.MESSAGE_TYPE_QUEUED
                        ? Integer.valueOf(1) : null;
                if (ms && !((Boolean) row[10]).booleanValue()) {
                    if (c4.getInt(5) == Mms.NTF) {
                        row[8] = ntl(c4.getInt(6));
                        RcsClient.p("thread " + c4.getLong(0) + " preview: MMS row " + c4.getLong(4) + " " + row[8]);
                    } else {
                        mm.put(Long.valueOf(c4.getLong(4)), row);
                    }
                }
            }
        } finally {
            c4.close();
        }
        java.util.Map<Long, String> tx = mtxs(mm.keySet());
        for (java.util.Map.Entry<Long, Object[]> en : mm.entrySet()) {
            String s4 = Cid.nz(tx.get(en.getKey()));
            if (!s4.isEmpty()) en.getValue()[8] = s4;
        }
    }

    /**
     * Reads the text bodies of a set of multimedia messages from their part rows.
     * @param ids the provider row ids of the messages
     * @return each id and the joined text of its text parts, w/o the ids that hold no text
     * @throws SecurityException when the provider denies the read
     */
    java.util.Map<Long, String> mtxs(java.util.Collection<Long> ids) {
        java.util.HashMap<Long, String> m4 = new java.util.HashMap<>();
        mpq(ids, c4 -> {
            if ("text/plain".equals(c4.getString(2))) m4.merge(Long.valueOf(c4.getLong(1)), Cid.nz(c4.getString(3)), String::concat);
        });
        return m4;
    }

    /**
     * Reads the part rows of a set of multimedia messages, in part order.
     * @param ids the provider row ids of the messages
     * @param rd  gets each row, w/ the columns _id, mid, ct, and text
     * @throws SecurityException when the provider denies the read
     */
    private void mpq(java.util.Collection<Long> ids, java.util.function.Consumer<Cursor> rd) {
        ArrayList<Long> ls = new ArrayList<>(ids);
        for (int of = 0; of < ls.size(); of += 400) {
            java.util.List<Long> pt = ls.subList(of, Math.min(ls.size(), of + 400));
            StringBuilder sb = new StringBuilder("mid IN (");
            String[] args = new String[pt.size()];
            for (int n4 = 0; n4 < args.length; n4++) {
                sb.append(n4 == 0 ? "?" : ",?");
                args[n4] = Long.toString(pt.get(n4));
            }
            sb.append(')');
            Cursor c4 = cx.getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"_id", "mid", "ct", "text"}, sb.toString(), args, null);
            if (c4 == null) continue;
            try {
                while (c4.moveToNext()) rd.accept(c4);
            } finally {
                c4.close();
            }
        }
    }

    /**
     * Adds the unread inbound provider rows of each thread to the uc slot of its row.
     * A local thread can map to more than one provider thread, so the counts add up.
     * @param map provider thread ids and their merged display rows
     * @throws SecurityException when the provider denies the read
     */
    private void munr(java.util.HashMap<Long, Object[]> map) {
        Cursor s4 = cx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                new String[]{"thread_id"}, "read=0 AND type=?",
                new String[]{Integer.toString(Telephony.Sms.MESSAGE_TYPE_INBOX)}, null);
        Cursor m4 = cx.getContentResolver().query(MM,
                new String[]{"thread_id"}, "read=0 AND msg_box=?",
                new String[]{Integer.toString(Telephony.Mms.MESSAGE_BOX_INBOX)}, null);
        for (Cursor c4 : new Cursor[]{s4, m4}) {
            if (c4 == null) continue;
            try {
                while (c4.moveToNext()) {
                    Object[] row = map.get(Long.valueOf(c4.getLong(0)));
                    if (row != null) row[14] = Integer.valueOf((Integer) row[14] + 1);
                }
            } finally {
                c4.close();
            }
        }
    }

    /**
     * Builds a display title without exposing a service route as a recipient.
     * @param t4 the thread id
     * @param pe the resolved recipient addresses
     * @param kv the thread's key value rows (nm:, rg:, lc:, gp:, and pr:)
     * @return the nickname, full roster, or an honest unnamed title
     */
    private String dname(long t4, String[] pe, java.util.Map<String, String> kv) {
        String nm = Cid.nz(kv.get("nm:" + t4));
        if (!nm.isEmpty()) return nm;
        pe = dfil(pe, Cid.nz(kv.get("rg:" + t4)));
        if (pe.length == 0) {
            return !"1".equals(kv.get("lc:" + t4)) || "1".equals(kv.get("gp:" + t4))
                    || Cid.nz(kv.get("pr:" + t4)).split(",").length > 1 ? GCHAT : "Unnamed conversation";
        }
        return String.join(", ", pe);
    }

    /**
     * Reads a page of messages from a thread, oldest first.
     * The provider carries no transport, status or attachment column, so each row reads
     * those back from the key value store under the provider row id.
     * @param t4 the system thread id
     * @param lo the oldest bound as {@code {ts, src, id}} (inclusive), or null for none
     * @param hi the newest bound as {@code {ts, src, id}} (inclusive), or null for none
     * @param n  the most rows to read
     * @param nw true to keep the newest {@code n} rows in range, false to keep the oldest
     * @return a cursor of _id, dr, bd, ts, xp, st, ur, rc, wi, sender, rk, rp, rx, rd and ex,
     *         which the caller closes. st is one of the S values. rk is the row key. rp is the
     *         row key of the reply target or null. rx is the row key that an SMS reaction text
     *         row reacts to, or null. rd is 0 for an unread inbound row and 1 otherwise. ex is 1
     *         for a reply target outside the page, after the page rows
     * @throws SecurityException when the provider denies the read
     */
    Cursor msgs(long t4, long[] lo, long[] hi, int n, boolean nw) {
        ArrayList<Object[]> pr = new ArrayList<>();
        String od = nw ? " DESC" : " ASC";
        String lm = n == Integer.MAX_VALUE ? null : Integer.toString(n);
        for (long px : mapped(t4)) {
            msq(pr, "thread_id=" + px + kb("date", "_id", 0, lo, true) + kb("date", "_id", 0, hi, false),
                    "date" + od + ", _id" + od, lm);
            mmq(pr, "thread_id=" + px + kb("date*1000", "_id", 1, lo, true) + kb("date*1000", "_id", 1, hi, false),
                    "date" + od + ", _id" + od, lm);
        }
        lmq(pr, "tid=" + t4 + kb("ts", "rowid", 2, lo, true) + kb("ts", "rowid", 2, hi, false),
                "ts" + od + ", rowid" + od, lm);
        pr.sort(Db::mcmp);
        java.util.List<Object[]> pg = pr.size() <= n ? pr : nw ? pr.subList(pr.size() - n, pr.size()) : pr.subList(0, n);
        MatrixCursor m4 = new MatrixCursor(
                new String[]{"_id", "dr", "bd", "ts", "xp", "st", "ur", "rc", "wi",
                        "sender", "rk", "rp", "rx", "rd", "ex"});
        boolean gp = grp(t4);
        String gi = rgid(t4);
        HashSet<String> pk = new HashSet<>();
        java.util.TreeSet<String> nd = new java.util.TreeSet<>();
        for (Object[] r4 : mbld(pg, gp, gi)) {
            m4.addRow(r4);
            pk.add((String) r4[10]);
            if (r4[11] != null) nd.add((String) r4[11]);
        }
        nd.add(gv("rq:" + t4));
        nd.removeAll(pk);
        StringBuilder[] ids = {new StringBuilder(), new StringBuilder(), new StringBuilder()};
        for (String rk : nd) {
            if (!rk.matches("[mnl]:[0-9]+")) continue;
            StringBuilder sb = ids["mnl".indexOf(rk.charAt(0))];
            sb.append(sb.length() == 0 ? "" : ",").append(rk.substring(2));
        }
        ArrayList<Object[]> xr = new ArrayList<>();
        if (ids[0].length() > 0) msq(xr, "_id IN (" + ids[0] + ")", null, null);
        if (ids[1].length() > 0) mmq(xr, "_id IN (" + ids[1] + ")", null, null);
        if (ids[2].length() > 0) lmq(xr, "rowid IN (" + ids[2] + ")", null, null);
        for (Object[] r4 : mbld(xr, gp, gi)) {
            r4[14] = Integer.valueOf(1);
            m4.addRow(r4);
        }
        return m4;
    }

    /**
     * Gives the page bound of a message row.
     * @param rk the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     * @param ts the message time in milliseconds
     * @return the bound as {@code {ts, src, id}}, where src is 0 SMS, 1 MMS, 2 local
     * @throws NumberFormatException when the key has an invalid id
     */
    static long[] mkey(String rk, long ts) {
        return new long[]{ts, "mnl".indexOf(rk.charAt(0)), Long.parseLong(rk.substring(2))};
    }

    /**
     * Gives the row key of a page bound.
     * @param b4 the bound as {@code {ts, src, id}}
     * @return the row key, as {@link #mkey} takes it
     */
    static String bkey(long[] b4) {
        return "mnl".charAt((int) b4[1]) + ":" + b4[2];
    }

    /**
     * Finds the messages of a thread whose text holds a query.
     * @param t4 the system thread id
     * @param q  the text to find
     * @return the bounds of the matching rows as {@code {ts, src, id}}, newest first, w/o reaction rows
     * @throws SecurityException when the provider denies the read
     */
    java.util.List<long[]> find(long t4, String q) {
        String pt = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String lk = " LIKE ? ESCAPE '\\'";
        HashSet<Long> mi = new HashSet<>();
        Cursor p4 = cx.getContentResolver().query(Uri.parse("content://mms/part"), new String[]{"mid"},
                "ct=? AND text" + lk, new String[]{"text/plain", pt}, null);
        if (p4 != null) {
            try {
                while (p4.moveToNext()) mi.add(Long.valueOf(p4.getLong(0)));
            } finally {
                p4.close();
            }
        }
        ArrayList<long[]> rs = new ArrayList<>();
        for (long px : mapped(t4)) {
            Cursor s4 = cx.getContentResolver().query(Telephony.Sms.CONTENT_URI, new String[]{"_id", "date"},
                    "thread_id=" + px + " AND body" + lk, new String[]{pt}, null);
            if (s4 != null) {
                try {
                    while (s4.moveToNext()) rs.add(new long[]{s4.getLong(1), 0, s4.getLong(0)});
                } finally {
                    s4.close();
                }
            }
            if (mi.isEmpty()) continue;
            Cursor m4 = cx.getContentResolver().query(MM, new String[]{"_id", "date"}, "thread_id=" + px, null, null);
            if (m4 == null) continue;
            try {
                while (m4.moveToNext()) {
                    if (mi.contains(Long.valueOf(m4.getLong(0)))) rs.add(new long[]{m4.getLong(1) * 1000L, 1, m4.getLong(0)});
                }
            } finally {
                m4.close();
            }
        }
        try (Cursor z4 = getReadableDatabase().query("local_msg", new String[]{"ts", "rowid"},
                "tid=" + t4 + " AND body" + lk, new String[]{pt}, null, null, null)) {
            while (z4.moveToNext()) rs.add(new long[]{z4.getLong(0), 2, z4.getLong(1)});
        }
        ArrayList<String> ks = new ArrayList<>();
        for (long[] b4 : rs) ks.add("rx:" + bkey(b4));
        java.util.Map<String, String> kv = kvs(ks);
        rs.removeIf(b4 -> !Cid.nz(kv.get("rx:" + bkey(b4))).isEmpty());
        rs.sort((a4, b4) -> {
            int c4 = Long.compare(b4[0], a4[0]);
            if (c4 == 0) c4 = Long.compare(b4[1], a4[1]);
            return c4 != 0 ? c4 : Long.compare(b4[2], a4[2]);
        });
        return rs;
    }

    /**
     * Builds a selection term that keeps the rows on a side of a page bound.
     * @param cl the time column (in milliseconds)
     * @param ic the id column
     * @param sr the source of the table: 0 SMS, 1 MMS, 2 local
     * @param b4 the bound as {@code {ts, src, id}}, or null for none
     * @param lw true for a lower bound, false for an upper bound
     * @return the term w/ a leading AND, or an empty string for no bound
     */
    private static String kb(String cl, String ic, int sr, long[] b4, boolean lw) {
        if (b4 == null) return "";
        String op = lw ? ">" : "<";
        int cm = Integer.compare(sr, (int) b4[1]);
        if (cm == 0) {
            return " AND (" + cl + op + b4[0] + " OR (" + cl + "=" + b4[0] + " AND " + ic + op + "=" + b4[2] + "))";
        }
        return " AND " + cl + op + ((lw ? cm > 0 : cm < 0) ? "=" : "") + b4[0];
    }

    /**
     * Orders raw message rows by time, then source, then id.
     * @param a4 the first row
     * @param b4 the second row
     * @return a negative / zero / positive value, as {@code Comparator} says
     */
    private static int mcmp(Object[] a4, Object[] b4) {
        int c4 = Long.compare((Long) a4[4], (Long) b4[4]);
        if (c4 == 0) c4 = Integer.compare((Integer) a4[8], (Integer) b4[8]);
        return c4 != 0 ? c4 : Long.compare((Long) a4[9], (Long) b4[9]);
    }

    /**
     * Reads SMS rows into raw message rows.
     * @param pr the list to add to
     * @param sl the selection
     * @param so the sort order, or null for the provider default
     * @param lm the row limit, or null for none
     * @throws SecurityException when the provider denies the read
     */
    private void msq(ArrayList<Object[]> pr, String sl, String so, String lm) {
        Cursor c4 = this.cx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                new String[]{"_id", "type", "body", "date", "read"}, sl, null, lm == null ? so : so + " LIMIT " + lm);
        if (c4 == null) return;
        try {
            while (c4.moveToNext()) {
                long id = c4.getLong(0);
                int ty = c4.getInt(1);
                int dr = ty == Telephony.Sms.MESSAGE_TYPE_INBOX ? 0 : 1;
                int bs = ty == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                        || ty == Telephony.Sms.MESSAGE_TYPE_QUEUED ? SSEND
                        : ty == Telephony.Sms.MESSAGE_TYPE_FAILED ? SFAIL
                        : ty == Telephony.Sms.MESSAGE_TYPE_SENT ? SSENT : SNONE;
                pr.add(new Object[]{"m:" + id, Long.valueOf(id), Integer.valueOf(dr),
                        Cid.nz(c4.getString(2)), Long.valueOf(c4.getLong(3)), Integer.valueOf(bs),
                        Boolean.valueOf(dr == 1 || c4.getInt(4) != 0), null, Integer.valueOf(0), Long.valueOf(id)});
            }
        } finally {
            c4.close();
        }
    }

    /**
     * Reads MMS rows into raw message rows (a row that isn't downloaded yet gets its download state as the body).
     * @param pr the list to add to
     * @param sl the selection
     * @param so the sort order, or null for the provider default
     * @param lm the row limit, or null for none
     * @throws SecurityException when the provider denies the read
     */
    private void mmq(ArrayList<Object[]> pr, String sl, String so, String lm) {
        Cursor p4 = this.cx.getContentResolver().query(MM,
                new String[]{"_id", "msg_box", "date", "read", "m_type", "st", "sub"}, sl, null, lm == null ? so : so + " LIMIT " + lm);
        if (p4 == null) return;
        try {
            while (p4.moveToNext()) {
                long id = p4.getLong(0);
                int bx = p4.getInt(1);
                String nb = null;
                if (p4.getInt(4) == Mms.NTF) {
                    nb = ntl(p4.getInt(5));
                    RcsClient.p("mms row " + id + " isn't downloaded, st 0x" + Integer.toHexString(p4.getInt(5)) + ", shows " + nb);
                }
                int dr = bx == Telephony.Mms.MESSAGE_BOX_INBOX ? 0 : 1;
                int bs = bx == Telephony.Mms.MESSAGE_BOX_OUTBOX ? SSEND
                        : bx == Telephony.Mms.MESSAGE_BOX_FAILED ? SFAIL
                        : bx == Telephony.Mms.MESSAGE_BOX_SENT ? SSENT : SNONE;
                pr.add(new Object[]{"n:" + id, Long.valueOf(id), Integer.valueOf(dr), nb,
                        Long.valueOf(p4.getLong(2) * 1000L), Integer.valueOf(bs),
                        Boolean.valueOf(dr == 1 || p4.getInt(3) != 0), p4.getString(6), Integer.valueOf(1), Long.valueOf(id)});
            }
        } finally {
            p4.close();
        }
    }

    /**
     * Names the download state of an MMS notification row.
     * @param st the st column of the row
     * @return "Message could not be downloaded" for st 0x87, else "Downloading MMS"
     */
    static String ntl(int st) {
        return st == 0x87 ? "Message could not be downloaded" : "Downloading MMS";
    }

    /**
     * Reads local MLS rows into raw message rows.
     * @param pr the list to add to
     * @param sl the selection
     * @param so the sort order, or null for none
     * @param lm the row limit, or null for none
     */
    private void lmq(ArrayList<Object[]> pr, String sl, String so, String lm) {
        Cursor z4 = getReadableDatabase().query("local_msg",
                new String[]{"mid", "sender", "body", "outgoing", "ts", "rowid", "rd"},
                sl, null, null, null, so, lm);
        try {
            while (z4.moveToNext()) {
                boolean out = z4.getInt(3) != 0;
                long rw = z4.getLong(5);
                pr.add(new Object[]{"l:" + rw, Long.valueOf(Long.MIN_VALUE + rw), Integer.valueOf(out ? 1 : 0),
                        z4.getString(2), Long.valueOf(z4.getLong(4)), Integer.valueOf(out ? SSENT : SNONE),
                        Boolean.valueOf(out || z4.getInt(6) != 0), z4.getString(1), Integer.valueOf(2), Long.valueOf(rw)});
            }
        } finally {
            z4.close();
        }
    }

    /**
     * Builds merged cursor rows from raw message rows w/ batched key value and part reads.
     * @param pr the raw rows
     * @param gp true for a group thread
     * @param gi the service group id of the thread, empty when none
     * @return the rows, in the order of {@code pr}
     * @throws SecurityException when the provider denies the read
     */
    private ArrayList<Object[]> mbld(java.util.List<Object[]> pr, boolean gp, String gi) {
        ArrayList<String> ks = new ArrayList<>();
        ArrayList<Long> mi = new ArrayList<>();
        for (Object[] o4 : pr) {
            for (String p4 : new String[]{"", "w:", "rp:", "rpw:", "rx:"}) ks.add(p4 + o4[0]);
            if ((Integer) o4[8] == 1) mi.add((Long) o4[1]);
        }
        java.util.Map<String, String> kv = kvs(ks);
        java.util.HashMap<Long, String> tx = new java.util.HashMap<>(), pu = new java.util.HashMap<>();
        mpq(mi, c4 -> {
            String ct = Cid.nz(c4.getString(2));
            Long mid = Long.valueOf(c4.getLong(1));
            if (ct.equals("text/plain")) tx.merge(mid, Cid.nz(c4.getString(3)), String::concat);
            else if (!ct.equals("application/smil")) pu.putIfAbsent(mid, "content://mms/part/" + c4.getLong(0));
        });
        ArrayList<Object[]> rs = new ArrayList<>();
        for (Object[] o4 : pr) {
            String rk = (String) o4[0];
            long id = (Long) o4[1];
            int dr = (Integer) o4[2], sr = (Integer) o4[8];
            long ts = (Long) o4[4];
            int bs = (Integer) o4[5];
            boolean rd = (Boolean) o4[6];
            Object[] row;
            if (sr == 2) {
                String sd = (String) o4[7];
                row = mext(mrow(id, dr, (String) o4[3], ts, Integer.toString(WMLS), WMLS, "", bs), rk, rd, kv);
                row[9] = dr == 0 && !sd.isEmpty() ? sd : null;
            } else {
                boolean mm = sr == 1;
                String bd = mm && o4[3] == null ? Cid.nz(tx.get(id)) : Cid.nz((String) o4[3]);
                if (mm && o4[3] == null) {
                    String sj = Cid.nz((String) o4[7]);
                    if (!sj.isEmpty()) bd = bd.isEmpty() ? "Subject: " + sj : "Subject: " + sj + "\n" + bd;
                }
                row = mext(mrow(id, dr, bd, ts, Cid.nz(kv.get(rk)),
                        mm ? WMMS : WSMS, Cid.nz(kv.get("w:" + rk)), bs), rk, rd, kv);
                if (mm && row[6] == null) row[6] = pu.get(id);
                if (mm && dr == 0 && gp) row[9] = mfrom(id, gi);
            }
            rs.add(row);
        }
        return rs;
    }

    /**
     * Builds one message row for the merged cursor.
     * The provider carries no transport, status or attachment column, so each row reads
     * those three back from one comma separated key value entry.
     * @param id the provider row id
     * @param dr 1 for outbound, 0 for inbound
     * @param bd the text body
     * @param ts the message time in milliseconds
     * @param kv the stored transport, status, attachment uri and receipt state, empty when absent
     * @param df the transport to assume when the key value entry is absent
     * @param wi the wire message id of the row, empty when no send or pull recorded one
     * @param bs the S value that the provider box or type gives
     * @return the row, in the column order the merged cursor declares, with null sender,
     *         ex 0, and the rk, rp, rx and rd columns empty for mext to fill (an invalid number field reads as missing and gets logged)
     */
    static Object[] mrow(long id, int dr, String bd, long ts, String kv, int df, String wi, int bs) {
        String[] mt = kv.split(",", 4);
        String wh = "row " + id;
        int xp = mt.length > 0 ? pint(mt[0], df, wh) : df;
        int st = mt.length > 1 ? pint(mt[1], SNONE, wh) : SNONE;
        String ur = mt.length > 2 && !mt[2].isEmpty() ? mt[2] : null;
        int rc = mt.length > 3 ? pint(mt[3], RNONE, wh) : RNONE;
        return new Object[]{Long.valueOf(id), Integer.valueOf(dr), bd, Long.valueOf(ts),
                Integer.valueOf(xp), Integer.valueOf(sst(dr, st, bs, rc)), ur, Integer.valueOf(rc),
                wi, null, null, null, null, null, Integer.valueOf(0)};
    }

    /**
     * Picks the delivery state of one row.
     * An inbound row has none. A stored state wins over the provider box, and a receipt wins
     * over both, because a receipt proves that the peer got the message.
     * @param dr 1 for outbound, 0 for inbound
     * @param st the stored S value, SNONE when none
     * @param bs the S value that the provider box or type gives
     * @param rc the receipt state, one of the R values
     * @return one of the S values
     */
    static int sst(int dr, int st, int bs, int rc) {
        if (dr == 0) return SNONE;
        if (rc == RDSP) return SREAD;
        if (rc == RDLV) return SDLV;
        return st != SNONE ? st : bs;
    }

    /**
     * Fills the row key, reply target, reaction target and read flag of one merged row.
     * @param row the row that mrow built
     * @param rk  the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     * @param rd  true when the row counts as read
     * @param kv  the key value rows that kvs loaded for the thread
     * @return the same row
     */
    private Object[] mext(Object[] row, String rk, boolean rd, java.util.Map<String, String> kv) {
        String rp = Cid.nz(kv.get("rp:" + rk));
        if (rp.isEmpty() && !Cid.nz(kv.get("rpw:" + rk)).isEmpty()) rp = replyTo(rk);
        String rx = Cid.nz(kv.get("rx:" + rk));
        row[10] = rk;
        row[11] = rp.isEmpty() ? null : rp;
        row[12] = rx.isEmpty() ? null : rx;
        row[13] = Integer.valueOf(rd ? 1 : 0);
        return row;
    }

    /**
     * Names one delivery state for the user interface.
     * @param st one of the S values
     * @return "sending", "sent", "delivered", "read", "failed", or an empty string for SNONE
     *         and any value outside the set
     */
    static String snm(int st) {
        return st == SSEND ? "sending" : st == SSENT ? "sent" : st == SDLV ? "delivered"
                : st == SREAD ? "read" : st == SFAIL ? "failed" : "";
    }

    /**
     * Reads the sender of an inbound multimedia row.
     * @param id the provider row id of the message
     * @param gi the service group id of the thread, empty when none
     * @return the From address, or null when the row has none / it names the group or the insert token
     * @throws SecurityException when the provider denies the read
     */
    String mfrom(long id, String gi) {
        Cursor c4 = this.cx.getContentResolver().query(
                Uri.parse("content://mms/" + id + "/addr"),
                new String[]{"address"}, "type=137", null, null);
        if (c4 == null) {
            return null;
        }
        try {
            if (!c4.moveToFirst()) return null;
            String a4 = Cid.nz(c4.getString(0));
            return a4.isEmpty() || a4.equals(gi) || Mms.IAT.equals(a4) || dskip(a4) ? null : a4;
        } finally {
            c4.close();
        }
    }

    /**
     * Reads the text body of one multimedia message out of its part rows.
     * The provider keeps a multimedia body in a child part row rather than in the message
     * row, so a reader needs one extra query per message.
     * @param id the provider row id of the message
     * @return the joined text of every text part, or an empty string when the message
     *         carries none
     */
    String mtx(long id) {
        Cursor c4 = this.cx.getContentResolver().query(
                Uri.parse("content://mms/" + id + "/part"),
                new String[]{"ct", "text"}, null, null, null);
        if (c4 == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try {
            while (c4.moveToNext()) {
                if ("text/plain".equals(c4.getString(0))) {
                    sb.append(Cid.nz(c4.getString(1)));
                }
            }
        } finally {
            c4.close();
        }
        return sb.toString();
    }

    /**
     * Reads the attachment type of a message.
     * @param key the row key
     * @return the mime type, null for a message w/ no attachment, or empty when the type is unknown
     */
    String rmt(String key) {
        String id = key.substring(2);
        boolean mm = key.startsWith("n:");
        String mt = gv(mm ? "t:n" + id : "t:" + id);
        if (!mt.isEmpty()) return mt;
        if (!mm) {
            String[] mv = gv(key).split(",", 4);
            return mv.length > 2 && !mv[2].isEmpty() ? "" : null;
        }
        Cursor c4 = this.cx.getContentResolver().query(Uri.parse("content://mms/" + id + "/part"),
                new String[]{"ct"}, null, null, null);
        if (c4 == null) return "";
        try {
            while (c4.moveToNext()) {
                String ct = Cid.nz(c4.getString(0));
                if (!ct.equals("text/plain") && !ct.equals("application/smil")) return ct;
            }
        } finally {
            c4.close();
        }
        return null;
    }

    /**
     * Reads the newest message body of one thread.
     * @param t4 the system thread id
     * @return the body, or an empty string when the thread holds no message
     */
    String last(long t4) {
        String bd = "";
        long ts = 0L;
        boolean got = false;
        for (long px : mapped(t4)) {
            Cursor c4 = this.cx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{"body", "date"}, "thread_id=?",
                    new String[]{Long.toString(px)}, "date DESC LIMIT 1");
            if (c4 != null) {
                try {
                    if (c4.moveToFirst() && (!got || c4.getLong(1) > ts)) {
                        bd = Cid.nz(c4.getString(0));
                        ts = c4.getLong(1);
                        got = true;
                    }
                } finally {
                    c4.close();
                }
            }
            Cursor p4 = this.cx.getContentResolver().query(MM,
                    new String[]{"_id", "date"}, "thread_id=?",
                    new String[]{Long.toString(px)}, "date DESC LIMIT 1");
            if (p4 != null) {
                try {
                    if (p4.moveToFirst() && (!got || p4.getLong(1) * 1000L > ts)) {
                        bd = mtx(p4.getLong(0));
                        ts = p4.getLong(1) * 1000L;
                        got = true;
                    }
                } finally {
                    p4.close();
                }
            }
        }
        Cursor z4 = getReadableDatabase().query("local_msg", new String[]{"body", "ts"},
                "tid=?", new String[]{Long.toString(t4)}, null, null, "ts DESC LIMIT 1");
        try {
            if (z4.moveToFirst() && (!got || z4.getLong(1) > ts)) {
                return z4.getString(0);
            }
        } finally {
            z4.close();
        }
        return got || !loc(t4) ? bd : draft(t4)[0];
    }

    /**
     * Stores one message in the system provider and records what carried it.
     * A group SMS goes in as an MMS row, so the row names every member.
     * The default sms app does this write, because Android makes none for it.
     * @param t4 the system thread id
     * @param dr 1 for outbound, 0 for inbound
     * @param bd the text body
     * @param ts the message time in milliseconds
     * @param x4 the wire transport, one of the W values
     * @param st the per message status, 0 when none applies
     * @param ur a readable uri for an attachment, or null. An RCS row reads those bytes back
     *           and writes them as a second part, so another messaging app reads the file too
     * @param mt the attachment mime type, or null. An RCS row needs it to write the part
     * @param fr the sender of an inbound RCS row in E.164, or null to use the thread address
     * @return the key value key of the row, which lnk ties to a wire message id
     * @throws IllegalStateException when the provider refuses the insert
     */
    String add(long t4, int dr, String bd, long ts, int x4, int st, String ur, String mt, String fr) {
        return add(t4, dr, bd, ts, x4, st, ur, mt, fr, dr == 1
                ? Telephony.Sms.MESSAGE_TYPE_SENT : Telephony.Sms.MESSAGE_TYPE_INBOX, ts);
    }

    /**
     * Stores a message in the system provider, w/ the SMS provider type picked by the caller.
     * @param t4 the system thread id
     * @param dr 1 for outbound, 0 for inbound
     * @param bd the text body
     * @param ts the message time in milliseconds
     * @param x4 the wire transport, one of the W values
     * @param st the per message status, 0 when none applies
     * @param ur a readable uri for an attachment, or null
     * @param mt the attachment mime type, or null
     * @param fr the sender of an inbound RCS row in E.164, or null to use the thread address
     * @param ty the {@code Telephony.Sms} type of an SMS row, for example OUTBOX for a send that waits on the radio
     * @param sn the time the network says the message left the sender, in milliseconds
     * @return the key value key of the row
     * @throws IllegalStateException when the provider refuses the insert
     */
    String add(long t4, int dr, String bd, long ts, int x4, int st, String ur, String mt, String fr, int ty, long sn) {
        if (loc(t4)) {
            throw new IllegalStateException("local threads do not use the telephony provider");
        }
        String[] r4 = rec(t4);
        boolean rc = x4 == WRCS || x4 == WETF || x4 == WMLS;
        if (rc || r4.length > 1) {
            String ad = addr(t4);
            HashSet<String> pe = new HashSet<>();
            if (r4.length > 1) pe.addAll(java.util.Arrays.asList(r4));
            else pe.add(ad);
            String sd = dr == 0 && fr != null && !fr.isEmpty() ? fr : ad;
            long rw;
            try {
                ArrayList<Mms.Pt> fs = new ArrayList<>();
                if (ur != null && mt != null) {
                    Uri fu = Uri.parse(ur);
                    String fn = fu.getLastPathSegment();
                    fs.add(Mms.fil(mt, fn == null ? "file" : fn,
                            RcsClient.rdu(this.cx, fu), 1));
                }
                rw = Mms.rcsw(this.cx, dr == 0, dr == 0 ? sd : null, pe, ts,
                        "jj-" + ts, bd, fs, sbi(t4), rc ? TAG + "w=" + x4 + (st != 0 ? "&s=" + st : "") : null);
            } catch (IOException e4) {
                throw new IllegalStateException(
                        "the mms provider refused the " + (rc ? "rcs" : "group sms") + " row for thread " + t4, e4);
            }
            sv("n:" + rw, x4 + "," + st + "," + Cid.nz(ur));
            if (mt != null) {
                sv("t:n" + rw, mt);
            }
            RcsClient.p("store: mms row " + rw + " dir " + dr + " via " + wnm(x4));
            fire();
            return "n:" + rw;
        }
        ContentValues cv = new ContentValues();
        cv.put(Telephony.Sms.THREAD_ID, Long.valueOf(t4));
        cv.put(Telephony.Sms.ADDRESS, addr(t4));
        cv.put(Telephony.Sms.BODY, bd);
        cv.put(Telephony.Sms.DATE, Long.valueOf(ts));
        cv.put(Telephony.Sms.DATE_SENT, Long.valueOf(sn));
        cv.put(Telephony.Sms.READ, Integer.valueOf(dr == 1 ? 1 : 0));
        cv.put(Telephony.Sms.SEEN, Integer.valueOf(dr == 1 ? 1 : 0));
        cv.put(Telephony.Sms.TYPE, Integer.valueOf(ty));
        int sb = sbi(t4);
        if (sb >= 0) {
            cv.put(Telephony.Sms.SUBSCRIPTION_ID, Integer.valueOf(sb));
        }
        Uri u4 = this.cx.getContentResolver().insert(Telephony.Sms.CONTENT_URI, cv);
        if (u4 == null) {
            throw new IllegalStateException("the sms provider refused the row for thread " + t4);
        }
        String id = u4.getLastPathSegment();
        sv("m:" + id, x4 + "," + st + "," + Cid.nz(ur));
        if (mt != null) {
            sv("t:" + id, mt);
        }
        RcsClient.p("store: " + u4 + " dir " + dr + " via " + wnm(x4));
        fire();
        return "m:" + id;
    }

    /**
     * Messages (fork): puts a file that was downloaded later into its received RCS message, in place of the text that
     * stood in for it.
     * @param key the row key (n: and the MMS id)
     * @param ur  the file's uri
     * @param mt  the file's type
     * @return false when the message is gone
     * @throws IOException when the file doesn't read or the provider refuses it
     */
    boolean putFile(String key, String ur, String mt) throws IOException {
        long id = Long.parseLong(key.substring(2));
        android.content.ContentResolver cr = cx.getContentResolver();
        Uri row = ContentUris.withAppendedId(MM, id), parts = Uri.parse("content://mms/" + id + "/part");
        if (kth(key) < 0) return false;
        ArrayList<Long> notes = new ArrayList<>();
        try (Cursor c4 = cr.query(parts, new String[]{"_id", "ct"}, null, null, null)) {
            while (c4 != null && c4.moveToNext()) if ("text/plain".equals(c4.getString(1))) notes.add(c4.getLong(0));
        }
        Uri fu = Uri.parse(ur);
        String fn = fu.getLastPathSegment();
        Mms.ptw(cr, parts, Mms.fil(mt, fn == null ? "file" : fn, RcsClient.rdu(cx, fu), 1), sbi(kth(key)));
        for (long note : notes) cr.delete(Uri.parse("content://mms/part/" + note), null, null);
        ContentValues v4 = new ContentValues();
        v4.put("text_only", 0);
        cr.update(row, v4, null, null);
        String[] mv = gv(key).split(",", 4);
        sv(key, mv[0] + "," + (mv.length > 1 ? mv[1] : "0") + "," + ur + (mv.length > 3 ? "," + mv[3] : ""));
        sv("t:n" + id, mt);
        del(HeldFile.KEY + key);
        fire();
        return true;
    }

    /**
     * Gets the thread of a stored row.
     * @param key the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     * @return the thread id, or -1 when the row is gone
     * @throws IllegalArgumentException when the key has another form
     * @throws IllegalStateException    when the provider returns no cursor
     */
    long kth(String key) {
        if (!key.matches("[mnl]:[0-9]+")) throw new IllegalArgumentException("row key has an invalid form: " + key);
        long id = Long.parseLong(key.substring(2));
        if (key.startsWith("l:")) {
            try (Cursor c4 = getReadableDatabase().rawQuery("SELECT tid FROM local_msg WHERE rowid=?", new String[]{Long.toString(id)})) {
                return c4.moveToFirst() ? c4.getLong(0) : -1;
            }
        }
        Uri u4 = ContentUris.withAppendedId(key.startsWith("m:") ? Telephony.Sms.CONTENT_URI : MM, id);
        try (Cursor c4 = this.cx.getContentResolver().query(u4, new String[]{"thread_id"}, null, null, null)) {
            if (c4 == null) throw new IllegalStateException("error reading " + u4 + ": no cursor");
            return c4.moveToFirst() ? c4.getLong(0) : -1;
        }
    }

    /**
     * Ties one wire message id to the stored row that carries it.
     * A receipt names the message id alone, so the store needs this map to find the row.
     * @param m4 the wire message id, the same value the send put in the request header
     * @param k4 the key value key that add returned. The reverse entry under this key lets a
     *           bubble in the thread view name the wire id a reaction has to target
     * @throws IllegalStateException when the provider doesn't take the tag on an RCS row
     * @throws NumberFormatException when {@code k4} names an invalid row id
     */
    void lnk(String m4, String k4) {
        if (m4 == null || m4.isEmpty()) {
            return;
        }
        sv("x:" + m4, k4);
        sv("w:" + k4, m4);
        mtag(k4);
    }

    /**
     * Tells if a stored transport is an RCS one (plain, etouffee, or MLS).
     * @param w4 the transport field from the row entry
     * @return true for WRCS, WETF, or WMLS
     */
    private static boolean rcs(String w4) {
        return w4.equals(Integer.toString(WRCS)) || w4.equals(Integer.toString(WETF)) || w4.equals(Integer.toString(WMLS));
    }

    /**
     * Copies the row entry of an RCS MMS row into its provider tag and m_id.
     * @param k4 the row key, a no-op unless it's an n: key of an RCS row
     * @throws IllegalStateException when the provider updates no row / more than one
     * @throws NumberFormatException when {@code k4} names an invalid row id
     */
    private void mtag(String k4) {
        if (!k4.startsWith("n:")) return;
        String[] mt = gv(k4).split(",", 4);
        if (!rcs(mt[0])) return;
        String m4 = gv("w:" + k4);
        ContentValues cv = new ContentValues();
        if (!m4.isEmpty()) cv.put("m_id", m4);
        cv.put("tr_id", TAG + "w=" + mt[0] + (m4.isEmpty() ? "" : "&m=" + Uri.encode(m4))
                + (mt.length > 1 && !mt[1].isEmpty() ? "&s=" + mt[1] : "")
                + (mt.length > 3 && !mt[3].isEmpty() ? "&r=" + mt[3] : ""));
        long id = Long.parseLong(k4.substring(2));
        int n4 = this.cx.getContentResolver().update(ContentUris.withAppendedId(MM, id), cv, null, null);
        if (n4 != 1) throw new IllegalStateException("error tagging mms row " + id + ": " + n4 + " rows updated");
    }

    /**
     * Rebuilds the RCS row entries from the provider tags, once per app data, and refreshes the tags (a row that fails gets logged and skipped).
     * @throws IllegalStateException when the provider returns no cursor
     */
    void rst() {
        if (!gv("rst").isEmpty()) return;
        Cursor c4 = this.cx.getContentResolver().query(MM, new String[]{"_id", "tr_id", "thread_id", "sub_id"}, null, null, null);
        if (c4 == null) throw new IllegalStateException("error reading content://mms: no cursor");
        int got = 0;
        int tagd = 0;
        try {
            while (c4.moveToNext()) {
                long id = c4.getLong(0);
                String tr = Cid.nz(c4.getString(1));
                String k4 = "n:" + id;
                String kv = gv(k4);
                try {
                    if (tr.startsWith(TAG) && kv.isEmpty()) {
                        String w4 = "";
                        String m4 = "";
                        String s4 = "";
                        String r4 = "";
                        for (String p4 : tr.substring(TAG.length()).split("&")) {
                            if (p4.startsWith("w=")) w4 = p4.substring(2);
                            else if (p4.startsWith("m=")) m4 = Uri.decode(p4.substring(2));
                            else if (p4.startsWith("s=")) s4 = Integer.toString(Integer.parseInt(p4.substring(2)));
                            else if (p4.startsWith("r=")) r4 = Integer.toString(Integer.parseInt(p4.substring(2)));
                        }
                        if (!rcs(w4)) throw new IllegalStateException("mms row " + id + " has an invalid tag: " + tr);
                        sv(k4, w4 + "," + s4 + ",," + r4);
                        if (!m4.isEmpty()) {
                            sv("x:" + m4, k4);
                            sv("w:" + k4, m4);
                        }
                        long th = c4.getLong(2);
                        if (!c4.isNull(3) && sbi(th) < 0) ssb(th, c4.getInt(3));
                        got++;
                    } else if (rcs(kv.split(",", 2)[0])) {
                        mtag(k4);
                        tagd++;
                    }
                } catch (IllegalStateException | NumberFormatException e4) {
                    RcsClient.p("store: skipped mms row " + id + ": " + e4);
                }
            }
        } finally {
            c4.close();
        }
        sv("rst", "1");
        RcsClient.p("store: restored " + got + " rcs rows, tagged " + tagd);
        fire();
    }

    /**
     * Moves the local MLS rows into the provider as tagged RCS rows.
     * @return the count of rows moved
     * @throws IllegalStateException when a row fails to move (after the other rows got moved), with every row error in the message
     */
    int lmv() {
        SQLiteDatabase d4 = getWritableDatabase();
        int n4 = 0;
        ArrayList<Long> ids = new ArrayList<>();
        try (Cursor c4 = d4.query("local_msg", new String[]{"rowid"}, null, null, null, null, "ts")) {
            while (c4.moveToNext()) ids.add(c4.getLong(0));
        }
        ArrayList<String> ers = new ArrayList<>();
        for (long rid : ids) {
            try {
                lmr(d4, rid);
                n4++;
            } catch (IllegalStateException | IllegalArgumentException e4) {
                ers.add("row " + rid + ": " + e4);
            }
        }
        if (n4 > 0) {
            RcsClient.p("store: moved " + n4 + " local mls rows");
            fire();
        }
        if (!ers.isEmpty()) throw new IllegalStateException("error moving local rows: " + ers);
        return n4;
    }

    /**
     * Moves a local MLS row into the provider, reusing a provider row that already carries its wire id.
     * @param d4  the writable store
     * @param rid the rowid of the local row
     * @throws IllegalStateException    when the provider refuses the row / the tag, or the local row doesn't delete
     * @throws IllegalArgumentException when the local chat's peers don't match its provider thread
     */
    private void lmr(SQLiteDatabase d4, long rid) {
        try (Cursor c4 = d4.query("local_msg", new String[]{"rowid", "tid", "line", "mid", "sender", "body", "outgoing", "ts", "rd"}, "rowid=?", new String[]{Long.toString(rid)}, null, null, null)) {
            if (!c4.moveToFirst()) return;
            long t4 = c4.getLong(1);
            String ln = Cid.nz(c4.getString(2));
            String mid = Cid.nz(c4.getString(3));
            boolean out = c4.getInt(6) != 0;
            String ok = "l:" + rid;
            seal(t4);
            String nk = gv("x:" + mid);
            if (nk.isEmpty() && !mid.isEmpty()) {
                try (Cursor m4 = this.cx.getContentResolver().query(MM, new String[]{"_id", "tr_id"}, "m_id=?", new String[]{mid}, null)) {
                    while (m4 != null && nk.isEmpty() && m4.moveToNext()) {
                        if (Cid.nz(m4.getString(1)).startsWith(TAG)) nk = "n:" + m4.getLong(0);
                    }
                }
                if (!nk.isEmpty()) {
                    if (gv(nk).isEmpty()) sv(nk, WMLS + "," + (out ? SSENT : 0) + ",");
                    lnk(mid, nk);
                }
            }
            if (nk.isEmpty()) {
                String[] pe = loc(t4) ? rec(t4) : new String[]{addr(t4)};
                proxy(t4, pe);
                int sb = -1;
                for (Tel l4 : RcsClient.lns(this.cx)) if (l4.msis.equals(ln)) sb = l4.sid;
                long rw;
                try {
                    rw = Mms.rcsw(this.cx, !out, out ? null : Cid.nz(c4.getString(4)), new HashSet<>(java.util.Arrays.asList(pe)),
                            c4.getLong(7), mid.isEmpty() ? "jj-" + c4.getLong(7) : mid, Cid.nz(c4.getString(5)), new ArrayList<Mms.Pt>(), sb,
                            TAG + "w=" + WMLS + (mid.isEmpty() ? "" : "&m=" + Uri.encode(mid)));
                } catch (IOException e4) {
                    throw new IllegalStateException("error moving local row " + rid + ": " + e4, e4);
                }
                nk = "n:" + rw;
                if (!out && c4.getInt(8) != 0) {
                    ContentValues rv = new ContentValues();
                    rv.put("read", Integer.valueOf(1));
                    rv.put("seen", Integer.valueOf(1));
                    this.cx.getContentResolver().update(ContentUris.withAppendedId(MM, rw), rv, null, null);
                }
                sv(nk, WMLS + "," + (out ? SSENT : 0) + ",");
                lnk(mid, nk);
            }
            for (String p4 : new String[]{"rp:", "rpw:", "rx:"}) {
                String v4 = gv(p4 + ok);
                if (v4.isEmpty()) continue;
                sv(p4 + nk, v4);
                del(p4 + ok);
            }
            ContentValues kv = new ContentValues();
            kv.put("v", nk);
            d4.update("kv", kv, "(k LIKE 'rp:%' OR k LIKE 'rx:%') AND v=?", new String[]{ok});
            ContentValues xv = new ContentValues();
            xv.put("rk", nk);
            d4.updateWithOnConflict("react", xv, "rk=?", new String[]{ok}, SQLiteDatabase.CONFLICT_REPLACE);
        }
        if (d4.delete("local_msg", "rowid=?", new String[]{Long.toString(rid)}) != 1) {
            throw new IllegalStateException("error deleting local row " + rid);
        }
    }

    /**
     * Records the receipt state of the row that one wire message id names.
     * It rewrites the fourth field of the stored row entry and leaves the other three.
     * A delivered receipt that arrives after a read receipt keeps the read state.
     * @param m4 the wire message id the receipt names
     * @param r4 the receipt state, RDLV for delivered or RDSP for read
     * @return true when a row carried that id, false when lnk never saw it
     * @throws NumberFormatException when the stored receipt field is not a number
     * @throws IllegalStateException when the provider doesn't take the tag on an RCS row
     */
    boolean ust(String m4, int r4) {
        String k4 = gv("x:" + m4);
        if (k4.isEmpty()) {
            parkReceipt(m4, r4); // Messages (fork): it may be for a message whose row is being stored right now
            return false;
        }
        urk(k4, r4);
        return true;
    }

    /** Messages (fork): how long a receipt for a not-yet-stored message waits for its row. */
    private static final long EARLY_RECEIPT_MS = 10 * 60 * 1000L;

    /**
     * Messages (fork): keeps a delivered / read receipt whose message has no row yet. An encrypted message is
     * stored only after the server took it, and its delivered receipt can arrive in that gap; without this the
     * receipt was lost and the message later showed "Not delivered yet".
     * @param m4 the wire message id the receipt names
     * @param r4 the receipt state
     */
    void parkReceipt(String m4, int r4) {
        if (m4 == null || m4.isEmpty() || r4 <= RNONE) return;
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String, String> en : kvm("ir:").entrySet()) {
            String[] v = en.getValue().split(",", 2);
            if (v.length < 2 || now - RcsClient.pl(v[1], 0L) > EARLY_RECEIPT_MS) del(en.getKey());
        }
        String[] had = gv("ir:" + m4).split(",", 2);
        int best = had.length == 2 ? Math.max(r4, (int) RcsClient.pl(had[0], 0L)) : r4;
        sv("ir:" + m4, best + "," + now);
    }

    /**
     * Messages (fork): takes the receipt that came for a message before its row was stored.
     * @param m4 the wire message id
     * @return the receipt state, or RNONE when none waits (or it is too old)
     */
    int takeParkedReceipt(String m4) {
        if (m4 == null || m4.isEmpty()) return RNONE;
        String[] v = gv("ir:" + m4).split(",", 2);
        if (v.length < 2) return RNONE;
        del("ir:" + m4);
        if (System.currentTimeMillis() - RcsClient.pl(v[1], 0L) > EARLY_RECEIPT_MS) return RNONE;
        return (int) RcsClient.pl(v[0], 0L);
    }

    /**
     * Sets the receipt state of a row by its key. A lower state doesn't replace a higher one.
     * @param k4 the row key
     * @param r4 the receipt state, RDLV for delivered / RDSP for read
     * @throws NumberFormatException when the stored receipt field isn't a number
     * @throws IllegalStateException when the provider doesn't take the tag on an RCS row
     */
    void urk(String k4, int r4) {
        String[] mt = gv(k4).split(",", 4);
        String xp = mt.length > 0 ? mt[0] : "";
        String st = mt.length > 1 ? mt[1] : "";
        String ur = mt.length > 2 ? mt[2] : "";
        int rc = mt.length > 3 && !mt[3].isEmpty() ? Integer.parseInt(mt[3]) : RNONE;
        sv(k4, xp + "," + st + "," + ur + "," + Math.max(rc, r4));
        mtag(k4);
        fire();
    }

    /**
     * Writes the final send result of an SMS to its row: the provider type and error code (m: rows), and the send state.
     * @param k4 the row key
     * @param ok true when every part went out
     * @param ec the radio error code, -1 when the radio gave none
     * @throws IllegalStateException when the provider updates no row / the row has no entry
     */
    void sfin(String k4, boolean ok, int ec) {
        if (k4.startsWith("m:")) {
            ContentValues cv = new ContentValues();
            cv.put(Telephony.Sms.TYPE, Integer.valueOf(ok ? Telephony.Sms.MESSAGE_TYPE_SENT : Telephony.Sms.MESSAGE_TYPE_FAILED));
            if (!ok) cv.put(Telephony.Sms.ERROR_CODE, Integer.valueOf(ec));
            long id = Long.parseLong(k4.substring(2));
            int n4 = this.cx.getContentResolver().update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), cv, null, null);
            if (n4 != 1) throw new IllegalStateException("error updating sms row " + id + ": " + n4 + " rows updated");
        }
        sxs(k4, 0, ok ? SSENT : SFAIL);
        RcsClient.p("store: " + k4 + (ok ? " sent" : " not sent, error code " + ec));
    }

    /**
     * Writes an SMS delivery report status to a row: the provider status (m: rows), then delivered / failed on the row state.
     * @param k4 the row key
     * @param st the {@code Telephony.Sms} status, for example STATUS_COMPLETE
     * @throws IllegalStateException when the provider updates no row / the row has no entry
     */
    void sdr(String k4, int st) {
        if (k4.startsWith("m:")) {
            ContentValues cv = new ContentValues();
            cv.put(Telephony.Sms.STATUS, Integer.valueOf(st));
            long id = Long.parseLong(k4.substring(2));
            int n4 = this.cx.getContentResolver().update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), cv, null, null);
            if (n4 != 1) throw new IllegalStateException("error updating sms row " + id + ": " + n4 + " rows updated");
        }
        if (st == Telephony.Sms.STATUS_COMPLETE) urk(k4, RDLV);
        else if (st == Telephony.Sms.STATUS_FAILED) sxs(k4, 0, SFAIL);
        else fire();
        RcsClient.p("store: " + k4 + " delivery status " + st);
    }

    /**
     * Marks the sent MMS that an M-Delivery.ind names as delivered, matched by its Message-ID.
     * @param mid the Message-ID from the delivery report
     * @return true when a sent row carried that Message-ID
     */
    boolean mdlv(String mid) {
        try (Cursor c4 = this.cx.getContentResolver().query(MM, new String[]{"_id"},
                "m_id=? AND msg_box=?",
                new String[]{mid, Integer.toString(Telephony.Mms.MESSAGE_BOX_SENT)}, null)) {
            if (c4 == null || !c4.moveToFirst()) return false;
            urk("n:" + c4.getLong(0), RDLV);
            return true;
        }
    }

    /**
     * Sets the transport and the send state of a row, and calls the watch listener.
     * @param k4 the row key
     * @param x4 the W value, or 0 to keep the transport
     * @param s4 the S value
     * @throws IllegalStateException when the row has no entry
     */
    void sxs(String k4, int x4, int s4) {
        String v4 = gv(k4);
        int c1 = v4.indexOf(',');
        if (c1 < 0) {
            throw new IllegalStateException("no row entry for " + k4);
        }
        int c2 = v4.indexOf(',', c1 + 1);
        sv(k4, (x4 == 0 ? v4.substring(0, c1) : Integer.toString(x4)) + "," + s4
                + (c2 < 0 ? "" : v4.substring(c2)));
        fire();
    }

    /**
     * Stores one reaction, which replaces any earlier reaction of the same sender on that row.
     * @param key    the row key of the message the reaction targets
     * @param sender the sender address, empty for this line
     * @param emoji  the emoji string
     * @param ts     the reaction time in milliseconds
     */
    void setReaction(String key, String sender, String emoji, long ts) {
        ContentValues cv = new ContentValues();
        cv.put("rk", key);
        cv.put("sender", sender);
        cv.put("emoji", emoji);
        cv.put("ts", Long.valueOf(ts));
        getWritableDatabase().replaceOrThrow("react", null, cv);
        fire();
    }

    /**
     * Removes the reaction of one sender from one row.
     * @param key    the row key of the message
     * @param sender the sender address, empty for this line
     * @return the count of rows removed, 0 or 1
     */
    int clearReaction(String key, String sender) {
        int n4 = getWritableDatabase().delete("react", "rk=? AND sender=?", new String[]{key, sender});
        if (n4 > 0) fire();
        return n4;
    }

    /**
     * Applies one inbound RCS reaction to the row it targets.
     * The target id is the wire id of the message for a legacy reaction and for a GSMA add.
     * For a GSMA removal it is the id of the reaction message that added it. Each id of the
     * reaction message maps to the target row, so a removal finds it and a second pull skips it.
     * @param tgt    the wire id that the reaction headers name
     * @param ids    the wire ids of the reaction message itself
     * @param sender the sender address
     * @param emoji  the emoji string, ignored for a removal
     * @param rem    true for a removal
     * @param ts     the reaction time in milliseconds
     * @return the row key of the target, or an empty string when no stored row carries tgt
     */
    String reactIn(String tgt, String[] ids, String sender, String emoji, boolean rem, long ts) {
        String key = gv("x:" + tgt);
        if (key.isEmpty()) return "";
        if (rem) clearReaction(key, sender);
        else setReaction(key, sender, emoji, ts);
        for (String id : ids) {
            if (!id.isEmpty()) sv("x:" + id, key);
        }
        return key;
    }

    /**
     * Applies one reaction that arrived as text, such as the SMS text that Crapple's Messages
     * sends, and marks the text row so the thread view can hide it.
     * The target is the newest row of the thread whose body equals the quoted text. A quote
     * that ends in U+2026 matches a body that starts with the text before it.
     * @param tid    the thread id of the text row
     * @param rk     the row key of the text row
     * @param sender the sender address
     * @param emoji  the emoji string, ignored for a removal
     * @param quote  the quoted text of the target
     * @param rem    true for a removal
     * @param ts     the reaction time in milliseconds
     * @return the row key of the target, or an empty string when no row matches
     * @throws SecurityException when the provider denies the read
     */
    String reactText(long tid, String rk, String sender, String emoji, String quote, boolean rem,
            long ts) {
        boolean cut = quote.endsWith("\u2026");
        String q4 = cut ? quote.substring(0, quote.length() - 1) : quote;
        String key = "";
        long[] hi = null;
        while (key.isEmpty()) {
            int nr = 0;
            try (Cursor c4 = msgs(tid, null, hi, 200, true)) {
                for (boolean ok = c4.moveToLast(); ok; ok = c4.moveToPrevious()) {
                    if (c4.getInt(14) != 0) continue;
                    nr++;
                    String ck = c4.getString(10);
                    hi = mkey(ck, c4.getLong(3));
                    String bd = Cid.nz(c4.getString(2));
                    if (rk.equals(ck) || !c4.isNull(12)) continue;
                    if (cut ? bd.startsWith(q4) : bd.equals(q4)) {
                        key = ck;
                        break;
                    }
                }
            }
            if (nr < 200) break;
            hi[2]--;
        }
        if (key.isEmpty()) return "";
        sv("rx:" + rk, key);
        if (rem && clearReaction(key, sender) == 0) fire();
        else if (!rem) setReaction(key, sender, emoji, ts);
        return key;
    }

    /**
     * Counts the reactions on a set of rows by emoji.
     * @param ks the row keys, msgs column rk
     * @return each row key w/ reactions and its emoji counts, the oldest emoji first
     */
    java.util.HashMap<String, java.util.LinkedHashMap<String, Integer>> reactions(java.util.Collection<String> ks) {
        java.util.HashMap<String, java.util.LinkedHashMap<String, Integer>> m4 = new java.util.HashMap<>();
        ArrayList<String> ls = new ArrayList<>(ks);
        for (int of = 0; of < ls.size(); of += 900) {
            java.util.List<String> pt = ls.subList(of, Math.min(ls.size(), of + 900));
            StringBuilder sb = new StringBuilder("SELECT rk, emoji, COUNT(*) FROM react WHERE rk IN (");
            for (int n4 = 0; n4 < pt.size(); n4++) sb.append(n4 == 0 ? "?" : ",?");
            sb.append(") GROUP BY rk, emoji ORDER BY MIN(ts)");
            try (Cursor c4 = getReadableDatabase().rawQuery(sb.toString(), pt.toArray(new String[0]))) {
                while (c4.moveToNext()) {
                    m4.computeIfAbsent(c4.getString(0), k4 -> new java.util.LinkedHashMap<>())
                            .put(c4.getString(1), Integer.valueOf(c4.getInt(2)));
                }
            }
        }
        return m4;
    }

    /**
     * Reads the reaction of this line on one row.
     * @param key the row key, msgs column rk
     * @return the emoji, or an empty string when this line did not react
     */
    String myReaction(String key) {
        Cursor c4 = getReadableDatabase().query("react", new String[]{"emoji"},
                "rk=? AND sender=''", new String[]{key}, null, null, null);
        try {
            return c4.moveToFirst() ? Cid.nz(c4.getString(0)) : "";
        } finally {
            c4.close();
        }
    }

    /**
     * Stores the reply target of one row and calls the watch listener.
     * @param key the row key of the reply
     * @param tgt the row key of the message it answers
     */
    void setReplyTo(String key, String tgt) {
        sv("rp:" + key, tgt);
        fire();
    }

    /**
     * Stores the reply target of one row by the wire id that the reply headers name.
     * A target that no stored row carries yet stays as a wire id until replyTo resolves it.
     * Either way the watch listener runs.
     * @param key the row key of the reply
     * @param wid the wire id of the message it answers
     */
    void setReplyWire(String key, String wid) {
        String tgt = gv("x:" + wid);
        if (!tgt.isEmpty()) {
            setReplyTo(key, tgt);
            return;
        }
        sv("rpw:" + key, wid);
        fire();
    }

    /**
     * Reads the reply target of one row, and resolves a stored wire id once a row carries it.
     * @param key the row key of the reply
     * @return the row key of the message it answers, or an empty string when none
     */
    String replyTo(String key) {
        String tgt = gv("rp:" + key);
        if (!tgt.isEmpty()) return tgt;
        String wid = gv("rpw:" + key);
        if (wid.isEmpty()) return "";
        tgt = gv("x:" + wid);
        if (tgt.isEmpty()) return "";
        sv("rp:" + key, tgt);
        del("rpw:" + key);
        return tgt;
    }

    /**
     * Stores the message that the next send in one thread answers.
     * @param tid the thread id
     * @param key the row key of the target, or an empty string to clear it
     */
    void setReplyDraft(long tid, String key) {
        if (key.isEmpty()) del("rq:" + tid);
        else sv("rq:" + tid, key);
    }

    /**
     * Reads the message that the next send in one thread answers.
     * @param tid the thread id
     * @return the row key of the target, or an empty string when none
     */
    String replyDraft(long tid) {
        return gv("rq:" + tid);
    }

    /**
     * Reads the typing indicator choice of one chat.
     * @param tid  the thread id
     * @param send true for the send choice, false for the receive choice
     * @return "1" for on, "0" for off, or an empty string to follow the global setting
     */
    String typingChat(long tid, boolean send) {
        if (send) return gv("ts:" + tid);
        // Messages (fork): the receive choice used to share the "tr:" key with the trash, so turning it on or
        // off made the chat look trashed in 1970 and the 30 day purge deleted it. It lives under "tyr:" now.
        String old = gv("tr:" + tid);
        if (gv("tyr:" + tid).isEmpty() && ("0".equals(old) || "1".equals(old))) {
            sv("tyr:" + tid, old);
            del("tr:" + tid);
        }
        return gv("tyr:" + tid);
    }

    /**
     * Stores the typing indicator choice of one chat.
     * @param tid  the thread id
     * @param send true for the send choice, false for the receive choice
     * @param v    "1" for on, "0" for off, or an empty string to follow the global setting
     * @throws IllegalArgumentException when v is another value
     */
    void setTypingChat(long tid, boolean send, String v) {
        String k4 = (send ? "ts:" : "tyr:") + tid; // Messages (fork): "tyr:", see typingChat
        if (v.isEmpty()) del(k4);
        else if ("1".equals(v) || "0".equals(v)) sv(k4, v);
        else throw new IllegalArgumentException("typing choice must be empty, 1 or 0: " + v);
    }

    /**
     * Marks every inbound row of one thread read and seen, in the provider and in the local
     * table, and clears its forced unread flag. The provider triggers then set the read flag of the thread row.
     * @param tid the thread id
     * @return the count of rows changed
     * @throws SecurityException when the provider refuses the write, as it does for an app
     *         that is not the default SMS app
     */
    /**
     * Marks every message in every thread read and seen, and clears the per thread unread marks.
     * @return the count of provider and local rows the mark changed
     * @throws SecurityException when the app is not the default SMS app
     */
    int readAll() {
        ContentValues cv = new ContentValues();
        cv.put("read", Integer.valueOf(1));
        cv.put("seen", Integer.valueOf(1));
        int n4 = this.cx.getContentResolver().update(Telephony.Sms.CONTENT_URI, cv, "read=0 OR seen=0", null);
        n4 += this.cx.getContentResolver().update(MM, cv, "read=0 OR seen=0", null);
        java.util.ArrayList<Long> st = new java.util.ArrayList<>();
        try (Cursor t = this.cx.getContentResolver().query(CV, new String[]{"_id"}, "read=0", null, null)) {
            while (t != null && t.moveToNext()) st.add(t.getLong(0));
        } catch (RuntimeException ex) {
            st.clear();
        }
        for (long px : st) if (rethread(px) || keepRead(px)) n4++;
        ContentValues lv = new ContentValues();
        lv.put("rd", Integer.valueOf(1));
        n4 += getWritableDatabase().update("local_msg", lv, "rd=0", null);
        boolean fu = getWritableDatabase().delete("kv", "k GLOB 'ur:*'", null) > 0;
        if (n4 > 0 || fu) fire();
        return n4;
    }

    /**
     * Messages (fork): drops what test builds 041-047 left on the phone: the encrypted-file message copies (they
     * hold file keys) and kept file keys. Runs once.
     * @param cx any context
     */
    void dropTestLeftovers(Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        // Messages (fork): before 1.1.0 a delivered receipt that came back before an encrypted message was saved
        // got lost, so its "not delivered" tracker stayed and later showed "Message not delivered" for a message that
        // was delivered. Those trackers (older than an hour when this runs) go once, with their notification.
        if (!sp.getBoolean("ndclean1", false)) {
            long cut = System.currentTimeMillis() - 3600000L;
            int gone = 0;
            for (java.util.Map.Entry<String, String> en : kvm("nd:").entrySet()) {
                String[] nd = en.getValue().split(",", 4);
                if (nd.length > 1 && RcsClient.pl(nd[1], 0L) < cut) {
                    del(en.getKey());
                    gone++;
                }
            }
            if (gone > 0) Notify.late(cx, -1, "", 0, false);
            RcsClient.p("cleanup: dropped " + gone + " old not-delivered tracker(s) left from lost receipts");
            sp.edit().putBoolean("ndclean1", true).apply();
        }
        // Messages (fork): old request dumps hold the RCS token, so they go (once)
        if (!sp.getBoolean("cln3", false)) {
            java.io.File dumps = new java.io.File(cx.getFilesDir(), "dumps");
            java.io.File[] old = dumps.listFiles();
            if (old != null) for (java.io.File f : old) if (!f.delete()) RcsClient.p("cleanup: can't drop " + f.getName());
            if (dumps.exists() && !dumps.delete()) RcsClient.p("cleanup: can't drop " + dumps.getName());
            sp.edit().putBoolean("cln3", true).apply();
        }
        if (sp.getBoolean("cln2", false)) return;
        java.io.File dir = new java.io.File(cx.getFilesDir(), "e2eeft");
        java.io.File[] fs = dir.listFiles();
        if (fs != null) for (java.io.File f : fs) if (!f.delete()) RcsClient.p("cleanup: can't drop " + f.getName());
        if (dir.exists() && !dir.delete()) RcsClient.p("cleanup: can't drop " + dir.getName());
        getWritableDatabase().delete("kv", "k GLOB 'fk:*' OR k GLOB 'mltry:*' OR k GLOB 'ftv:*' OR k GLOB 'gsg:*'", null);
        sp.edit().putBoolean("cln2", true).remove("cln1").remove("gsmatry").remove("reg_mlsent").apply();
        for (String k : new java.util.ArrayList<>(sp.getAll().keySet()))
            if (k.startsWith("reg_mlsent") || k.startsWith("reg_mltag") || k.startsWith("ftv:") || k.startsWith("mltry:")) sp.edit().remove(k).apply();
    }

    int markRead(long tid) {
        ContentValues cv = new ContentValues();
        cv.put("read", Integer.valueOf(1));
        cv.put("seen", Integer.valueOf(1));
        int n4 = 0, pv = 0, st = 0, kp = 0;
        java.util.ArrayList<Long> mp = mapped(tid);
        for (long px : mp) {
            String[] a4 = new String[]{Long.toString(px)};
            pv += this.cx.getContentResolver().update(Telephony.Sms.CONTENT_URI, cv,
                    "thread_id=? AND (read=0 OR seen=0)", a4);
            pv += this.cx.getContentResolver().update(MM, cv,
                    "thread_id=? AND (read=0 OR seen=0)", a4);
            if (rethread(px)) st++;
            else if (keepRead(px)) kp++;
        }
        n4 = pv + st + kp;
        ContentValues lv = new ContentValues();
        lv.put("rd", Integer.valueOf(1));
        int lc = getWritableDatabase().update("local_msg", lv, "tid=? AND rd=0",
                new String[]{Long.toString(tid)});
        n4 += lc;
        boolean fu = getWritableDatabase().delete("kv", "k=?", new String[]{"ur:" + tid}) > 0;
        RcsClient.p("read: thread " + tid + " (" + (loc(tid) ? "local, " : "") + mp.size() + " system threads), "
                + pv + " sms/mms rows, " + st + " stale thread flags, " + kp + " flags ignored from now, " + lc
                + " local rows, forced unread "
                + (fu ? "cleared" : "none") + ", still unread: " + leftUnread(tid, mp));
        if (n4 > 0 || fu) fire();
        return n4;
    }

    /**
     * Messages (fork): counts what still makes a chat look unread, for the log.
     * @param tid the thread id
     * @param mp  its system thread ids
     * @return e.g. "sms 0, mms 0, thread flags 0, local 0"
     */
    private String leftUnread(long tid, java.util.ArrayList<Long> mp) {
        int sm = 0, mm = 0, tf = 0, lc = 0;
        android.content.ContentResolver cr = this.cx.getContentResolver();
        try {
            for (long px : mp) {
                String[] a4 = new String[]{Long.toString(px)};
                try (Cursor c = cr.query(Telephony.Sms.CONTENT_URI, new String[]{"_id"}, "thread_id=? AND read=0", a4, null)) {
                    if (c != null) sm += c.getCount();
                }
                try (Cursor c = cr.query(MM, new String[]{"_id"}, "thread_id=? AND read=0", a4, null)) {
                    if (c != null) mm += c.getCount();
                }
                try (Cursor c = cr.query(CV, new String[]{"_id"}, "_id=? AND read=0", a4, null)) {
                    if (c != null) tf += c.getCount();
                }
            }
            try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM local_msg WHERE tid=? AND rd=0 AND outgoing=0",
                    new String[]{Long.toString(tid)})) {
                if (c.moveToFirst()) lc = c.getInt(0);
            }
        } catch (RuntimeException ex) {
            return "count failed: " + ex.getClass().getSimpleName();
        }
        return "sms " + sm + ", mms " + mm + ", thread flags " + tf + ", local " + lc;
    }

    /**
     * Messages (fork): clears a stale unread flag on the system threads of a chat (all its messages
     * already read) when the chat opens, so the chat list stops showing it as unread.
     * @param tid the thread id
     * @return true when a flag was fixed
     */
    boolean unstick(long tid) {
        int st = 0, kp = 0;
        for (long px : mapped(tid)) {
            if (rethread(px)) st++;
            else if (keepRead(px)) kp++;
        }
        if (st > 0 || kp > 0) {
            RcsClient.p("read: thread " + tid + " opened, " + st + " stale thread flags cleared, " + kp + " ignored");
            fire();
        }
        return st > 0 || kp > 0;
    }

    /**
     * Messages (fork): for a system thread whose unread flag can't be reset (no message left to rewrite),
     * remembers when it was read, so the chat list ignores that flag until a newer message arrives.
     * @param px the system thread id
     * @return true when the flag is still set and the read time was stored
     */
    private boolean keepRead(long px) {
        android.content.ContentResolver cr = this.cx.getContentResolver();
        String[] a4 = new String[]{Long.toString(px)};
        try (Cursor t = cr.query(CV, new String[]{"_id"}, "_id=? AND read=0", a4, null)) {
            if (t == null || t.getCount() == 0) return false;
        } catch (RuntimeException ex) {
            return false;
        }
        for (Uri u : new Uri[]{Telephony.Sms.CONTENT_URI, MM}) {
            try (Cursor c = cr.query(u, new String[]{"_id"}, "thread_id=? AND read=0", a4, null)) {
                if (c != null && c.getCount() > 0) return false;
            }
        }
        sv("rdf:" + px, Long.toString(System.currentTimeMillis()));
        return true;
    }

    /**
     * Messages (fork): fixes a provider thread whose own read flag still says unread after all its
     * messages are read. The provider recounts that flag only when a message's read column is
     * written, so this writes read=1 again on the newest SMS (or MMS) row of the thread.
     * @param px the provider thread id
     * @return true when the flag was stale and a row was rewritten
     */
    private boolean rethread(long px) {
        android.content.ContentResolver cr = this.cx.getContentResolver();
        try (Cursor t = cr.query(CV, new String[]{"_id", "read"}, "_id=?", new String[]{Long.toString(px)}, null)) {
            if (t == null || !t.moveToFirst() || t.isNull(1) || t.getInt(1) != 0) return false;
        } catch (RuntimeException ex) {
            return false;
        }
        ContentValues cv = new ContentValues();
        cv.put("read", Integer.valueOf(1));
        String[] a4 = new String[]{Long.toString(px)};
        for (Uri u : new Uri[]{Telephony.Sms.CONTENT_URI, MM}) {
            try (Cursor c = cr.query(u, new String[]{"_id"}, "thread_id=? AND read=0", a4, null)) {
                if (c != null && c.getCount() > 0) return false;
            }
        }
        for (Uri u : new Uri[]{Telephony.Sms.CONTENT_URI, MM}) {
            long id = -1;
            try (Cursor c = cr.query(u, new String[]{"_id"}, "thread_id=?", a4, "_id DESC")) {
                if (c != null && c.moveToFirst()) id = c.getLong(0);
            }
            if (id < 0) continue;
            if (cr.update(android.content.ContentUris.withAppendedId(u, id), cv, null, null) > 0) return true;
        }
        return false;
    }

    /**
     * Sets / clears the forced unread flag of a chat.
     * @param t4 the thread id
     * @param on true to mark the chat unread
     */
    void sunr(long t4, boolean on) {
        if (on) sv("ur:" + t4, "1");
        else del("ur:" + t4);
    }

    /**
     * Pins / unpins a chat.
     * @param t4 the thread id
     * @param on true to pin the chat
     */
    void spin(long t4, boolean on) {
        if (on) sv("pn:" + t4, Long.toString(System.currentTimeMillis()));
        else del("pn:" + t4);
    }

    /**
     * Archives / unarchives a chat.
     * @param t4 the thread id
     * @param ts the archive time in ms, 0 to unarchive
     */
    void sarc(long t4, long ts) {
        if (ts == 0) del("ar:" + t4);
        else sv("ar:" + t4, Long.toString(ts));
    }

    /**
     * Moves a chat to the trash, or takes it back out.
     * @param t4 the system thread id
     * @param ts the trash time in ms, 0 to take the chat back
     */
    void strash(long t4, long ts) {
        if (ts == 0) del("tr:" + t4);
        else sv("tr:" + t4, Long.toString(ts));
    }

    /**
     * Messages (fork): tells a real trash time (milliseconds since 1970, after 2001) from an old typing choice
     * ("0" / "1") that used to be stored under the same "tr:" key.
     * @param value the stored value
     * @return true for a trash time
     */
    private static boolean trashTime(String value) {
        return RcsClient.pl(value, 0L) > 1_000_000_000_000L;
    }

    /**
     * Deletes the messages of every chat that went to the trash before a cutoff.
     * @param cut the oldest trash time to keep, in ms
     * @return the count of chats the purge deleted
     * @throws SecurityException when the app is not the default SMS app
     */
    int purge(long cut) {
        int n4 = 0;
        for (java.util.Map.Entry<String, String> e4 : kvm("tr:").entrySet()) {
            if (RcsClient.pl(e4.getValue(), 0L) >= cut || !trashTime(e4.getValue())) {
                continue; // Messages (fork): never purge a chat over an old typing choice stored under "tr:"
            }
            long t4 = Long.parseLong(e4.getKey().substring(3));
            // Messages (fork): a message newer than the trash time brought the chat back to the inbox, so it isn't
            // in the trash anymore: take the trash mark off instead of deleting the chat and its new messages
            if (newestMessage(t4) > RcsClient.pl(e4.getValue(), 0L)) {
                del("tr:" + t4);
                RcsClient.p("trash: chat " + t4 + " got a newer message, so it left the trash instead of being deleted");
                continue;
            }
            tdel(t4);
            del("tr:" + t4);
            n4++;
        }
        return n4;
    }

    /**
     * Messages (fork): the time of a chat's newest message, from its provider threads and its local messages.
     * @param t4 the chat id
     * @return epoch ms, 0 when the chat has no message
     */
    private long newestMessage(long t4) {
        long newest = 0;
        for (long px : mapped(t4)) {
            if (px < 0) continue; // a local chat id, not a provider thread
            try (Cursor c4 = cx.getContentResolver().query(CV, new String[]{"date"}, "_id=?",
                    new String[]{Long.toString(px)}, null)) {
                if (c4 != null && c4.moveToFirst()) newest = Math.max(newest, c4.getLong(0));
            }
        }
        if (loc(t4)) {
            try (Cursor c4 = getReadableDatabase().rawQuery("SELECT max(ts) FROM local_msg WHERE tid=?",
                    new String[]{Long.toString(t4)})) {
                if (c4.moveToFirst() && !c4.isNull(0)) newest = Math.max(newest, c4.getLong(0));
            }
        }
        return newest;
    }

    /**
     * Reads the inbox flags of every chat that has one.
     * @return thread id to {pin time in ms, archive time in ms, 1 when forced unread, trash time in ms}, 0 for a flag that isn't set
     */
    java.util.HashMap<Long, long[]> tfl() {
        java.util.HashMap<Long, long[]> m4 = new java.util.HashMap<>();
        String[] pf = {"pn:", "ar:", "ur:", "tr:"};
        for (int n = 0; n < pf.length; n++) {
            for (java.util.Map.Entry<String, String> e4 : kvm(pf[n]).entrySet()) {
                if (n == 3 && !trashTime(e4.getValue())) continue; // Messages (fork): an old typing choice, not a trash time
                long[] f4 = m4.computeIfAbsent(Long.parseLong(e4.getKey().substring(3)), k4 -> new long[4]);
                f4[n] = n == 2 ? 1 : RcsClient.pl(e4.getValue(), 0L);
            }
        }
        return m4;
    }

    /**
     * Deletes one message and the local data that names it.
     * @param key the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     * @return the count of message rows deleted, 0 when the row was gone
     * @throws IllegalArgumentException when the key has another form
     * @throws SecurityException        when the provider refuses the delete, as it does for an app
     *         that is not the default SMS app
     */
    int delete(String key) {
        if (!key.matches("[mnl]:[0-9]+")) throw new IllegalArgumentException("not a row key: " + key);
        dropFile(key); // Messages (fork): the app's own copy of the message's file goes too
        long id = Long.parseLong(key.substring(2));
        int n4;
        if (key.startsWith("m:")) {
            n4 = this.cx.getContentResolver().delete(
                    android.content.ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), null, null);
        } else if (key.startsWith("n:")) {
            n4 = this.cx.getContentResolver().delete(
                    android.content.ContentUris.withAppendedId(MM, id), null, null);
        } else {
            n4 = getWritableDatabase().delete("local_msg", "rowid=?", new String[]{Long.toString(id)});
        }
        SQLiteDatabase d4 = getWritableDatabase();
        forgetMessage(d4, key);
        d4.delete("kv", "k>='x:' AND k<'x;' AND v=?", new String[]{key});
        fire();
        return n4;
    }

    /**
     * Messages (fork): deletes the marks (hidden, wire id, reply, reaction target, type, send state) and reactions of
     * one message. Android can give a deleted message's id to a new message, which would otherwise pick these up.
     * The x: rows that link wire ids to the message are left to the caller (a chat deletes them in one pass).
     * @param d4  the writable database
     * @param key the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     */
    private static void forgetMessage(SQLiteDatabase d4, String key) {
        String id = key.substring(2);
        d4.delete("kv", "k IN (?,?,?,?,?,?,?,?)", new String[]{key, HeldFile.KEY + key,
                "w:" + key, "rp:" + key, "rpw:" + key, "rx:" + key, "mo:" + key,
                key.startsWith("m:") ? "t:" + id : key.startsWith("n:") ? "t:n" + id : key});
        d4.delete("react", "rk=?", new String[]{key});
    }

    /**
     * Deletes a chat w/ its messages and its thread data.
     * @param t4 the thread id
     * @return the count of rows deleted
     * @throws SecurityException when the provider refuses the delete, as it does for an app
     *         that is not the default SMS app
     */
    int tdel(long t4) {
        boolean l4 = loc(t4);
        ArrayList<String> ks = new ArrayList<>();
        ArrayList<Long> ts = mapped(t4);
        int n4 = 0;
        // Messages (fork): the app's own copies of the chat's files go with the chat
        java.util.HashSet<String> rows = new java.util.HashSet<>(); // Messages (fork): every message key, to forget its marks below
        for (long px : ts) {
            try (Cursor c4 = cx.getContentResolver().query(MM, new String[]{"_id"}, "thread_id=?",
                    new String[]{Long.toString(px)}, null)) {
                while (c4 != null && c4.moveToNext()) {
                    String key = "n:" + c4.getLong(0);
                    dropFile(key);
                    ks.add(key);
                    rows.add(key);
                }
            }
            try (Cursor c4 = cx.getContentResolver().query(Telephony.Sms.CONTENT_URI, new String[]{"_id"}, "thread_id=?",
                    new String[]{Long.toString(px)}, null)) {
                while (c4 != null && c4.moveToNext()) rows.add("m:" + c4.getLong(0));
            }
        }
        if (l4) {
            try (Cursor c4 = getReadableDatabase().rawQuery("SELECT rowid FROM local_msg WHERE tid=?",
                    new String[]{Long.toString(t4)})) {
                while (c4.moveToNext()) rows.add("l:" + c4.getLong(0));
            }
        }
        for (long px : ts) {
            n4 += cx.getContentResolver().delete(ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, px), null, null);
            if (l4) ks.add("pxr:" + px);
        }
        if (l4) ts.add(t4);
        SQLiteDatabase d4 = getWritableDatabase();
        if (l4) n4 += d4.delete("local_msg", "tid=?", new String[]{Long.toString(t4)});
        for (long x : ts) {
            for (String pf : new String[]{"lc:", "ad:", "pr:", "md:", "fp:", "nm:", "se:", "sb:", "rq:", "dr:", "du:",
                    "mu:", "rg:", "gp:", "vc:", "rgl:", "ur:", "pn:", "ar:", "tr:", "tyr:", "mp:", "rdf:", "fpl:", ShareQueue.KEY}) ks.add(pf + x);
        }
        d4.beginTransaction();
        try {
            for (String k4 : ks) d4.delete("kv", "k=?", new String[]{k4});
            d4.delete("kv", "k>=? AND k<?", new String[]{"rgi:" + t4 + ":", "rgi:" + t4 + ";"});
            for (String row : rows) forgetMessage(d4, row); // Messages (fork): reactions and marks go too
            for (java.util.Map.Entry<String, String> link : kvm("x:").entrySet()) {
                if (rows.contains(link.getValue())) d4.delete("kv", "k=?", new String[]{link.getKey()});
            }
            d4.setTransactionSuccessful();
        } finally {
            d4.endTransaction();
        }
        fire();
        return n4;
    }

    /**
     * Messages (fork): finds the thread a row belongs to.
     * @param key the row key: m: and the SMS id, n: and the MMS id, or l: and the local rowid
     * @return the thread id, or 0 when the row is gone
     */
    long rowThread(String key) {
        if (key == null || !key.matches("[mnl]:[0-9]+")) return 0;
        String id = key.substring(2);
        if (key.startsWith("l:")) {
            try (Cursor c4 = getReadableDatabase().rawQuery("SELECT tid FROM local_msg WHERE rowid=?", new String[]{id})) {
                return c4.moveToFirst() ? c4.getLong(0) : 0;
            }
        }
        Uri u = key.startsWith("m:") ? Telephony.Sms.CONTENT_URI : MM;
        try (Cursor c4 = cx.getContentResolver().query(Uri.withAppendedPath(u, id), new String[]{"thread_id"}, null, null, null)) {
            return c4 != null && c4.moveToFirst() ? c4.getLong(0) : 0;
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /**
     * Messages (fork): deletes the app's own copy of a message's file (kept under files/shared), if it has one.
     * @param key the row key
     */
    private void dropFile(String key) {
        String[] mv = gv(key).split(",", 4);
        if (mv.length > 2 && Shared.drop(cx, mv[2])) RcsClient.p("delete: removed the file of " + key);
    }

    /**
     * Names one receipt state for the user interface.
     * @param r4 the receipt state
     * @return "delivered", "read", or an empty string when no receipt arrived
     */
    static String rnm(int r4) {
        return r4 == RDLV ? "delivered" : r4 == RDSP ? "read" : "";
    }

    /**
     * Reads one key value row.
     * @param k4 the key
     * @return the value, or an empty string when the key is absent
     */
    String gv(String k4) {
        Cursor c4 = getReadableDatabase().query("kv", new String[]{"v"},
                "k=?", new String[]{k4}, null, null, null);
        try {
            return c4.moveToFirst() ? Cid.nz(c4.getString(0)) : "";
        } finally {
            c4.close();
        }
    }

    /**
     * Caches the RCS caps of a number.
     * @param n4 the number
     * @param b4 the caps bits
     */
    void cps(String n4, int b4) {
        sv("cp:" + ckey(n4), b4 + "," + System.currentTimeMillis() + ",g"); // Messages (fork): ",g" = has the GSMA bit
    }

    /**
     * Reads the cached RCS caps a set of numbers share.
     * @param np the numbers
     * @param rc the max entry age in ms for an RCS number
     * @param nr the max entry age in ms for a non-RCS number
     * @return the caps bits all numbers share, or -1 when a number has no entry / an entry past its max age
     */
    int cpb(String[] np, long rc, long nr) {
        if (np.length == 0) return -1;
        int all = 15 | RcsClient.GSMA; // Messages (fork): keep the GSMA standard bit
        long now = System.currentTimeMillis();
        for (String n4 : np) {
            String[] v4 = gv("cp:" + ckey(n4)).split(",");
            // Messages (fork): entries from before the GSMA caps bit lack ",g"; fresh lookups replace them
            if (v4.length == 2 && rc != Long.MAX_VALUE) return -1;
            if (v4.length != 2 && v4.length != 3) return -1;
            int b4 = pint(v4[0], -1, "cp:" + n4);
            long t4 = RcsClient.pl(v4[1], -1L);
            if (b4 < 0 || t4 < 0 || now - t4 > ((b4 & 1) != 0 ? rc : nr)) return -1;
            all &= b4;
        }
        return all;
    }

    /**
     * Lists the key value rows whose key starts with one prefix.
     * @param pf the key prefix
     * @return one "key = value" line per row, oldest key first
     */
    String kvd(String pf) {
        Cursor c4 = getReadableDatabase().query("kv", new String[]{"k", "v"},
                "k like ?", new String[]{pf + "%"}, null, null, "k");
        StringBuilder sb = new StringBuilder();
        try {
            while (c4.moveToNext()) {
                sb.append(c4.getString(0)).append(" = ").append(Cid.nz(c4.getString(1)))
                        .append('\n');
            }
        } finally {
            c4.close();
        }
        return sb.toString();
    }

    /**
     * Reads a set of key value rows in batched queries.
     * @param ks the keys
     * @return the rows that exist, key to value
     */
    java.util.HashMap<String, String> kvs(java.util.List<String> ks) {
        java.util.HashMap<String, String> m4 = new java.util.HashMap<>();
        SQLiteDatabase d4 = getReadableDatabase();
        for (int of = 0; of < ks.size(); of += 900) {
            java.util.List<String> pt = ks.subList(of, Math.min(ks.size(), of + 900));
            StringBuilder sb = new StringBuilder("k IN (");
            for (int n = 0; n < pt.size(); n++) sb.append(n == 0 ? "?" : ",?");
            sb.append(')');
            try (Cursor c4 = d4.query("kv", new String[]{"k", "v"}, sb.toString(),
                    pt.toArray(new String[0]), null, null, null)) {
                while (c4.moveToNext()) m4.put(c4.getString(0), Cid.nz(c4.getString(1)));
            }
        }
        return m4;
    }

    /**
     * Reads the key value rows under a prefix.
     * @param pf the key prefix
     * @return the rows, key to value, sorted by key
     */
    java.util.Map<String, String> kvm(String pf) {
        String hi = pf.substring(0, pf.length() - 1) + (char) (pf.charAt(pf.length() - 1) + 1);
        Cursor c4 = getReadableDatabase().query("kv", new String[]{"k", "v"},
                "k>=? AND k<?", new String[]{pf, hi}, null, null, "k");
        java.util.LinkedHashMap<String, String> m4 = new java.util.LinkedHashMap<>();
        try {
            while (c4.moveToNext()) {
                m4.put(c4.getString(0), Cid.nz(c4.getString(1)));
            }
        } finally {
            c4.close();
        }
        return m4;
    }

    /**
     * Tags each provider thread that holds an RCS sign-in code text as a code chat, once per app data.
     * @throws SecurityException when the provider denies the SMS read
     */
    void vcs() {
        if ("1".equals(gv("vcseed"))) return;
        Cursor c4 = cx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                new String[]{"thread_id", "body"}, "body LIKE ? OR body LIKE ?",
                new String[]{"%is your Messages verification code%", "%verification code is G-%"}, null);
        if (c4 == null) throw new IllegalStateException("error reading sms rows: no cursor");
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        try {
            while (c4.moveToNext()) {
                // Messages (fork): only short codes / named senders (how sign-in codes arrive), never a phone number
                long t4 = c4.getLong(0);
                boolean person = addr(t4).replaceAll("[^0-9]", "").length() >= 9;
                if (!person && RcsKeep.otp(sp, Cid.nz(c4.getString(1))) != null) sv("vc:" + t4, "1");
            }
        } finally {
            c4.close();
        }
        sv("vcseed", "1");
    }

    /**
     * Writes one key value row, replacing any earlier value.
     * @param k4 the key
     * @param v4 the value
     */
    void sv(String k4, String v4) {
        ContentValues cv = new ContentValues();
        cv.put("k", k4);
        cv.put("v", v4);
        getWritableDatabase().replaceOrThrow("kv", null, cv);
    }

    /**
     * Reads one key value row as an integer.
     * @param k4 the key
     * @param d4 the value to use when the key is absent / invalid
     * @return the stored integer, or {@code d4}
     */
    int gi(String k4, int d4) {
        return pint(gv(k4), d4, k4);
    }

    /**
     * Parses a stored integer (an invalid one gets logged).
     * @param s4 the text, null / empty for none
     * @param d4 the value to use when the text is absent / invalid
     * @param wh what the text belongs to, for the log line
     * @return the number, or {@code d4}
     */
    static int pint(String s4, int d4, String wh) {
        if (s4 == null || s4.isEmpty()) return d4;
        try {
            return Integer.parseInt(s4);
        } catch (NumberFormatException e4) {
            RcsClient.p("store: " + wh + " has an invalid number: " + e4);
            return d4;
        }
    }

    /**
     * Reads one key value row as raw bytes.
     * The end to end encryption state lives here, so a missing key must read as null
     * rather than as an empty array, because an empty key is not the same as no key.
     * @param k4 the key
     * @return the decoded bytes, or null when the key is absent
     */
    byte[] gb(String k4) {
        String s4 = gv(k4);
        return s4.isEmpty() ? null : Base64.decode(s4, Base64.NO_WRAP);
    }

    /**
     * Writes one key value row as raw bytes.
     * @param k4 the key
     * @param v4 the bytes
     */
    void sb(String k4, byte[] v4) {
        sv(k4, Base64.encodeToString(v4, Base64.NO_WRAP));
    }

    /**
     * Removes one key value row.
     * @param k4 the key
     */
    void del(String k4) {
        getWritableDatabase().delete("kv", "k=?", new String[]{k4});
    }

    /**
     * Names a transport mode for the user interface.
     * @param v4 one of AUTO, SMSMMS, RCS or E2EE
     * @return the label, or the raw number when it sits outside the set
     */
    static String xnm(int v4) {
        return v4 >= 0 && v4 < XN.length ? XN[v4] : Integer.toString(v4);
    }

    /**
     * Names a forced encryption pathway for the user interface.
     * @param v4 one of PNONE, PMLS or PETF
     * @return the label, or the raw number when it sits outside the set
     */
    static String pnm(int v4) {
        return v4 >= 0 && v4 < PN.length ? PN[v4] : Integer.toString(v4);
    }

    /**
     * Names the wire transport that carried one message.
     * @param v4 one of the W values
     * @return the label, or the raw number when it sits outside the set
     */
    static String wnm(int v4) {
        return v4 >= 0 && v4 < WN.length ? WN[v4] : Integer.toString(v4);
    }

    /** A chat folder w/ its added and left-out chats. */
    static final class Fol {
        long id;
        String nm = "";
        int pos;
        int ty;
        boolean unr;
        int al;
        int qs = 1320;
        int qe = 420;
        boolean qon;
        String wd = "";
        long mu;
        int gen;
        boolean hid;
        final HashSet<Long> inc = new HashSet<>();
        final HashSet<Long> exc = new HashSet<>();
        private String pw;
        private java.util.regex.Pattern pt;

        /**
         * Copies the folder.
         * @return the copy
         */
        Fol copy() {
            Fol f4 = new Fol();
            f4.id = id;
            f4.nm = nm;
            f4.pos = pos;
            f4.ty = ty;
            f4.unr = unr;
            f4.al = al;
            f4.qs = qs;
            f4.qe = qe;
            f4.qon = qon;
            f4.wd = wd;
            f4.mu = mu;
            f4.gen = gen;
            f4.hid = hid;
            f4.inc.addAll(inc);
            f4.exc.addAll(exc);
            return f4;
        }

        /**
         * Checks whether a chat sits in the folder.
         * @param k4 the type bits of the chat, from {@link Fs#kind}
         * @param t4 the thread id
         * @param uc the unread count of the chat
         * @return true when the chat shows in the folder
         */
        boolean has(int k4, long t4, int uc) {
            if (exc.contains(t4) || unr && uc == 0) return false;
            return inc.contains(t4) || (ty & k4) != 0;
        }

        /**
         * Checks whether the folder takes a chat out of the All tab (the unread filter doesn't count).
         * @param k4 the type bits of the chat, from {@link Fs#kind}
         * @param t4 the thread id
         * @return true when the folder hides the chat from All
         */
        boolean hides(int k4, long t4) {
            return hid && holds(k4, t4);
        }

        /**
         * Messages (fork): checks whether a chat belongs to the folder (the unread filter doesn't count).
         * @param k4 the type bits of the chat, from {@link Fs#kind}
         * @param t4 the thread id
         * @return true when the chat belongs to the folder
         */
        boolean holds(int k4, long t4) {
            return !exc.contains(t4) && (inc.contains(t4) || (ty & k4) != 0);
        }

        /**
         * Gives the id of the notification channel for the folder.
         * @param q true for the silent channel
         * @return the channel id
         */
        String chn(boolean q) {
            return "f" + id + "-" + gen + (q ? "-q" : "");
        }

        /**
         * Checks whether a time sits in the quiet hours.
         * @param ts the time in ms
         * @return true when quiet hours are on and the time sits in them
         */
        boolean quiet(long ts) {
            if (!qon) return false;
            java.util.Calendar c4 = java.util.Calendar.getInstance();
            c4.setTimeInMillis(ts);
            int m4 = c4.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c4.get(java.util.Calendar.MINUTE);
            return qs < qe ? m4 >= qs && m4 < qe : m4 >= qs || m4 < qe;
        }

        /**
         * Checks a text for one of the always alert words (case-insensitive whole words).
         * @param bd the message text, null for none
         * @return true when the text holds a word
         */
        boolean word(String bd) {
            if (bd == null) return false;
            java.util.regex.Pattern p4 = pat();
            return p4 != null && p4.matcher(bd).find();
        }

        /**
         * Gives the compiled alert word pattern, rebuilt when {@code wd} changes.
         * @return the pattern, or null when the folder has no words
         */
        private synchronized java.util.regex.Pattern pat() {
            if (!wd.equals(pw)) {
                StringBuilder sb = new StringBuilder();
                for (String w4 : wd.split(",")) {
                    String s4 = w4.trim();
                    if (s4.isEmpty()) continue;
                    if (sb.length() > 0) sb.append('|');
                    sb.append(java.util.regex.Pattern.quote(s4));
                }
                pt = sb.length() == 0 ? null : java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])(?:"
                        + sb + ")(?![\\p{L}\\p{N}])",
                        java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
                pw = wd;
            }
            return pt;
        }
    }

    /** A snapshot of the folders and the chat tags that folder matching reads. */
    static final class Fs {
        final ArrayList<Fol> fs;
        final long now = System.currentTimeMillis();
        private final java.util.Map<String, String> vc;
        private final java.util.Map<String, String> mu;
        private final java.util.Map<String, String> md;
        private final java.util.Map<String, String> fp;
        private final java.util.Map<String, String> lc;

        /**
         * Reads the folders and the tags.
         * @param d4 the store
         */
        Fs(Db d4) {
            fs = d4.fols();
            vc = d4.kvm("vc:");
            mu = d4.kvm("mu:");
            md = d4.kvm("md:");
            fp = fpon(d4.cx) ? d4.kvm("fp:") : new java.util.HashMap<>();
            lc = d4.kvm("lc:");
        }

        /**
         * Checks whether a folder uses a type that needs a contacts lookup.
         * @return true when a folder has Saved contacts / Unknown senders on
         */
        boolean ctc() {
            for (Fol f4 : fs) if ((f4.ty & 12) != 0) return true;
            return false;
        }

        /**
         * Gives the folder type bits a chat matches.
         * @param t4 the thread id
         * @param gp true for a group
         * @param pe the member addresses
         * @param kn 1 when the other person is a saved contact, 0 when not, -1 when unknown (no contacts perm)
         * @return {@code 1 << k} for each type {@code k} from {@code FTN}, plus {@code TVC} for a code chat
         */
        int kind(long t4, boolean gp, String[] pe, int kn) {
            String k = Long.toString(t4);
            boolean l4 = "1".equals(lc.get("lc:" + k));
            String m = md.get("md:" + k);
            String f = fp.get("fp:" + k);
            int m4 = pint(m, l4 ? E2EE : AUTO, "md:" + k);
            int f4 = pint(f, l4 ? PMLS : PNONE, "fp:" + k);
            boolean e2 = m4 == E2EE || m4 != SMSMMS && f4 != PNONE;
            int r4 = gp ? 2 : 1;
            if (!gp && pe.length == 1) {
                String a = pe[0].replaceAll("[\\s().-]", "");
                boolean sc = a.matches("[0-9]{3,8}") || pe[0].matches(".*[A-Za-z].*");
                if (kn == 1) r4 |= 4;
                else if (kn == 0 && !sc && a.matches("\\+?[0-9]+")) r4 |= 8;
                if (sc) r4 |= 16;
            }
            r4 |= e2 || m4 == RCS ? 32 : 64;
            if (e2) r4 |= 128;
            if (muo(lv(mu.get("mu:" + k)), now)) r4 |= TMU;
            if ("1".equals(vc.get("vc:" + k))) r4 |= TVC;
            return r4;
        }

        /**
         * Finds the first folder in bar order that holds a chat.
         * @param k4 the type bits of the chat
         * @param t4 the thread id
         * @param uc the unread count of the chat
         * @return the folder, or null when no folder holds the chat
         */
        Fol first(int k4, long t4, int uc) {
            for (Fol f4 : fs) if (f4.has(k4, t4, uc)) return f4;
            return null;
        }
    }

    /**
     * Lists the folders in bar order, the code folder last.
     * @return the folders w/ their chat lists
     */
    ArrayList<Fol> fols() {
        ArrayList<Fol> r4 = new ArrayList<>();
        java.util.HashMap<Long, Fol> m4 = new java.util.HashMap<>();
        SQLiteDatabase d4 = getReadableDatabase();
        try (Cursor c4 = d4.rawQuery("SELECT id, nm, pos, ty, unr, al, qs, qe, qon, wd, mu, gen, hid FROM fold ORDER BY id = " + FCODE + ", pos, id", null)) {
            while (c4.moveToNext()) {
                Fol f4 = new Fol();
                f4.id = c4.getLong(0);
                f4.nm = Cid.nz(c4.getString(1));
                f4.pos = c4.getInt(2);
                f4.ty = c4.getInt(3);
                f4.unr = c4.getInt(4) != 0;
                f4.al = c4.getInt(5);
                f4.qs = c4.getInt(6);
                f4.qe = c4.getInt(7);
                f4.qon = c4.getInt(8) != 0;
                f4.wd = Cid.nz(c4.getString(9));
                f4.mu = c4.getLong(10);
                f4.gen = c4.getInt(11);
                f4.hid = c4.getInt(12) != 0;
                r4.add(f4);
                m4.put(f4.id, f4);
            }
        }
        try (Cursor c4 = d4.rawQuery("SELECT fid, tid, inc FROM fmem", null)) {
            while (c4.moveToNext()) {
                Fol f4 = m4.get(c4.getLong(0));
                if (f4 == null) {
                    RcsClient.p("store: skipped fmem row of gone folder " + c4.getLong(0));
                    continue;
                }
                (c4.getInt(2) == 1 ? f4.inc : f4.exc).add(c4.getLong(1));
            }
        }
        return r4;
    }

    /**
     * Reads a folder.
     * @param id the folder id
     * @return the folder, or null when it's gone
     */
    Fol fol(long id) {
        for (Fol f4 : fols()) if (f4.id == id) return f4;
        return null;
    }

    /**
     * Writes a folder and its chat lists. A folder w/ id 0 gets a new id, the last bar spot, and a new gen.
     * @param f4 the folder, which gets its id, pos, and gen set when it's new
     * @throws android.database.SQLException when the write fails
     */
    void fput(Fol f4) {
        SQLiteDatabase d4 = getWritableDatabase();
        d4.beginTransaction();
        try {
            if (f4.id == 0) {
                f4.pos = (int) android.database.DatabaseUtils.longForQuery(d4,
                        "SELECT COALESCE(MAX(pos), -1) + 1 FROM fold WHERE id != " + FCODE, null);
                f4.gen = gi("fgen", 0) + 1;
                sv("fgen", Integer.toString(f4.gen));
            }
            ContentValues cv = new ContentValues();
            if (f4.id != 0) cv.put("id", f4.id);
            cv.put("nm", f4.nm);
            cv.put("pos", f4.pos);
            cv.put("ty", f4.ty);
            cv.put("unr", f4.unr ? 1 : 0);
            cv.put("al", f4.al);
            cv.put("qs", f4.qs);
            cv.put("qe", f4.qe);
            cv.put("qon", f4.qon ? 1 : 0);
            cv.put("wd", f4.wd);
            cv.put("mu", f4.mu);
            cv.put("gen", f4.gen);
            cv.put("hid", f4.hid ? 1 : 0);
            long r4 = d4.insertWithOnConflict("fold", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            if (r4 == -1) throw new android.database.SQLException("error writing folder " + f4.nm);
            String[] a4 = {Long.toString(r4)};
            d4.delete("fmem", "fid=?", a4);
            for (int n4 = 0; n4 < 2; n4++) {
                for (Long t4 : n4 == 1 ? f4.inc : f4.exc) {
                    ContentValues mv = new ContentValues();
                    mv.put("fid", r4);
                    mv.put("tid", t4);
                    mv.put("inc", n4);
                    d4.insertOrThrow("fmem", null, mv);
                }
            }
            d4.setTransactionSuccessful();
            f4.id = r4;
        } finally {
            d4.endTransaction();
        }
    }

    /**
     * Deletes a folder w/ its chat lists.
     * @param id the folder id
     */
    void fdel(long id) {
        String[] a4 = {Long.toString(id)};
        SQLiteDatabase d4 = getWritableDatabase();
        d4.beginTransaction();
        try {
            d4.delete("fmem", "fid=?", a4);
            d4.delete("fold", "id=?", a4);
            d4.setTransactionSuccessful();
        } finally {
            d4.endTransaction();
        }
    }

    /**
     * Moves a user folder a spot in the bar.
     * @param id the folder id
     * @param dr -1 for left / up, 1 for right / down
     * @throws IndexOutOfBoundsException when the folder sits at that end / is gone
     */
    void fmov(long id, int dr) {
        ArrayList<Fol> ls = fols();
        ls.removeIf(f4 -> f4.id == FCODE);
        int k4 = -1;
        for (int n4 = 0; n4 < ls.size(); n4++) if (ls.get(n4).id == id) k4 = n4;
        Collections.swap(ls, k4, k4 + dr);
        SQLiteDatabase d4 = getWritableDatabase();
        d4.beginTransaction();
        try {
            for (int n4 = 0; n4 < ls.size(); n4++) {
                ContentValues cv = new ContentValues();
                cv.put("pos", n4);
                d4.update("fold", cv, "id=?", new String[]{Long.toString(ls.get(n4).id)});
            }
            d4.setTransactionSuccessful();
        } finally {
            d4.endTransaction();
        }
    }

    /**
     * Reads the mute of a chat.
     * @param t4 the thread id
     * @return 0 for none, -1 for until it's turned back on, else the end time in ms
     */
    long cmu(long t4) {
        return lv(gv("mu:" + t4));
    }

    /**
     * Writes the mute of a chat.
     * @param t4 the thread id
     * @param v4 0 for none, -1 for until it's turned back on, else the end time in ms
     */
    void scmu(long t4, long v4) {
        if (v4 == 0) del("mu:" + t4);
        else sv("mu:" + t4, Long.toString(v4));
    }

    /**
     * Reads a stored mute value.
     * @param s4 the stored text, null / empty for none
     * @return the value, 0 for none / an invalid value (which gets logged)
     */
    static long lv(String s4) {
        if (s4 == null || s4.isEmpty()) return 0;
        try {
            return Long.parseLong(s4);
        } catch (NumberFormatException e4) {
            RcsClient.p("store: mute value has an invalid number: " + e4);
            return 0;
        }
    }

    /**
     * Checks whether a mute value is on at a time.
     * @param v4 0 for none, -1 for until it's turned back on, else the end time in ms
     * @param ts the time in ms
     * @return true when muted
     */
    static boolean muo(long v4, long ts) {
        return v4 == -1 || v4 > ts;
    }
}
