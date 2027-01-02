// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
// Messages (fork): finds messages, photos and links in all chats.
package dev.oddbyte.jivingjibe;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Messages (fork): searches the phone's SMS and MMS store and the app's own encrypted messages. It only reads, and
 * nothing leaves the phone. Call it on a worker thread.
 */
final class MessageSearch {
    /** The most messages one search gives back. */
    static final int MOST_MESSAGES = 200;
    /** The most photos and the most links one search looks through. */
    private static final int MOST_MEDIA = 400;
    private static final int MOST_WORDS = 6;
    private static final Uri MMS = Uri.parse("content://mms");
    private static final Uri MMS_PARTS = Uri.parse("content://mms/part");
    private static final Pattern WEB_LINK = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

    /** One message that was found. */
    static final class Found {
        /** The chat it's in. */
        final long chat;
        /** Where it is in the chat, as {@link Db#mkey} gives it. */
        final long[] place;
        final String text;
        final boolean mine;
        /** The photo, or null. */
        final Uri photo;
        /** The web address, or null. */
        final String link;

        Found(long chat, long[] place, String text, boolean mine, Uri photo, String link) {
            this.chat = chat;
            this.place = place;
            this.text = text;
            this.mine = mine;
            this.photo = photo;
            this.link = link;
        }

        long time() {
            return place[0];
        }
    }

    private final Db db;
    private final ContentResolver resolver;
    /** Which chat shows a phone thread, for the threads that belong to an encrypted chat. */
    private final Map<Long, Long> chatOfThread = new HashMap<>();
    /** The messages that are only a reaction to another one. */
    private final Set<String> reactions;

    MessageSearch(Context cx, Db db) {
        this.db = db;
        resolver = cx.getContentResolver();
        for (Map.Entry<String, String> entry : db.kvm("pxr:").entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
            chatOfThread.put(Long.parseLong(entry.getKey().substring(4)), Long.parseLong(entry.getValue()));
        }
        reactions = new java.util.HashSet<>();
        for (Map.Entry<String, String> entry : db.kvm("rx:").entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) reactions.add(entry.getKey().substring(3));
        }
    }

    /** Splits what was typed into the words to look for. */
    static List<String> words(String typed) {
        LinkedHashSet<String> words = new LinkedHashSet<>();
        for (String word : typed.trim().split("\\s+")) if (!word.isEmpty() && words.size() < MOST_WORDS) words.add(word);
        return new ArrayList<>(words);
    }

    /** Tells if a text holds every word, upper or lower case. */
    static boolean holdsAll(String text, List<String> words) {
        for (String word : words) if (indexOf(text, word, 0) < 0) return false;
        return true;
    }

    /** Finds a word in a text, upper or lower case, and gives its place or -1. */
    static int indexOf(String text, String word, int from) {
        for (int at = Math.max(0, from); at + word.length() <= text.length(); at++) {
            if (text.regionMatches(true, at, word, 0, word.length())) return at;
        }
        return -1;
    }

    /**
     * Finds the messages that hold every word, newest first.
     * @param words the words, at least one
     */
    List<Found> messages(List<String> words) {
        return texts(words, MOST_MESSAGES);
    }

    /** Lists the newest messages with a web link, newest first. */
    List<Found> links() {
        ArrayList<Found> links = new ArrayList<>();
        for (Found message : texts(Collections.singletonList("http"), MOST_MEDIA)) {
            Matcher matcher = WEB_LINK.matcher(message.text);
            if (!matcher.find()) continue;
            String link = matcher.group().replaceAll("[.,;:!?)\\]}'\u201d]+$", "");
            if (Cid.nz(Uri.parse(link).getHost()).isEmpty()) continue;
            links.add(new Found(message.chat, message.place, message.text, message.mine, null, link));
        }
        return links;
    }

    /** Lists the newest photos, newest first. The text of each is its caption. */
    List<Found> photos() {
        LinkedHashMap<Long, Long> messageOfPart = new LinkedHashMap<>();
        try (Cursor parts = resolver.query(MMS_PARTS, new String[]{"_id", "mid"}, "ct LIKE 'image/%'", null, "_id DESC LIMIT " + MOST_MEDIA)) {
            while (parts != null && parts.moveToNext()) messageOfPart.put(parts.getLong(0), parts.getLong(1));
        }
        Set<Long> ids = new LinkedHashSet<>(messageOfPart.values());
        Map<Long, String> captions = new HashMap<>();
        for (String some : idLists(ids)) {
            try (Cursor parts = resolver.query(MMS_PARTS, new String[]{"mid", "text"}, "ct='text/plain' AND mid IN (" + some + ")", null, null)) {
                while (parts != null && parts.moveToNext()) captions.merge(parts.getLong(0), clean(parts.getString(1)), (a, b) -> a + " " + b);
            }
        }
        Map<Long, Found> messages = mmsMessages(ids, captions);
        ArrayList<Found> photos = new ArrayList<>();
        for (Map.Entry<Long, Long> part : messageOfPart.entrySet()) {
            Found message = messages.get(part.getValue());
            if (message == null) continue;
            photos.add(new Found(message.chat, message.place, message.text, message.mine, Uri.withAppendedPath(MMS_PARTS, part.getKey().toString()), null));
        }
        newestFirst(photos);
        return photos;
    }

    private List<Found> texts(List<String> words, int most) {
        ArrayList<Found> found = new ArrayList<>();
        ArrayList<String> values = new ArrayList<>();
        String bodyMatches = matches("body", words, values);
        String[] bodyValues = values.toArray(new String[0]);
        try (Cursor sms = resolver.query(Telephony.Sms.CONTENT_URI, new String[]{"_id", "thread_id", "date", "body", "type"},
                bodyMatches + " AND type<>" + Telephony.Sms.MESSAGE_TYPE_DRAFT, bodyValues, "date DESC LIMIT " + most)) {
            while (sms != null && sms.moveToNext()) {
                if (reactions.contains("m:" + sms.getLong(0))) continue;
                found.add(new Found(chat(sms.getLong(1)), new long[]{sms.getLong(2), 0, sms.getLong(0)}, clean(sms.getString(3)),
                        sms.getInt(4) != Telephony.Sms.MESSAGE_TYPE_INBOX, null, null));
            }
        }
        values.clear();
        String partMatches = matches("text", words, values);
        LinkedHashMap<Long, String> mmsTexts = new LinkedHashMap<>();
        try (Cursor parts = resolver.query(MMS_PARTS, new String[]{"mid", "text"}, "ct='text/plain' AND " + partMatches,
                values.toArray(new String[0]), "_id DESC LIMIT " + most)) {
            while (parts != null && parts.moveToNext()) mmsTexts.putIfAbsent(parts.getLong(0), clean(parts.getString(1)));
        }
        found.addAll(mmsMessages(mmsTexts.keySet(), mmsTexts).values());
        try (Cursor own = db.getReadableDatabase().query("local_msg", new String[]{"rowid", "tid", "ts", "body", "outgoing"},
                bodyMatches, bodyValues, null, null, "ts DESC", Integer.toString(most))) {
            while (own.moveToNext()) {
                if (reactions.contains("l:" + own.getLong(0))) continue;
                found.add(new Found(own.getLong(1), new long[]{own.getLong(2), 2, own.getLong(0)}, clean(own.getString(3)), own.getInt(4) != 0, null, null));
            }
        }
        newestFirst(found);
        return found.size() > most ? new ArrayList<>(found.subList(0, most)) : found;
    }

    /** Reads which chat MMS and RCS file messages are in, and when they came. */
    private Map<Long, Found> mmsMessages(Collection<Long> ids, Map<Long, String> texts) {
        Map<Long, Found> messages = new HashMap<>();
        for (String some : idLists(ids)) {
            try (Cursor mms = resolver.query(MMS, new String[]{"_id", "thread_id", "date", "msg_box"},
                    "msg_box<>" + Telephony.Mms.MESSAGE_BOX_DRAFTS + " AND _id IN (" + some + ")", null, null)) {
                while (mms != null && mms.moveToNext()) {
                    long id = mms.getLong(0);
                    if (reactions.contains("n:" + id)) continue;
                    messages.put(id, new Found(chat(mms.getLong(1)), new long[]{mms.getLong(2) * 1000L, 1, id}, Cid.nz(texts.get(id)),
                            mms.getInt(3) != Telephony.Mms.MESSAGE_BOX_INBOX, null, null));
                }
            }
        }
        return messages;
    }

    private long chat(long thread) {
        return chatOfThread.getOrDefault(thread, thread);
    }

    /** Joins ids for a query, not too many at once. */
    private static List<String> idLists(Collection<Long> ids) {
        ArrayList<String> lists = new ArrayList<>();
        StringBuilder list = new StringBuilder();
        int count = 0;
        for (long id : ids) {
            list.append(list.length() == 0 ? "" : ",").append(id);
            if (++count % 200 != 0) continue;
            lists.add(list.toString());
            list.setLength(0);
        }
        if (list.length() > 0) lists.add(list.toString());
        return lists;
    }

    /**
     * Builds the part of a query that asks for every word in a column. The database only ignores upper and lower case
     * in plain English letters, so a word with other letters is asked for in each spelling.
     * @param column the column
     * @param words  the words
     * @param values gets the values for the query
     */
    private static String matches(String column, List<String> words, List<String> values) {
        ArrayList<String> all = new ArrayList<>();
        for (String word : words) {
            LinkedHashSet<String> spellings = new LinkedHashSet<>();
            spellings.add(word);
            if (!word.matches("\\p{ASCII}*")) {
                String lower = word.toLowerCase(Locale.ROOT);
                spellings.add(lower);
                spellings.add(word.toUpperCase(Locale.ROOT));
                int first = lower.offsetByCodePoints(0, 1);
                spellings.add(lower.substring(0, first).toUpperCase(Locale.ROOT) + lower.substring(first));
            }
            ArrayList<String> any = new ArrayList<>();
            for (String spelling : spellings) {
                any.add(column + " LIKE ? ESCAPE '\\'");
                values.add("%" + spelling.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
            }
            all.add("(" + String.join(" OR ", any) + ")");
        }
        return "(" + String.join(" AND ", all) + ")";
    }

    /** Takes out the invisible marks some phones put into reaction texts. */
    private static String clean(String text) {
        return Cid.nz(text).replaceAll("[\u200a\u200b]", "");
    }

    private static void newestFirst(List<Found> found) {
        found.sort((a, b) -> Long.compare(b.time(), a.time()));
    }
}
