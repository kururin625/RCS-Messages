// SPDX-License-Identifier: GPL-2.0-or-later
// Messages (fork): managing RCS group chats (leave, add people, remove people, rename)
// and showing what other members do ("Alex left", "Sam added Priya").
package dev.oddbyte.jivingjibe;

import android.content.Context;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Plain (not end-to-end encrypted) RCS group chats, through Google's Jibe "Group" service.
 *
 * <h2>Requests we send</h2>
 * All go to google.internal.communications.instantmessaging.v1.Group:
 * <ul>
 *   <li>AddGroupUsers: 1 request header, 2 group id, 3 the people to add (repeated)</li>
 *   <li>KickGroupUsers: 1 request header, 2 group id, 3 the people to remove (repeated).
 *       Leaving a group is removing yourself, the same way Google Messages does it.</li>
 *   <li>ChangeGroupProfile: 1 request header, 2 group id, 4 profile, where the profile holds the name as
 *       9 subject = {1 content type "text/plain; charset=utf-8", 2 the name as bytes}</li>
 * </ul>
 *
 * <h2>Updates the server sends us</h2>
 * An inbox message of type 5 (group) carries a "group message" in its payload (field 12). It holds one of:
 * 105 group created, 106 people added, 107 people removed, 108 name changed.
 * Each of those holds: 1 who did it, 2 when, 3 the group's current info, and then
 * 4 the people added / removed (106, 107) or the new profile (108), and 8 "who did it is hidden" (107).
 * The group's current info holds: 1 group id, 2 profile (1 name, 13 subject), 6 the members (each 1 id, 2 role).
 *
 * <h2>What we store</h2>
 * <ul>
 *   <li>{@code ge:<group id>}: the group's events, one per line:
 *       {@code time TAB kind TAB who did it TAB people (comma separated) TAB new name}.
 *       {@link #ME} stands for a number of this phone.</li>
 *   <li>{@code gl:<group id>} = 1 while this phone isn't in the group (it left or was removed).</li>
 * </ul>
 */
final class GroupChat {
    /** The content type of a plain text group name. */
    static final String NAME_CONTENT_TYPE = "text/plain; charset=utf-8";

    /** Stands for this phone's own number in stored events. */
    static final String ME = "me";

    /** How many events we keep per group. */
    private static final int EVENTS_KEPT = 300;

    /** Event kinds, as stored. */
    static final String CREATED = "created", ADDED = "added", LEFT = "left", REMOVED = "removed", RENAMED = "renamed";

    private GroupChat() {
    }

    /** Something that happened in a group, e.g. "Alex left". */
    static final class Event {
        /** When it happened, in milliseconds. */
        final long time;
        /** One of {@link #CREATED}, {@link #ADDED}, {@link #LEFT}, {@link #REMOVED}, {@link #RENAMED}. */
        final String kind;
        /** Who did it: a number, {@link #ME}, or empty when the server doesn't say. */
        final String doneBy;
        /** Who it was done to: numbers and/or {@link #ME}. */
        final String[] people;
        /** The new group name, for {@link #RENAMED}. */
        final String newName;

        Event(long time, String kind, String doneBy, String[] people, String newName) {
            this.time = time;
            this.kind = kind;
            this.doneBy = doneBy;
            this.people = people;
            this.newName = newName;
        }
    }

    // ---- Requests ------------------------------------------------------------------------------------------

    /**
     * Picks which of this phone's numbers is in a group: the one that made the group, else one that's in the
     * stored member list, else the first number that's set up.
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @return the number, in E.164
     * @throws IOException when no number is set up for RCS
     */
    static String ownNumberInGroup(Context context, Db db, long thread) throws IOException {
        String creator = db.gv("rgl:" + thread);
        if (!creator.isEmpty()) return creator;
        List<String> members = Arrays.asList(db.gmem(RcsClient.gidt(db, thread)));
        String firstNumber = "";
        for (Tel line : RcsClient.lns(context)) {
            if (line.msis.isEmpty()) continue;
            if (members.contains(line.msis)) return line.msis;
            if (firstNumber.isEmpty()) firstNumber = line.msis;
        }
        if (firstNumber.isEmpty()) throw new IOException("no number on this phone is set up for RCS");
        return firstNumber;
    }

    /**
     * Adds people to a group.
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @param numbers the people to add, in E.164
     * @throws IOException when the chat isn't an RCS group, RCS isn't set up, or the server says no
     */
    static void addPeople(Context context, Db db, long thread, String... numbers) throws IOException {
        String groupId = sendMemberChange(context, db, thread, true, numbers);
        LinkedHashSet<String> members = new LinkedHashSet<>(Arrays.asList(db.gmem(groupId)));
        members.addAll(Arrays.asList(numbers));
        db.gadd(groupId, true, members.toArray(new String[0]));
        saveEvent(db, groupId, new Event(System.currentTimeMillis(), ADDED, ME, numbers, ""));
        Db.fire();
    }

    /**
     * Removes one person from a group.
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @param number  the person to remove, in E.164
     * @throws IOException when the chat isn't an RCS group, RCS isn't set up, or the server says no
     */
    static void removePerson(Context context, Db db, long thread, String number) throws IOException {
        String groupId = sendMemberChange(context, db, thread, false, number);
        LinkedHashSet<String> members = new LinkedHashSet<>(Arrays.asList(db.gmem(groupId)));
        members.remove(number);
        db.gadd(groupId, true, members.toArray(new String[0]));
        saveEvent(db, groupId, new Event(System.currentTimeMillis(), REMOVED, ME, new String[]{number}, ""));
        Db.fire();
    }

    /**
     * Leaves a group (removes this phone's own number from it).
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @throws IOException when the chat isn't an RCS group, RCS isn't set up, or the server says no
     */
    static void leave(Context context, Db db, long thread) throws IOException {
        String ownNumber = ownNumberInGroup(context, db, thread);
        // Leaving an encrypted group goes without Google's "remove me" proposal for now (untested), and this
        // phone forgets the group's encryption afterwards
        String groupId = sendPlainMemberChange(context, db, thread, "KickGroupUsers", ownNumber);
        EncryptedGroupChat.forget(db, ownNumber, groupId);
        db.sv("gl:" + groupId, "1");
        saveEvent(db, groupId, new Event(System.currentTimeMillis(), LEFT, ME, new String[]{ME}, ""));
        Db.fire();
    }

    /**
     * Sends AddGroupUsers or KickGroupUsers. In an end-to-end encrypted group the request also carries the
     * encryption change (see {@link EncryptedGroupChat}, untested).
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @param add     true to add the numbers, false to remove them
     * @param numbers the people, in E.164
     * @return the group id
     * @throws IOException when the chat isn't an RCS group, RCS isn't set up, or the server says no
     */
    private static String sendMemberChange(Context context, Db db, long thread, boolean add, String... numbers)
            throws IOException {
        String groupId = groupIdOf(db, thread);
        String ownNumber = ownNumberInGroup(context, db, thread);
        String method = add ? "AddGroupUsers" : "KickGroupUsers";
        if (!EncryptedGroupChat.isEncrypted(context, db, ownNumber, groupId)) {
            return sendPlainMemberChange(context, db, thread, method, numbers);
        }
        byte[] token = registrationOf(context, ownNumber);
        byte[] request = memberRequest(token, groupId, numbers);
        int mlsField = add ? EncryptedGroupChat.ADD_FIELD : EncryptedGroupChat.REMOVE_FIELD;
        EncryptedGroupChat.Sender send = mlsPart -> {
            Pbw withMls = new Pbw();
            withMls.raw(mlsField, mlsPart);
            byte[] extra = withMls.out();
            byte[] full = java.util.Arrays.copyOf(request, request.length + extra.length);
            System.arraycopy(extra, 0, full, request.length, extra.length);
            RcsAuto.postGroupRequest(ownNumber, method, full);
        };
        try {
            if (add) EncryptedGroupChat.addPeople(context, db, ownNumber, groupId, token, numbers, send);
            else EncryptedGroupChat.removePerson(context, db, ownNumber, groupId, numbers[0], send);
        } catch (java.security.GeneralSecurityException | IllegalStateException ex) {
            throw new IOException("encryption change failed: " + ex.getMessage(), ex);
        }
        RcsClient.p("group " + groupId + ": encrypted " + method + " for " + numbers.length + " number(s) from " + ownNumber + " done");
        return groupId;
    }

    /** Sends AddGroupUsers or KickGroupUsers without any encryption part. */
    private static String sendPlainMemberChange(Context context, Db db, long thread, String method, String... numbers)
            throws IOException {
        String groupId = groupIdOf(db, thread);
        String ownNumber = ownNumberInGroup(context, db, thread);
        RcsAuto.postGroupRequest(ownNumber, method, memberRequest(registrationOf(context, ownNumber), groupId, numbers));
        RcsClient.p("group " + groupId + ": " + method + " for " + numbers.length + " number(s) from " + ownNumber + " done");
        return groupId;
    }

    /** Builds the AddGroupUsers / KickGroupUsers fields every request has: 1 header, 2 group, 3 people. */
    private static byte[] memberRequest(byte[] token, String groupId, String... numbers) {
        Pbw request = new Pbw();
        request.raw(1, RcsAuto.head(token));
        request.raw(2, RcsAuto.dest(groupId, true));
        for (String number : numbers) request.raw(3, RcsAuto.dest(number, false));
        return request.out();
    }

    /**
     * Renames a group for everyone in it.
     * @param context any context
     * @param db      the app database
     * @param thread  the chat's thread id
     * @param name    the new name
     * @throws IOException when the chat isn't an RCS group, RCS isn't set up, or the server says no
     */
    static void rename(Context context, Db db, long thread, String name) throws IOException {
        String groupId = groupIdOf(db, thread);
        String ownNumber = ownNumberInGroup(context, db, thread);
        // Google Messages encrypts the name of an encrypted group; sending it in plain text would show it to the
        // server, so encrypted groups can't be renamed yet
        if (EncryptedGroupChat.isEncrypted(context, db, ownNumber, groupId)) {
            throw new IOException("encrypted groups can't be renamed yet");
        }
        Pbw subject = new Pbw();
        subject.str(1, NAME_CONTENT_TYPE);
        subject.raw(2, name.getBytes(StandardCharsets.UTF_8));
        Pbw profile = new Pbw();
        profile.raw(9, subject.out());
        Pbw request = new Pbw();
        request.raw(1, RcsAuto.head(registrationOf(context, ownNumber)));
        request.raw(2, RcsAuto.dest(groupId, true));
        request.raw(4, profile.out());
        RcsAuto.postGroupRequest(ownNumber, "ChangeGroupProfile", request.out());
        db.sv("nm:" + thread, name);
        saveEvent(db, groupId, new Event(System.currentTimeMillis(), RENAMED, ME, new String[0], name));
        RcsClient.p("group " + groupId + ": renamed from " + ownNumber);
        Db.fire();
    }

    /**
     * Reads a chat's RCS group id.
     * @throws IOException when the chat isn't an RCS group
     */
    private static String groupIdOf(Db db, long thread) throws IOException {
        String groupId = RcsClient.gidt(db, thread);
        if (groupId.isEmpty()) throw new IOException("this chat isn't an RCS group");
        return groupId;
    }

    /**
     * Reads the RCS registration token of one of this phone's numbers.
     * @throws IOException when the number isn't registered for RCS
     */
    private static byte[] registrationOf(Context context, String number) throws IOException {
        byte[] token = RcsClient.areg(context.getSharedPreferences(Cid.PRF, 0), number);
        if (token == null) throw new IOException("RCS isn't set up on " + number);
        return token;
    }

    // ---- Texting a group (SMS/MMS) -------------------------------------------------------------------------

    /**
     * Swaps an RCS group id in a chat's recipients for the group's member numbers, without this phone's own
     * numbers. A group someone else made is stored under its group id (32 hex characters), which the carrier
     * can't send an MMS to. When no members are stored yet, they're read from the server first.
     * @param context    any context
     * @param db         the app database
     * @param thread     the chat's thread id
     * @param recipients the chat's recipients as stored
     * @return the recipients to text; unchanged when there's no group id in them or no members are known
     */
    static String[] withMemberNumbers(Context context, Db db, long thread, String[] recipients) {
        String groupId = "";
        for (String recipient : recipients) if (recipient.matches("[0-9a-f]{32}")) groupId = recipient;
        if (groupId.isEmpty()) return recipients;
        if (db.gmem(groupId).length == 0) RcsClient.gfill(context, db, thread);
        LinkedHashSet<String> numbers = new LinkedHashSet<>();
        for (String recipient : recipients) if (!recipient.equals(groupId)) numbers.add(recipient);
        for (String member : db.gmem(groupId)) if (!RcsClient.own(context, member)) numbers.add(member);
        if (numbers.isEmpty()) {
            RcsClient.p("send: thread " + thread + " is group " + groupId + " but no member numbers are known yet");
            return recipients;
        }
        RcsClient.p("send: thread " + thread + " is group " + groupId + ", texting its " + numbers.size() + " other member(s)");
        return numbers.toArray(new String[0]);
    }

    // ---- Updates from the server ---------------------------------------------------------------------------

    /**
     * Handles one group update: stores the members, the group name and the event to show.
     * @param context        any context
     * @param db             the app database
     * @param receivingNumber this phone's number the update came to, in E.164
     * @param inboxGroupId   the group id the inbox message names, or empty
     * @param payload        the group message (inbox message field 12)
     * @return a line for the log
     */
    static String handleUpdate(Context context, Db db, String receivingNumber, String inboxGroupId, byte[] payload) {
        try {
            // The group message holds one update; its field number says which kind.
            int updateKind = 0;
            byte[] update = null;
            Pbr message = new Pbr(payload == null ? new byte[0] : payload);
            while (message.more()) {
                message.next();
                if (message.fld >= 105 && message.fld <= 112 && message.wt == 2) {
                    updateKind = message.fld;
                    update = message.blob();
                } else {
                    message.skip();
                }
            }
            if (update == null) return "group update of an unknown kind, ignored";

            String doneBy = "";
            long time = 0;
            byte[] groupInfo = null, newProfile = null;
            boolean doneByHidden = false;
            List<String> people = new ArrayList<>();
            Pbr fields = new Pbr(update);
            while (fields.more()) {
                fields.next();
                if (fields.fld == 1 && fields.wt == 2) doneBy = RcsClient.idn(fields.blob());
                else if (fields.fld == 2 && fields.wt == 0) time = fields.vi();
                else if (fields.fld == 3 && fields.wt == 2) groupInfo = fields.blob();
                else if (fields.fld == 4 && fields.wt == 2 && updateKind == 108) newProfile = fields.blob();
                else if (fields.fld == 4 && fields.wt == 2) people.add(RcsClient.idn(fields.blob()));
                else if (fields.fld == 8 && fields.wt == 0) doneByHidden = fields.vi() != 0;
                else fields.skip();
            }

            String groupId = inboxGroupId;
            String groupName = "";
            List<String> members = new ArrayList<>();
            if (groupInfo != null) {
                Pbr info = new Pbr(groupInfo);
                while (info.more()) {
                    info.next();
                    if (info.fld == 1 && info.wt == 2) {
                        String id = RcsClient.gid(info.blob());
                        if (!id.isEmpty()) groupId = id;
                    } else if (info.fld == 2 && info.wt == 2) {
                        groupName = nameInGroupProfile(info.blob());
                    } else if (info.fld == 6 && info.wt == 2) {
                        byte[] memberId = Tgm.fld(info.blob(), 1);
                        if (memberId != null) members.add(RcsClient.idn(memberId));
                    } else {
                        info.skip();
                    }
                }
            }
            if (groupId.isEmpty()) return "group update names no group, ignored";
            if (newProfile != null) {
                String newName = nameInProfileChange(newProfile);
                if (!newName.isEmpty()) groupName = newName;
            }

            long whenMillis = toMillis(time);
            String doer = doneByHidden || doneBy.isEmpty() ? "" : meOrNumber(context, receivingNumber, doneBy);
            String[] who = new String[people.size()];
            for (int i = 0; i < who.length; i++) who[i] = meOrNumber(context, receivingNumber, people.get(i));
            boolean includesMe = Arrays.asList(who).contains(ME);

            long thread = db.tid(groupId, 1);
            if (!members.isEmpty()) db.gadd(groupId, true, members.toArray(new String[0]));
            String kind;
            switch (updateKind) {
                case 105:
                    kind = CREATED;
                    db.del("gl:" + groupId);
                    break;
                case 106:
                    kind = ADDED;
                    if (includesMe) db.del("gl:" + groupId);
                    break;
                case 107:
                    // Removing yourself (or an unnamed remover) is leaving.
                    boolean leftByThemselves = doer.isEmpty() || who.length == 1 && who[0].equals(doer);
                    kind = leftByThemselves ? LEFT : REMOVED;
                    if (includesMe) db.sv("gl:" + groupId, "1");
                    break;
                case 108:
                    kind = RENAMED;
                    break;
                default:
                    return "group " + groupId + ": update " + updateKind + " isn't shown";
            }
            boolean nameChanged = updateKind == 105 || updateKind == 108 || db.gv("nm:" + thread).isEmpty();
            if (!groupName.isEmpty() && nameChanged) db.sv("nm:" + thread, groupName);
            // A group we created ourselves needs no "created" line.
            boolean createdByMe = updateKind == 105 && ME.equals(doer);
            if (!createdByMe) saveEvent(db, groupId, new Event(whenMillis, kind, doer, who, kind.equals(RENAMED) ? groupName : ""));
            Db.fire();
            return "group " + groupId + ": " + kind + " by " + (doer.isEmpty() ? "(not named)" : doer) + ", "
                    + who.length + " person(s), " + members.size() + " member(s) now";
        } catch (IOException ex) {
            return "group update doesn't decode: " + ex.getMessage();
        }
    }

    /** Server times are microseconds; this takes microseconds or milliseconds, and uses now for none. */
    private static long toMillis(long serverTime) {
        if (serverTime > 100_000_000_000_000L) return serverTime / 1000;
        if (serverTime > 100_000_000_000L) return serverTime;
        return System.currentTimeMillis();
    }

    /** Reads the name in a group's profile: the plain text subject (13), else the old name field (1). */
    private static String nameInGroupProfile(byte[] profile) throws IOException {
        String name = "", subject = "";
        Pbr fields = new Pbr(profile);
        while (fields.more()) {
            fields.next();
            if (fields.fld == 1 && fields.wt == 2) name = new String(fields.blob(), StandardCharsets.UTF_8);
            else if (fields.fld == 13 && fields.wt == 2) subject = plainTextSubject(fields.blob());
            else fields.skip();
        }
        return subject.isEmpty() ? name : subject;
    }

    /** Reads the new name in a name change: the plain text subject (9), else the old name field (1). */
    private static String nameInProfileChange(byte[] change) throws IOException {
        String name = "", subject = "";
        Pbr fields = new Pbr(change);
        while (fields.more()) {
            fields.next();
            if (fields.fld == 1 && fields.wt == 2) {
                byte[] value = Tgm.fld(fields.blob(), 1);
                if (value != null) name = new String(value, StandardCharsets.UTF_8);
            } else if (fields.fld == 9 && fields.wt == 2) {
                subject = plainTextSubject(fields.blob());
            } else {
                fields.skip();
            }
        }
        return subject.isEmpty() ? name : subject;
    }

    /** Reads a subject {1 content type, 2 bytes}. An encrypted subject (not text/plain) gives empty. */
    private static String plainTextSubject(byte[] subject) throws IOException {
        String contentType = "";
        byte[] text = null;
        Pbr fields = new Pbr(subject);
        while (fields.more()) {
            fields.next();
            if (fields.fld == 1 && fields.wt == 2) contentType = new String(fields.blob(), StandardCharsets.UTF_8);
            else if (fields.fld == 2 && fields.wt == 2) text = fields.blob();
            else fields.skip();
        }
        boolean plainText = contentType.isEmpty() || contentType.toLowerCase(Locale.ROOT).startsWith("text/plain");
        return text == null || !plainText ? "" : new String(text, StandardCharsets.UTF_8).trim();
    }

    /** Gives {@link #ME} for one of this phone's numbers, else the number. */
    private static String meOrNumber(Context context, String receivingNumber, String number) {
        return number.equals(receivingNumber) || RcsClient.own(context, number) ? ME : number;
    }

    // ---- Stored events -------------------------------------------------------------------------------------

    /**
     * Saves an event for a group. Keeps the newest {@value #EVENTS_KEPT}, and skips a copy of an event saved in
     * the last 2 minutes (e.g. our own change coming back from the server).
     */
    static synchronized void saveEvent(Db db, String groupId, Event event) {
        String line = event.time + "\t" + event.kind + "\t" + event.doneBy + "\t" + String.join(",", event.people)
                + "\t" + event.newName.replace('\t', ' ').replace('\n', ' ');
        String stored = db.gv("ge:" + groupId);
        List<String> lines = new ArrayList<>();
        if (!stored.isEmpty()) lines.addAll(Arrays.asList(stored.split("\n")));
        String withoutTime = line.substring(line.indexOf('\t'));
        for (String old : lines) {
            int tab = old.indexOf('\t');
            boolean same = tab > 0 && old.substring(tab).equals(withoutTime);
            if (same && Math.abs(parseLong(old.substring(0, tab)) - event.time) < 120_000L) return;
        }
        if (event.kind.equals(ADDED) && !event.doneBy.isEmpty()) {
            // now it's known who added them, so the line from showJoined goes
            java.util.Set<String> people = new java.util.HashSet<>(Arrays.asList(event.people));
            lines.removeIf(old -> {
                String[] f = old.split("\t", -1);
                return f.length >= 5 && f[1].equals(ADDED) && f[2].isEmpty() && people.containsAll(Arrays.asList(f[3].split(",")))
                        && Math.abs(parseLong(f[0]) - event.time) < 600_000L;
            });
        }
        lines.add(line);
        lines.sort((a, b) -> Long.compare(parseLong(a.split("\t", 2)[0]), parseLong(b.split("\t", 2)[0])));
        if (lines.size() > EVENTS_KEPT) lines = lines.subList(lines.size() - EVENTS_KEPT, lines.size());
        db.sv("ge:" + groupId, String.join("\n", lines));
    }

    /**
     * Shows "Alex joined" for people who got into a group's encryption without the server saying so.
     * @param context any context
     * @param db      the app database
     * @param groupId the RCS group id
     * @param numbers the people, in E.164
     */
    static void showJoined(Context context, Db db, String groupId, List<String> numbers) {
        String[] people = new String[numbers.size()];
        for (int i = 0; i < people.length; i++) people[i] = meOrNumber(context, "", numbers.get(i));
        saveEvent(db, groupId, new Event(System.currentTimeMillis(), ADDED, "", people, ""));
        Db.fire();
    }

    /**
     * Reads a group chat's events, oldest first.
     * @param db     the app database
     * @param thread the chat's thread id
     * @return the events; none for a chat that isn't an RCS group
     */
    static List<Event> events(Db db, long thread) {
        List<Event> events = new ArrayList<>();
        String groupId = RcsClient.gidt(db, thread);
        if (groupId.isEmpty()) return events;
        String stored = db.gv("ge:" + groupId);
        if (stored.isEmpty()) return events;
        for (String line : stored.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 5) continue;
            String[] people = f[3].isEmpty() ? new String[0] : f[3].split(",");
            events.add(new Event(parseLong(f[0]), f[1], f[2], people, f[4]));
        }
        return events;
    }

    /**
     * Tells if this phone left or was removed from a group chat.
     * @param db     the app database
     * @param thread the chat's thread id
     * @return true when this phone isn't in the group anymore
     */
    static boolean notInGroup(Db db, long thread) {
        String groupId = RcsClient.gidt(db, thread);
        return !groupId.isEmpty() && "1".equals(db.gv("gl:" + groupId));
    }

    // ---- Wording -------------------------------------------------------------------------------------------

    /**
     * Words an event: "Alex left", "You added Sam", "Alex named the group “Trip”".
     * @param event  the event
     * @param nameOf gives the contact name of a number
     * @return the sentence, or empty for an unknown kind
     */
    static String describe(Event event, Function<String, String> nameOf) {
        String doer = person(event.doneBy, nameOf, true);
        switch (event.kind) {
            case CREATED:
                return doer.isEmpty() ? "You were added to the group" : doer + " added you";
            case ADDED:
                return doer.isEmpty() ? people(event.people, nameOf, true) + " joined"
                        : doer + " added " + people(event.people, nameOf, false);
            case LEFT:
                return people(event.people, nameOf, true) + " left";
            case REMOVED:
                return doer.isEmpty() ? people(event.people, nameOf, true) + " left"
                        : doer + " removed " + people(event.people, nameOf, false);
            case RENAMED:
                return (doer.isEmpty() ? "The group was named" : doer + " named the group")
                        + " \u201C" + event.newName + "\u201D";
            default:
                return "";
        }
    }

    /**
     * Words a list of people: "you", "Sam", "Sam and Alex", "Sam, Alex and Priya", "Sam, Alex and 2 others".
     * @param numbers      numbers and/or {@link #ME}
     * @param nameOf       gives the contact name of a number
     * @param startsSentence true to write "You" instead of "you"
     */
    private static String people(String[] numbers, Function<String, String> nameOf, boolean startsSentence) {
        List<String> names = new ArrayList<>();
        for (String number : numbers) names.add(person(number, nameOf, startsSentence && names.isEmpty()));
        switch (names.size()) {
            case 0:
                return "Someone";
            case 1:
                return names.get(0);
            case 2:
                return names.get(0) + " and " + names.get(1);
            case 3:
                return names.get(0) + ", " + names.get(1) + " and " + names.get(2);
            default:
                return names.get(0) + ", " + names.get(1) + " and " + (names.size() - 2) + " others";
        }
    }

    /** Words one person: "You"/"you" for this phone, the contact name, or empty for nobody. */
    private static String person(String number, Function<String, String> nameOf, boolean startsSentence) {
        if (number.isEmpty()) return "";
        if (ME.equals(number)) return startsSentence ? "You" : "you";
        return nameOf.apply(number);
    }

    private static long parseLong(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
