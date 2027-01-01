// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.telephony.PhoneNumberUtils;
import android.util.LruCache;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Resolves a phone number to a contact name and photo.
 */
final class Contacts {
    private static final LruCache<String, String[]> CACHE = new LruCache<>(512);
    private static final String[] MISS = new String[0];
    private static boolean watching;

    /**
     * Not instantiable.
     */
    private Contacts() {
    }

    /**
     * Reads the display name of the contact that holds a number.
     *
     * @param cx     any context
     * @param number the raw sender address
     * @return the display name / null when no contact matches
     * @throws SecurityException     when READ_CONTACTS isn't granted
     * @throws IllegalStateException when the contacts provider returns no cursor
     */
    static String name(Context cx, String number) {
        String[] r4 = find(cx, number);
        return r4.length == 0 ? null : r4[0];
    }

    /**
     * Formats a number for display in the user's locale.
     *
     * @param n the raw address
     * @return the national format when the number is in the locale's country, the international
     *         format for other countries, and {@code n} as-is for short codes and non-numbers
     */
    static String fmt(String n) {
        if (n == null || !n.matches("\\+?[0-9()\\- .]+") || n.replaceAll("\\D", "").length() < 6) return n;
        String iso = Locale.getDefault().getCountry().toUpperCase(Locale.ROOT);
        String e = PhoneNumberUtils.formatNumberToE164(n, iso);
        if (e != null) {
            for (int k = 1; k <= 3 && k + 1 < e.length(); k++) {
                String r = e.substring(k + 1);
                for (String p : new String[]{"0", ""}) {
                    if (e.equals(PhoneNumberUtils.formatNumberToE164(p + r, iso))) {
                        String f = PhoneNumberUtils.formatNumber(p + r, iso);
                        return f == null ? n : f;
                    }
                }
            }
        }
        String f = PhoneNumberUtils.formatNumber(e == null ? n : e, iso);
        return f == null ? n : f;
    }

    /**
     * Reads the thumbnail uri of the contact that holds a number.
     *
     * @param cx     any context
     * @param number the raw sender address
     * @return the thumbnail uri / null when no contact matches or the contact has no photo
     * @throws SecurityException     when READ_CONTACTS isn't granted
     * @throws IllegalStateException when the contacts provider returns no cursor
     */
    static Uri photo(Context cx, String number) {
        String[] r4 = find(cx, number);
        // Messages (fork): the full-size contact photo when there is one; the 96 px thumbnail looked pixelated
        // once it was blown up to avatar size on high-density screens
        if (r4.length > 2 && r4[2] != null) return Uri.parse(r4[2]);
        return r4.length < 2 || r4[1] == null ? null : Uri.parse(r4[1]);
    }

    /**
     * Messages (fork): the small photo of a contact. It sits in the contacts database itself, so it still opens when
     * the full-size photo's file is missing.
     * @param cx     any context
     * @param number the raw sender address
     * @return the thumbnail uri, or null
     */
    static Uri thumb(Context cx, String number) {
        String[] r4 = find(cx, number);
        return r4.length < 2 || r4[1] == null ? null : Uri.parse(r4[1]);
    }

    /**
     * Looks a number up in the cache, then in the provider.
     *
     * @param cx     any context
     * @param number the raw sender address
     * @return name, thumbnail uri and full-size photo uri (either may be null) / an empty array for a miss
     * @throws SecurityException     when READ_CONTACTS isn't granted
     * @throws IllegalStateException when the contacts provider returns no cursor
     */
    private static String[] find(Context cx, String number) {
        String[] h4 = CACHE.get(number);
        if (h4 != null) {
            return h4;
        }
        Uri u4 = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number));
        Cursor c4 = cx.getContentResolver().query(u4, new String[]{
                ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                ContactsContract.PhoneLookup.PHOTO_URI}, null, null, null); // Messages (fork): + full-size photo
        if (c4 == null) {
            throw new IllegalStateException("the contacts provider returned no cursor");
        }
        String[] r4;
        try {
            r4 = c4.moveToFirst() ? new String[]{c4.getString(0), c4.getString(1), c4.getString(2)} : MISS;
        } finally {
            c4.close();
        }
        watch(cx);
        CACHE.put(number, r4);
        return r4;
    }

    /**
     * Tells if the contact that holds a number has a birthday today.
     *
     * @param cx     any context
     * @param number the raw sender address
     * @return true when the contact has a birthday with today's month and day
     * @throws SecurityException     when READ_CONTACTS isn't granted
     * @throws IllegalStateException when the contacts provider returns no cursor
     */
    static boolean bday(Context cx, String number) {
        Uri u4 = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        Cursor pc = cx.getContentResolver().query(u4,
                new String[]{ContactsContract.PhoneLookup._ID}, null, null, null);
        if (pc == null) {
            throw new IllegalStateException("the contacts provider returned no cursor");
        }
        long cid;
        try {
            if (!pc.moveToFirst()) return false;
            cid = pc.getLong(0);
        } finally {
            pc.close();
        }
        Cursor ec = cx.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Event.START_DATE},
                ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=? AND "
                        + ContactsContract.CommonDataKinds.Event.TYPE + "=?",
                new String[]{Long.toString(cid), ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                        Integer.toString(ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)}, null);
        if (ec == null) {
            throw new IllegalStateException("the contacts provider returned no cursor");
        }
        try {
            while (ec.moveToNext()) {
                if (today(ec.getString(0))) return true;
            }
        } finally {
            ec.close();
        }
        return false;
    }

    /**
     * Lists the saved contacts whose birthday is today.
     *
     * @param cx any context
     * @return the display names, one per contact
     * @throws SecurityException     when READ_CONTACTS isn't granted
     * @throws IllegalStateException when the contacts provider returns no cursor
     */
    static List<String> bdaysToday(Context cx) {
        List<String> out = new ArrayList<>();
        Cursor c4 = cx.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Event.START_DATE, ContactsContract.Data.DISPLAY_NAME},
                ContactsContract.Data.MIMETYPE + "=? AND " + ContactsContract.CommonDataKinds.Event.TYPE + "=?",
                new String[]{ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                        Integer.toString(ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)}, null);
        if (c4 == null) {
            throw new IllegalStateException("the contacts provider returned no cursor");
        }
        try {
            while (c4.moveToNext()) {
                String nm = c4.getString(1);
                if (nm != null && today(c4.getString(0)) && !out.contains(nm)) out.add(nm);
            }
        } finally {
            c4.close();
        }
        return out;
    }

    /**
     * Tells if a stored birthday date falls on today's month and day.
     *
     * @param d the stored date, yyyy-MM-dd or --MM-dd
     * @return true when the last five characters hold today's month and day
     */
    private static boolean today(String d) {
        if (d == null) return false;
        String s = d.trim();
        if (s.length() < 5) return false;
        String md = s.substring(s.length() - 5);
        if (md.charAt(2) != '-') return false;
        Calendar c4 = Calendar.getInstance();
        try {
            return Integer.parseInt(md.substring(0, 2)) == c4.get(Calendar.MONTH) + 1
                    && Integer.parseInt(md.substring(3)) == c4.get(Calendar.DAY_OF_MONTH);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * Registers a content observer that clears the cache when a contact changes.
     *
     * @param cx any context
     */
    private static synchronized void watch(Context cx) {
        if (watching) {
            return;
        }
        cx.getApplicationContext().getContentResolver().registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI, true,
                new ContentObserver(new Handler(Looper.getMainLooper())) {
                    /**
                     * Clears the cache when a contact changes.
                     * @param self the flag the framework passes (unused)
                     */
                    @Override
                    public void onChange(boolean self) {
                        CACHE.evictAll();
                    }
                });
        watching = true;
    }
}
