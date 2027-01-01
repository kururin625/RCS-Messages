// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.LocusId;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Posts and updates the message notifications.
 * Each thread has a conversation notification built as a MessagingStyle. A long lived
 * shortcut per thread lets the system treat it as a conversation and show it as a bubble.
 * One group summary sits above the thread notifications. A chat in a folder posts on the
 * folder channels, and the rules of the folder pick the sound.
 */
final class Notify {
    static final String CHANNEL = "messages";
    static final String EXTRA_THREAD = "thread";
    static final String EXTRA_LIST = "list";
    private static final String LATE = "undelivered";
    private static final String TLATE = "late";
    private static final String SIMF = "simfull";
    private static final String AREA = "areamsg";
    private static final String BDAY = "birthday";

    private static final String GROUP = "jj_messages";
    private static final String FGRP = "folders";
    private static final String TAG_SUMMARY = "summary";
    private static final String TAG_THREAD = "thread:";
    private static final int ID = 1;
    private static final String KEY_MID = "mid";
    private static final String KEY_SELF = "self";
    private static final String KEY_SYSTEM = "jj";
    private static final int WHITE = 0xFFFFFFFF;
    private static final int PURPLE = 0xFF9141AC;

    private static final String[] ART_LOGO = {
        "................",
        ".##############.",
        ".##############.",
        ".##############.",
        ".###........###.",
        ".###........###.",
        ".##############.",
        ".###......#####.",
        ".###......#####.",
        ".##############.",
        ".##############.",
        "...........####.",
        "............###.",
        ".............##.",
        "................",
        "................"};
    private static final String[] ART_PERSON = {
        "................",
        "................",
        "......####......",
        ".....######.....",
        ".....######.....",
        ".....######.....",
        "......####......",
        "................",
        "...##########...",
        "..############..",
        "..############..",
        "..############..",
        "..############..",
        "..############..",
        "................",
        "................"};
    private static final String[] ART_REPLY = {
        "................",
        "................",
        "................",
        "................",
        "......##........",
        ".....###........",
        "....####........",
        "...###########..",
        "...###########..",
        "....####........",
        ".....###........",
        "......##........",
        "................",
        "................",
        "................",
        "................"};
    private static final String[] ART_READ = {
        "................",
        "................",
        "................",
        "............##..",
        "...........###..",
        "..........###...",
        "..##.....###....",
        "..###...###.....",
        "...###.###......",
        "....#####.......",
        ".....###........",
        "................",
        "................",
        "................",
        "................",
        "................"};
    private static final String[] ART_COPY = {
        "................",
        "................",
        "..########......",
        "..########......",
        "..########......",
        "..###...........",
        "..###.########..",
        "..###.########..",
        "..###.########..",
        "..###.########..",
        "......########..",
        "......########..",
        "......########..",
        "......########..",
        "................",
        "................"};

    private static final String WORDS =
            "code|otp|pin|passcode|pass code|password|verification|one[- ]?time|2fa|token";
    private static final Pattern CAND = Pattern.compile(
            "(?<![A-Za-z0-9-])(?:[A-Za-z]{1,2}-)?"
            + "(\\d{3}[- ]\\d{3}|\\d{4}[- ]\\d{4}|[A-Za-z0-9]{4,10})(?![A-Za-z0-9])");
    private static final Pattern BEFORE = Pattern.compile(
            "(?is)\\b(?:" + WORDS + ")\\b[^.!?\\n]{0,40}$");
    private static final Pattern AFTER = Pattern.compile(
            "(?is)^(?:\\s*[:,(\\-]\\s*|\\s+)(?:(?:is|was|will be|as)\\s+)?"
            + "(?:(?:your|the|a|my|this)\\s+)?(?:[a-z0-9']+[ -]){0,3}?(?:" + WORDS + ")\\b");
    private static final Pattern STRONG = Pattern.compile(
            "(?i)\\b(?:otp|passcode|pass code|verification|one[- ]?time|2fa|pin|password|token"
            + "|(?:security|login|sign[- ]?in|auth\\w*|confirmation) code)\\b");
    private static final Pattern PROMO = Pattern.compile(
            "(?i)\\bpromo(?:tion|tional)?\\b|\\bcoupon|\\bdiscount|\\bvoucher|\\bredeem"
            + "|%\\s*off|\\boff\\s+(?:your|any|all|orders?)\\b|\\bsave\\s+(?:\\$|up|\\d)");
    private static final Pattern UNIT = Pattern.compile(
            "(?is)^\\s?(?:%|(?:usd|eur|gbp|cad|dollars?|cents|bucks|mb|gb|kb|km|miles?"
            + "|min(?:ute)?s?|hours?|hrs?|days?|am|pm|st|nd|rd|th)\\b)");
    private static final Pattern MONTH = Pattern.compile(
            "(?is)\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?,?\\s+"
            + "(?:\\d{1,2}(?:st|nd|rd|th)?,?\\s+)?$");
    private static final Pattern LEAD = Pattern.compile("(?s).*[=/#$\u20ac\u00a3\u00a5+]\\s?$");
    private static final Pattern DIGIT_DOT = Pattern.compile("(?s).*\\d[.,]$");
    private static final Pattern DIGIT_SEP = Pattern.compile("(?s).*\\d[:/]$");
    private static final Pattern GROUP_BEFORE = Pattern.compile("(?s).*\\d{3}[ -]$");

    /**
     * Not instantiable.
     */
    private Notify() {
    }

    /**
     * Messages (fork): the threads of the chat on screen while the app is in front (the chat and the provider
     * threads it shows), empty for none. Main sets it; {@link #message} skips those threads.
     */
    static volatile long[] OPEN = new long[0];

    /**
     * Posts or updates the conversation notification of one thread with a new incoming message.
     * It pushes the long lived shortcut, rebuilds the message history from the notification
     * the thread already has, and posts the thread notification and the group summary.
     * The call ignores a message whose id the notification already holds. The first folder
     * that holds the chat picks the channel / the silence / no post at all.
     * @param cx     any context
     * @param thread the system thread id
     * @param sender the sender address
     * @param body   the message text
     * @param ts     the message time in milliseconds
     * @param mid    a message id that stops a repeat from posting twice, or null for none
     * @throws IllegalStateException when the contact provider or a contact photo fails to read
     */
    static void message(Context cx, long thread, String sender, String body, long ts, String mid) {
        // Messages (fork): no notification for the chat that's open on screen (it shows the message already)
        for (long o : OPEN) if (o == thread) return;
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        channel(nm);
        Person pe = person(cx, sender);
        String ch = CHANNEL;
        Db db = Db.one(cx);
        boolean gp = db.grp(thread);
        String ti = gp ? roster(cx, db, thread) : pe.getName().toString();
        Db.Fs fs = new Db.Fs(db);
        String[] rs = db.drec(thread);
        int kn = !gp && rs.length == 1 && fs.ctc() && cok(cx) ? Contacts.name(cx, rs[0]) != null ? 1 : 0 : -1;
        Db.Fol f4 = fs.first(fs.kind(thread, gp, rs, kn), thread, 1);
        boolean qt = Db.muo(db.cmu(thread), fs.now);
        if (f4 != null) {
            boolean w4 = f4.word(body);
            if (!w4 && f4.al == 2) return;
            qt = !w4 && (qt || f4.al == 1 || f4.quiet(fs.now) || Db.muo(f4.mu, fs.now));
            ch = fch(cx, f4, qt);
        }
        StatusBarNotification sn = find(nm, thread);
        Notification.MessagingStyle ms = style(sn == null ? null : sn.getNotification().extras, gp ? ti : null, gp);
        if (mid != null) {
            for (Notification.MessagingStyle.Message m4 : ms.getMessages()) {
                if (mid.equals(m4.getExtras().getString(KEY_MID))) {
                    return;
                }
            }
        }
        Notification.MessagingStyle.Message mg = new Notification.MessagingStyle.Message(
                body, ts, pe);
        if (mid != null) {
            mg.getExtras().putString(KEY_MID, mid);
        }
        ms.addMessage(mg);
        shortcut(cx, thread, ti, pe, gp);
        post(cx, nm, thread, ms, true, ch, qt);
    }

    /**
     * Creates the two channels of a folder in the Folders group, or renames them.
     * @param cx any context
     * @param f4 the folder
     * @param q  true to get the id of the silent channel
     * @return the channel id
     */
    static String fch(Context cx, Db.Fol f4, boolean q) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.createNotificationChannelGroup(new NotificationChannelGroup(FGRP, "Folders"));
        NotificationChannel a4 = new NotificationChannel(f4.chn(false), f4.nm,
                NotificationManager.IMPORTANCE_HIGH);
        NotificationChannel b4 = new NotificationChannel(f4.chn(true), f4.nm + " (silent)",
                NotificationManager.IMPORTANCE_LOW);
        for (NotificationChannel c4 : new NotificationChannel[]{a4, b4}) {
            c4.setGroup(FGRP);
            c4.setAllowBubbles(true);
            c4.setDescription("New messages in the " + f4.nm + " folder");
        }
        nm.createNotificationChannels(java.util.Arrays.asList(a4, b4));
        return f4.chn(q);
    }

    /**
     * Deletes the two channels of a folder.
     * @param cx any context
     * @param f4 the folder
     */
    static void fdrop(Context cx, Db.Fol f4) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.deleteNotificationChannel(f4.chn(false));
        nm.deleteNotificationChannel(f4.chn(true));
    }

    /**
     * Finds the current notification of a thread.
     * @param nm     the notification manager
     * @param thread the system thread id
     * @return the notification, or null when the thread has none
     */
    private static StatusBarNotification find(NotificationManager nm, long thread) {
        for (StatusBarNotification sn : nm.getActiveNotifications()) {
            if (sn.getId() == ID && tag(thread).equals(sn.getTag())) {
                return sn;
            }
        }
        return null;
    }

    /**
     * Reposts the thread notification with a message the user sent added to it.
     * It ends the sending state of the Reply action. It does not alert again.
     * @param cx     any context
     * @param thread the system thread id
     * @param text   the text the user sent
     * @param ts     the send time in milliseconds
     */
    static void sent(Context cx, long thread, String text, long ts) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        StatusBarNotification sn = find(nm, thread);
        Notification.MessagingStyle ms = restyle(sn);
        ms.addMessage(text, ts, me());
        post(cx, nm, thread, ms, false, sn == null ? CHANNEL : sn.getNotification().getChannelId(), false);
    }

    /**
     * Reposts the thread notification with the raw send result added as a message.
     * It ends the sending state of the Reply action. It does not alert again.
     * @param cx     any context
     * @param thread the system thread id
     * @param result the text the send call or its exception returned, shown unchanged
     */
    static void failed(Context cx, long thread, String result) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        StatusBarNotification sn = find(nm, thread);
        Notification.MessagingStyle ms = restyle(sn);
        Person sy = new Person.Builder().setKey(KEY_SYSTEM).setName("Messages").build();
        ms.addMessage(result, System.currentTimeMillis(), sy);
        post(cx, nm, thread, ms, false, sn == null ? CHANNEL : sn.getNotification().getChannelId(), false);
    }

    /**
     * Shows / updates / clears the not delivered notification, w/ Bugle's rcs_not_delivered wording.
     * @param cx    any context
     * @param th    the thread a tap opens, or -1 for several chats (a tap opens the chat list)
     * @param who   the contact name / number of the chat
     * @param n     the count of messages not delivered, 0 to clear
     * @param fresh true to post when none shows, false to update a notification that shows
     */
    static void late(Context cx, long th, String who, int n, boolean fresh) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        if (n == 0) {
            nm.cancel(TLATE, ID);
            return;
        }
        boolean up = fresh;
        for (StatusBarNotification sn : nm.getActiveNotifications()) {
            up |= TLATE.equals(sn.getTag());
        }
        if (!up) {
            return;
        }
        nm.createNotificationChannel(new NotificationChannel(LATE, "Message not delivered",
                NotificationManager.IMPORTANCE_DEFAULT));
        Intent in = new Intent(cx, Main.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (th < 0) {
            in.setData(Uri.parse("jj://late/list")).putExtra(EXTRA_LIST, true);
        } else {
            in.setData(Uri.parse("jj://late/" + th)).putExtra(EXTRA_THREAD, th).putExtra(Main.EXTRA_SIG, Main.tsig(cx, th));
        }
        nm.notify(TLATE, ID, new Notification.Builder(cx, LATE)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setContentTitle(n == 1 ? "Message not delivered" : "Messages not delivered")
                .setContentText(th < 0 ? "Recipients may be offline" : who + " may be offline")
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(cx, 0, in,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
    }

    /**
     * Tells the user that the SIM of a line holds no more messages.
     * @param cx any context
     * @param sb the subscription id of the line, or {@code INVALID_SUBSCRIPTION_ID}
     */
    static void simFull(Context cx, int sb) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(SIMF, "SIM storage full",
                NotificationManager.IMPORTANCE_DEFAULT));
        String ln = sb < 0 ? "" : Cid.nz(new Tel(cx, sb).msis);
        nm.notify(SIMF, ID, new Notification.Builder(cx, SIMF)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setContentTitle("SIM storage full")
                .setContentText(ln.isEmpty() ? "Delete messages stored on the SIM to receive more."
                        : "Delete messages stored on the SIM of " + ln + " to receive more.")
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(cx, 0,
                        new Intent(cx, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                .setData(Uri.parse("jj://simfull/" + sb)),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
    }

    /**
     * Posts a quiet notice for a normal cell broadcast.
     * @param cx     any context
     * @param serial the broadcast serial number, used as the notification id
     * @param body   the broadcast text
     */
    static void area(Context cx, int serial, String body) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(AREA, "Area messages",
                NotificationManager.IMPORTANCE_LOW));
        nm.notify(AREA, serial, new Notification.Builder(cx, AREA)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setContentTitle("Area message")
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build());
    }

    /**
     * Posts a reminder of the saved contacts whose birthday is today.
     * @param cx    any context
     * @param names the contact display names
     */
    static void bday(Context cx, List<String> names) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(BDAY, "Birthdays",
                NotificationManager.IMPORTANCE_DEFAULT));
        boolean one = names.size() == 1;
        String tx = one ? names.get(0) + " has a birthday today"
                : String.join(", ", names) + " have a birthday today";
        nm.notify(BDAY, 1, new Notification.Builder(cx, BDAY)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setContentTitle(one ? "Birthday today" : "Birthdays today")
                .setContentText(tx)
                .setStyle(new Notification.BigTextStyle().bigText(tx))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(cx, 0,
                        new Intent(cx, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
    }

    /**
     * Removes the notification of one thread. It removes the group summary too when no
     * thread notification remains.
     * @param cx     any context
     * @param thread the system thread id
     */
    static void clear(Context cx, long thread) {
        NotificationManager nm = cx.getSystemService(NotificationManager.class);
        nm.cancel(tag(thread), ID);
        for (StatusBarNotification sn : nm.getActiveNotifications()) {
            String tg = sn.getTag();
            if (tg != null && tg.startsWith(TAG_THREAD) && !tg.equals(tag(thread))) {
                return;
            }
        }
        nm.cancel(TAG_SUMMARY, ID);
    }

    /**
     * Returns the id of the long lived shortcut that belongs to a thread.
     * @param thread the system thread id
     * @return the shortcut id, which is also the locus id and the bubble shortcut id
     */
    static String shortcutId(long thread) {
        return "thread-" + thread;
    }

    /**
     * Finds a one time code in a message text.
     * A code is 4 to 10 digits, a group of 3 and 3 or 4 and 4 digits split by a space or
     * hyphen, or 4 to 10 upper case letters and digits with at least one of each. A one or
     * two letter prefix and hyphen, as in G-482913, is not part of the code. The code must
     * sit next to a word such as code, OTP, PIN, passcode, password, verification or token.
     * The scan skips a number that looks like a phone number, a date, a time, an amount, a
     * quantity with a unit, an order number or a link part. A text that reads as a promo
     * and holds no strong code word gives no code.
     * @param body the message text, null gives null
     * @return the code with separators removed, or null when the text holds none
     */
    static String otp(String body) {
        if (body == null || (PROMO.matcher(body).find() && !STRONG.matcher(body).find())) {
            return null;
        }
        String r4 = scan(body, true);
        return r4 != null ? r4 : scan(body, false);
    }

    /**
     * Runs one pass over the code candidates of a text.
     * @param t    the message text
     * @param lead true to need a code word before the candidate, false to need one after it
     * @return the first accepted code, or null
     */
    private static String scan(String t, boolean lead) {
        Matcher m4 = CAND.matcher(t);
        while (m4.find()) {
            String d4 = m4.group(1).replaceAll("[- ]", "");
            if (!shape(d4) || !quiet(t, m4, d4)) {
                continue;
            }
            int s4 = m4.start(1);
            int e4 = m4.end(1);
            if (lead) {
                if (BEFORE.matcher(t.substring(Math.max(0, s4 - 60), s4)).find()) {
                    return d4;
                }
            } else if (AFTER.matcher(t.substring(e4, Math.min(t.length(), e4 + 60)))
                    .lookingAt()) {
                return d4;
            }
        }
        return null;
    }

    /**
     * Tests the characters of a candidate.
     * @param d4 the candidate without separators
     * @return true when it has a digit and, if it has a letter, reads as a code
     */
    private static boolean shape(String d4) {
        if (!d4.matches(".*\\d.*")) {
            return false;
        }
        if (d4.matches(".*[A-Za-z].*")) {
            return d4.equals(d4.toUpperCase())
                    && !d4.matches("\\d+[A-Z]{1,3}") && !d4.matches("[A-Z]{4,}\\d{1,3}");
        }
        return !d4.matches("[2-9]\\d{2}[2-9]\\d{6}");
    }

    /**
     * Tests the text around a candidate for phone, date, time, amount, unit and link signs.
     * @param t  the message text
     * @param m4 the matcher that holds the candidate
     * @param d4 the candidate without separators
     * @return true when nothing around the candidate rejects it
     */
    private static boolean quiet(String t, Matcher m4, String d4) {
        String bf = t.substring(Math.max(0, m4.start() - 60), m4.start());
        String af = t.substring(m4.end(1), Math.min(t.length(), m4.end(1) + 60));
        if (LEAD.matcher(bf).matches() || DIGIT_DOT.matcher(bf).matches()
                || DIGIT_SEP.matcher(bf).matches() || MONTH.matcher(bf).find()
                || af.matches("(?s)^[.,]\\d.*") || af.matches("(?s)^-\\d.*")
                || af.matches("(?s)^[:/]\\d.*") || UNIT.matcher(af).find()) {
            return false;
        }
        boolean gr = m4.group(1).length() != d4.length();
        return !GROUP_BEFORE.matcher(bf).matches() && !(gr && af.matches("(?s)^[ -]\\d.*"));
    }

    /**
     * Creates the messages channel. A repeat call keeps the user settings of the channel.
     * @param nm the notification manager
     */
    private static void channel(NotificationManager nm) {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Messages",
                NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("New SMS, MMS and RCS messages");
        ch.setAllowBubbles(true);
        nm.createNotificationChannel(ch);
    }

    /**
     * Builds the MessagingStyle for a thread and fills it with the messages from its current notification.
     * @param xs    the extras from the current notification, or null when there's none
     * @param title the conversation title, or null for a one to one thread
     * @param group true for a group conversation
     * @return the style with the earlier messages already added
     */
    private static Notification.MessagingStyle style(Bundle xs, CharSequence title, boolean group) {
        Notification.MessagingStyle ms = new Notification.MessagingStyle(me());
        ms.setConversationTitle(title);
        ms.setGroupConversation(group);
        Parcelable[] ar = xs == null ? null : xs.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (ar != null) {
            for (Notification.MessagingStyle.Message m4
                    : Notification.MessagingStyle.Message.getMessagesFromBundleArray(ar)) {
                ms.addMessage(m4);
            }
        }
        return ms;
    }

    /**
     * Builds the style for a thread from the title and group flag of its current notification.
     * @param sn the current notification, or null when the thread has none
     * @return the style with the earlier messages added, empty when the thread has none
     */
    private static Notification.MessagingStyle restyle(StatusBarNotification sn) {
        if (sn == null) {
            return style(null, null, false);
        }
        Bundle xs = sn.getNotification().extras;
        return style(xs, xs.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE),
                xs.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION));
    }

    /**
     * Builds and posts the thread notification, then the group summary.
     * The Copy action shows when the newest incoming message holds a code.
     * @param cx     any context
     * @param nm     the notification manager
     * @param thread the system thread id
     * @param ms     the style that holds the full message list, which has at least one message
     * @param alert  true to alert, false to update in silence
     * @param ch     the channel of the thread notification, a folder channel alerts by itself
     * @param qt     true to keep the summary silent, for a muted chat on {@code CHANNEL}
     */
    private static void post(Context cx, NotificationManager nm, long thread,
            Notification.MessagingStyle ms, boolean alert, String ch, boolean qt) {
        boolean fo = !CHANNEL.equals(ch);
        String sid = shortcutId(thread);
        List<Notification.MessagingStyle.Message> ls = ms.getMessages();
        String cd = null;
        for (int n4 = ls.size() - 1; n4 >= 0; n4--) {
            Person sp = ls.get(n4).getSenderPerson();
            if (sp != null && !KEY_SELF.equals(sp.getKey()) && !KEY_SYSTEM.equals(sp.getKey())) {
                cd = otp(String.valueOf(ls.get(n4).getText()));
                break;
            }
        }
        Bundle ex = new Bundle();
        ex.putLong(EXTRA_THREAD, thread);
        Notification.Builder b4 = new Notification.Builder(cx, ch)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setStyle(ms)
                .setShortcutId(sid)
                .setLocusId(new LocusId(sid))
                .setGroup(GROUP)
                .setGroupAlertBehavior(fo ? Notification.GROUP_ALERT_CHILDREN : Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(!alert)
                .setAutoCancel(true)
                .setWhen(ls.get(ls.size() - 1).getTimestamp())
                .setShowWhen(true)
                .addExtras(ex)
                .setContentIntent(PendingIntent.getActivity(cx, 0,
                        new Intent(cx, Main.class)
                                .setData(Uri.parse("jj://n/" + thread + "/open"))
                                .putExtra(EXTRA_THREAD, thread)
                                .putExtra(Main.EXTRA_SIG, Main.tsig(cx, thread))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setBubbleMetadata(new Notification.BubbleMetadata.Builder(sid)
                        .setDesiredHeight(600).build());
        // Messages (fork): Android puts its own copy chip for a code right under the message, so the app's
        // Copy action only doubled it
        if (cd != null && !You.on) {
            b4.addAction(new Notification.Action.Builder(
                    You.icon(cx, "copy", WHITE), "Copy " + cd,
                    receiver(cx, thread, NotifyActions.COPY, cd, false)).build());
        }
        b4.addAction(new Notification.Action.Builder(
                You.icon(cx, "reply", WHITE), "Reply",
                receiver(cx, thread, NotifyActions.REPLY, null, true))
                .addRemoteInput(new RemoteInput.Builder(NotifyActions.KEY_REPLY)
                        .setLabel("Reply").build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .setAllowGeneratedReplies(true).build());
        b4.addAction(new Notification.Action.Builder(
                You.icon(cx, "read", WHITE), "Mark as read",
                receiver(cx, thread, NotifyActions.READ, null, false))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build());
        nm.notify(tag(thread), ID, b4.build());
        nm.notify(TAG_SUMMARY, ID, new Notification.Builder(cx, CHANNEL)
                .setSmallIcon(Icon.createWithResource(cx, R.drawable.ic_msg_notif))
                .setColor(PURPLE)
                .setContentTitle("Messages")
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(fo || qt ? Notification.GROUP_ALERT_CHILDREN : Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(!alert)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(cx, 0,
                        new Intent(cx, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
    }

    /**
     * Builds the broadcast pending intent of one action. An explicit component and a data
     * uri that names the thread and the action keep the intents of each thread apart.
     * @param cx      any context
     * @param thread  the system thread id
     * @param act     the action string of the intent
     * @param code    the code to copy, or null
     * @param mutable true for the Reply action, which needs a mutable intent
     * @return the pending intent
     */
    private static PendingIntent receiver(Context cx, long thread, String act, String code,
            boolean mutable) {
        Intent it = new Intent(cx, NotifyActions.class).setAction(act)
                .setData(Uri.parse("jj://n/" + thread + "/" + act))
                .putExtra(EXTRA_THREAD, thread);
        if (code != null) {
            it.putExtra(NotifyActions.EXTRA_CODE, code);
        }
        return PendingIntent.getBroadcast(cx, 0, it, PendingIntent.FLAG_UPDATE_CURRENT
                | (mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE));
    }

    /**
     * Publishes the long lived dynamic shortcut of a thread.
     * The shortcut opens Main with the thread extra. Its id is the notification shortcut id.
     * @param cx     any context
     * @param thread the system thread id
     * @param title  the short label
     * @param pe     the sender, used as the shortcut person and icon
     * @param group  true for a group thread, which gets no single person
     */
    private static void shortcut(Context cx, long thread, String title, Person pe,
            boolean group) {
        String sid = shortcutId(thread);
        ShortcutInfo.Builder sb = new ShortcutInfo.Builder(cx, sid)
                .setShortLabel(title)
                .setLongLived(true)
                .setIntent(new Intent(cx, Main.class).setAction(Intent.ACTION_VIEW)
                        .putExtra(EXTRA_THREAD, thread)
                        .putExtra(Main.EXTRA_SIG, Main.tsig(cx, thread)))
                .setLocusId(new LocusId(sid))
                .setIcon(adaptive(cx, pe))
                .setCategories(Collections.singleton(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION));
        if (!group) {
            sb.setPerson(pe);
        }
        cx.getSystemService(ShortcutManager.class).pushDynamicShortcut(sb.build());
    }

    /**
     * Messages (fork): redraws the icons of the conversation shortcuts an older build published (they keep
     * their old square pixel icons until the chat gets a new message) and adds the Start chat shortcut.
     * Runs once per build; call it off the main thread.
     * @param cx any context
     */
    static void refresh(Context cx) {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF, 0);
        String ver = Info.ver(cx) + "|icons6";
        if (ver.equals(sp.getString("scver", ""))) return;
        ShortcutManager sm = cx.getSystemService(ShortcutManager.class);
        if (sm == null) return;
        Db db = Db.one(cx);
        java.util.List<ShortcutInfo> up = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ShortcutInfo si : sm.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC | ShortcutManager.FLAG_MATCH_PINNED
                | ShortcutManager.FLAG_MATCH_CACHED)) {
            if (!si.getId().startsWith("thread-") || !seen.add(si.getId()) || si.getIntent() == null) continue;
            long th = si.getIntent().getLongExtra(EXTRA_THREAD, 0);
            if (th == 0) continue;
            try {
                boolean gp = db.grp(th);
                String[] rs = db.drec(th);
                Icon ic;
                if (!gp && rs.length == 1) {
                    ic = adaptive(cx, person(cx, rs[0]));
                } else {
                    CharSequence lb = si.getShortLabel();
                    ic = You.contactIcon(cx, lb == null ? null : lb.toString(), lb == null ? "" : "group:" + lb, null, true);
                }
                ShortcutInfo.Builder b = new ShortcutInfo.Builder(cx, si.getId()).setIcon(ic);
                if (si.getShortLabel() != null) b.setShortLabel(si.getShortLabel());
                b.setIntent(si.getIntent());
                up.add(b.build());
            } catch (RuntimeException ex) {
                RcsClient.p("shortcut refresh of " + si.getId() + " failed: " + ex);
            }
        }
        try {
            if (!up.isEmpty()) sm.updateShortcuts(up);
            sm.pushDynamicShortcut(new ShortcutInfo.Builder(cx, "new-chat")
                    .setShortLabel("Start chat")
                    .setLongLabel("Start a new conversation")
                    .setIcon(You.actionIcon(cx, "chat"))
                    .setIntent(new Intent(cx, Main.class).setAction(Main.ACTION_NEW_CHAT)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    .setRank(0)
                    .build());
            sp.edit().putString("scver", ver).apply();
            RcsClient.p("shortcuts: redrew " + up.size() + " conversation icon(s), Start chat added");
        } catch (RuntimeException ex) {
            RcsClient.p("shortcut refresh failed: " + ex);
        }
    }

    /**
     * Messages (fork): the launcher shortcut icon of a person, as an adaptive bitmap the launcher masks.
     * @param cx any context
     * @param pe the person (key = address)
     * @return the icon, the person's own icon when the photo can't be read
     */
    private static Icon adaptive(Context cx, Person pe) {
        String ad = pe.getKey();
        if (ad == null) return pe.getIcon();
        try {
            Uri u4 = cok(cx) ? Contacts.photo(cx, ad) : null;
            Bitmap bm = null;
            if (u4 != null) {
                try (InputStream in4 = cx.getContentResolver().openInputStream(u4)) {
                    bm = BitmapFactory.decodeStream(in4);
                }
            }
            return You.contactIcon(cx, cok(cx) ? Contacts.name(cx, ad) : null, ad, bm, true);
        } catch (IOException | RuntimeException e4) {
            return pe.getIcon();
        }
    }

    /**
     * Builds the Person of a sender with the contact name and photo.
     * @param cx     any context
     * @param sender the sender address
     * @return the person, keyed by the address, named by the contact or by the address (no contact lookup w/o READ_CONTACTS)
     * @throws IllegalStateException when the contact provider or the photo fails to read
     */
    private static Person person(Context cx, String sender) {
        String nm = cok(cx) ? Contacts.name(cx, sender) : null;
        Person.Builder pb = new Person.Builder().setKey(sender)
                .setName(nm == null ? Contacts.fmt(sender) : nm).setIcon(face(cx, sender));
        if (sender.matches("\\+?[0-9()\\- .]{3,}")) {
            pb.setUri("tel:" + Uri.encode(sender));
        }
        return pb.build();
    }

    /**
     * Loads the contact photo of a sender, or draws the plain avatar when the sender has none.
     * @param cx     any context
     * @param sender the sender address
     * @return the icon, the plain avatar w/o READ_CONTACTS or when the photo doesn't open
     */
    private static Icon face(Context cx, String sender) {
        if (cok(cx)) {
            // Messages (fork): a photo that won't open (a missing or broken file) must not crash the app when that
            // person texts: the small photo is next, then the letter avatar
            for (Uri u4 : new Uri[]{Contacts.photo(cx, sender), Contacts.thumb(cx, sender)}) {
                if (u4 == null) continue;
                try (InputStream in4 = cx.getContentResolver().openInputStream(u4)) {
                    Bitmap bm = BitmapFactory.decodeStream(in4);
                    if (bm != null) return You.contactIcon(cx, null, sender, bm);
                    RcsClient.p("notify: contact photo " + u4 + " doesn't decode");
                } catch (IOException | RuntimeException e4) {
                    RcsClient.p("notify: contact photo " + u4 + " doesn't open: " + e4);
                }
            }
        }
        return You.contactIcon(cx, cok(cx) ? Contacts.name(cx, sender) : null, sender, null);
    }

    /**
     * Builds the title of a group thread from the contact names of its members.
     * @param cx     any context
     * @param db     an open message store
     * @param thread the system thread id
     * @return the member names joined by a comma and a space, formatted numbers w/o READ_CONTACTS
     */
    private static String roster(Context cx, Db db, long thread) {
        String[] pe = db.drec(thread);
        String[] nm = new String[pe.length];
        boolean ok = cok(cx);
        for (int n4 = 0; n4 < pe.length; n4++) {
            String c4 = ok ? Contacts.name(cx, pe[n4]) : null;
            nm[n4] = c4 == null ? Contacts.fmt(pe[n4]) : c4;
        }
        return nm.length == 0 ? Db.GCHAT : String.join(", ", nm);
    }

    /**
     * Builds the Person that stands for the user.
     * @return the person with the key self
     */
    private static Person me() {
        return new Person.Builder().setKey(KEY_SELF).setName("You").build();
    }

    /**
     * Checks the READ_CONTACTS grant.
     * @param cx any context
     * @return true when the app holds READ_CONTACTS
     */
    private static boolean cok(Context cx) {
        return cx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Returns the notification tag of a thread.
     * @param thread the system thread id
     * @return the tag
     */
    private static String tag(long thread) {
        return TAG_THREAD + thread;
    }

    /**
     * Draws a 16 by 16 pixel art mask as a bitmap. Each art cell becomes a square of whole
     * pixels, so the edges stay hard.
     * @param rs 16 rows of 16 characters, where # marks a filled cell
     * @param sc the whole number scale of one cell
     * @param fg the color of a filled cell, fully opaque
     * @param bg the color of an empty cell, 0 for fully transparent
     * @return the bitmap
     */
    private static Bitmap art(String[] rs, int sc, int fg, int bg) {
        int w4 = 16 * sc;
        int[] px = new int[w4 * w4];
        for (int y4 = 0; y4 < w4; y4++) {
            for (int x4 = 0; x4 < w4; x4++) {
                px[y4 * w4 + x4] = rs[y4 / sc].charAt(x4 / sc) == '#' ? fg : bg;
            }
        }
        return Bitmap.createBitmap(px, w4, w4, Bitmap.Config.ARGB_8888);
    }
}
