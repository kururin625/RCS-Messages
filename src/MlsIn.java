// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Receives the MLS traffic of Google Messages for one line. A type 47 control message of kind 2
 * joins a group from its Welcome or applies its commit. A message/mls part decrypts to one text
 * row. All groups of a line share one native state in MlsChatStore under the chat key CHAT.
 */
final class MlsIn {
    static final String CHAT = "tachyon";
    static final String GONE = "MLS package reference is not stored for this line";
    static final int RMAX = 5;
    static final long RBAS = 2000L;
    private static final ConcurrentHashMap<String, Object> LK = new ConcurrentHashMap<>();

    /**
     * Gets the lock for the MLS state of a line.
     * @param line the line in E.164
     * @return the lock object, the same for every call with that line
     */
    static Object lk(String line) {
        return LK.computeIfAbsent(line, k4 -> new Object());
    }

    /** Blocks construction. */
    private MlsIn() {}

    /** Finds a stored KeyPackage of one line by its KeyPackageRef. */
    interface Kps {
        /**
         * Loads one KeyPackage with its private keys.
         * @param kref the KeyPackageRef
         * @return the KeyPackage, with its parsed leaf node
         * @throws IOException when the stored bytes do not parse
         * @throws GeneralSecurityException when decryption or a package check fails
         * @throws IllegalStateException with the text GONE when the line holds no such package
         */
        Mls.Kp get(byte[] kref) throws IOException, GeneralSecurityException;

        /**
         * Messages (fork): deletes a one-time package after a join used it. The last-resort one stays, it's made to be used again.
         * @param kref the KeyPackageRef
         */
        default void used(byte[] kref) throws IOException, GeneralSecurityException {
        }
    }

    /** Takes the key values and the rows that a receive writes. The methods match Db. */
    interface Snk {
        /**
         * Reads one key value.
         * @param kvid the key
         * @return the value, or an empty string when the key is absent
         */
        String gv(String kvid);

        /**
         * Writes one key value and replaces an earlier value.
         * @param kvid the key
         * @param kval the value
         */
        void sv(String kvid, String kval);

        /**
         * Finds or makes one thread.
         * @param addr a number in E.164 for a one to one thread, or a group id
         * @param isgp 1 for a group thread, else 0
         * @return the thread id
         */
        long tid(String addr, int isgp);

        /**
         * Stores one inbound MLS row once.
         * @param thid the thread id
         * @param line the line in E.164
         * @param msid the CPIM Message-ID
         * @param from the sender in E.164
         * @param text the message text
         * @throws IllegalStateException when the id names a stored row with other content
         */
        void mrow(long thid, String line, String msid, String from, String text);

        /**
         * Messages (fork): tells which chat an MLS group already belongs to on a line.
         * @param line the line in E.164
         * @param gid  the MLS group id text
         * @return the chat it belongs to (a number or an RCS group id), or null when no chat has it
         */
        default String gidOwner(String line, String gid) {
            return null;
        }

        /**
         * Messages (fork): puts an encrypted reaction on the message it names.
         * @param target the message id the reaction points at
         * @param msid   the reaction's own message id
         * @param from   the sender in E.164
         * @param emoji  the emoji
         * @param remove true when it takes the reaction back
         * @return true when the message was found and the reaction stored
         */
        default boolean reaction(String target, String msid, String from, String emoji, boolean remove) {
            return false;
        }

        /**
         * Messages (fork): the chat that shows a provider thread (see Db.chatOf).
         * @param px the provider thread id
         * @return the chat id
         */
        default long chatOf(long px) {
            return px;
        }

        /**
         * Messages (fork): tells if a message is opened, so the encryption stays in step, but not kept.
         * @param from the sender in E.164
         * @param grid the group id, or an empty string for a 1:1 chat
         * @return true for a blocked person in a 1:1 chat
         */
        default boolean drops(String from, String grid) {
            return false;
        }

        /**
         * Messages (fork): shows in a group chat that people got into its encryption.
         * @param group   the RCS group id
         * @param numbers their numbers in E.164
         */
        default void joined(String group, List<String> numbers) {
        }
    }

    /** Sends the sink calls to the app database. */
    private static final class Dbs implements Snk {
        /** Messages (fork): the chat that shows a provider thread. */
        @Override
        public long chatOf(long px) {
            return dbh.chatOf(px);
        }

        @Override
        public boolean drops(String from, String grid) {
            return grid.isEmpty() && Numbers.blocked(cx, from);
        }

        @Override
        public void joined(String group, List<String> numbers) {
            GroupChat.showJoined(cx, dbh, group, numbers);
        }

        /** Messages (fork): stores an encrypted reaction on its target row, like a plain RCS reaction. */
        @Override
        public boolean reaction(String target, String msid, String from, String emoji, boolean remove) {
            String key = dbh.reactIn(target, new String[]{msid}, from, emoji, remove, System.currentTimeMillis());
            RcsClient.p("mls in: " + msid + " from " + from + ", reaction " + (remove ? "removed" : "added")
                    + (key.isEmpty() ? ", which names no local row" : " on " + key));
            return !key.isEmpty();
        }

        private final Context cx;
        private final Db dbh;
        private final int sb;

        /**
         * Wraps the database.
         * @param cx  app context, for the notification
         * @param dbh the open app database
         * @param sb  the subscription that got the message, or a value below zero when none is known
         */
        Dbs(Context cx, Db dbh, int sb) {
            this.cx = cx;
            this.dbh = dbh;
            this.sb = sb;
        }

        /**
         * Reads one key value from Db.
         * @param kvid the key
         * @return the value, or an empty string when the key is absent
         */
        @Override
        public String gv(String kvid) {
            return dbh.gv(kvid);
        }

        /** Messages (fork): finds the chat whose stored MLS group (kv mg:line:chat) is this group. */
        @Override
        public String gidOwner(String line, String gid) {
            return chatOfGroup(dbh, line, gid);
        }

        /**
         * Writes one key value to Db.
         * @param kvid the key
         * @param kval the value
         */
        @Override
        public void sv(String kvid, String kval) {
            dbh.sv(kvid, kval);
        }

        /**
         * Finds or makes a provider thread in Db.
         * @param addr a number in E.164 or a group id
         * @param isgp 1 for a group thread, else 0
         * @return the provider thread id
         */
        @Override
        public long tid(String addr, int isgp) {
            return dbh.tid(addr, isgp);
        }

        /**
         * Lands an inbound MLS row in the telephony provider and posts its notification.
         * @param thid the provider thread id
         * @param line the line in E.164
         * @param msid the CPIM Message-ID
         * @param from the sender in E.164
         * @param text the message text
         * @throws IllegalStateException when the provider refuses the row
         * @throws SecurityException     when READ_CONTACTS isn't granted
         */
        @Override
        public void mrow(long thid, String line, String msid, String from, String text) {
            if (!dbh.gv("x:" + msid).isEmpty()) return;
            if (dbh.grp(thid) && RcsClient.own(cx, from)) {
                RcsClient.p("mls in: " + msid + " in thread " + thid + " from own line " + from + ", not stored");
                return;
            }
            text = RcsClient.utx(text.getBytes(StandardCharsets.UTF_8), "mls " + msid);
            Tgm.typingDone(dbh.chatOf(thid), from); // Messages (fork): their message landed, so they stopped typing
            String gi = RcsClient.gidt(dbh, thid);
            if (!gi.isEmpty()) dbh.gadd(gi, false, from, line);
            long ts = System.currentTimeMillis();
            if (sb >= 0) dbh.ssb(thid, sb);
            String rowKey = dbh.add(thid, 0, text, ts, Db.WMLS, 0, null, null, from);
            dbh.lnk(msid, rowKey);
            // Messages (fork): a reaction that only came as its text ("Liked ...", Google's marked form) is put on
            // the quoted message, the same way an SMS reaction is, and the text row is hidden
            String[] textReaction = Tgm.smsReaction(text);
            if (textReaction != null && !dbh.reactText(thid, rowKey, from, textReaction[0], textReaction[1],
                    "1".equals(textReaction[2]), ts).isEmpty()) {
                RcsClient.p("mls in: " + msid + " from " + from + ", reaction read from its words, thread " + thid);
                return;
            }
            Notify.message(cx, thid, from, text.isEmpty() ? Chat.NOSHOW : text, ts, msid);
        }
    }

    /**
     * Messages (fork): finds the chat that uses an MLS group.
     * @return the chat's number or RCS group id, or null when none does
     */
    static String chatOfGroup(Db dbh, String line, String gid) {
        String prefix = "mg:" + line + ":";
        for (java.util.Map.Entry<String, String> en : dbh.kvm(prefix).entrySet()) {
            if (gid.equals(en.getValue())) return en.getKey().substring(prefix.length());
        }
        return null;
    }

    /** Holds the MLS inputs of one line. */
    static final class Lin {
        final String line;
        final MlsChatStore stor;
        final byte[][] chain;
        final byte[] skey;
        final byte[][] roots;
        final Kps kpst;

        /**
         * Holds the inputs.
         * @param line the line in E.164
         * @param stor the encrypted chat store
         * @param chain the leaf-first X.509 chain of the line
         * @param skey the PKCS8 leaf signing key
         * @param roots the trusted root certificates
         * @param kpst the KeyPackage lookup of the line
         */
        Lin(String line, MlsChatStore stor, byte[][] chain, byte[] skey, byte[][] roots, Kps kpst) {
            this.line = line;
            this.stor = stor;
            this.chain = chain;
            this.skey = skey;
            this.roots = roots;
            this.kpst = kpst;
        }
    }

    /**
     * Reads the line inputs from the app stores.
     * @param cx app context
     * @param line the line in E.164
     * @return the line inputs
     * @throws IOException when the line has no cached chain, or the store directory fails
     * @throws GeneralSecurityException when the signing key or the store key fails
     * @throws IllegalArgumentException when a chain line is not Base64
     */
    static Lin open(Context cx, String line) throws IOException, GeneralSecurityException {
        String text = cx.getSharedPreferences(Cid.PRF, 0).getString(Tgm.ck("mls_chain", line, Tgm.APP), "").trim();
        if (text.isEmpty()) throw new IOException("No cached MLS certificate for line " + line);
        String[] rows = text.split("\n");
        byte[][] chain = new byte[rows.length][];
        for (int n4 = 0; n4 < rows.length; n4++) chain[n4] = Base64.getDecoder().decode(rows[n4]);
        return new Lin(line, MlsChatStore.open(cx), chain, new Cid(cx).msk(line).getEncoded(), RcsRoots.der(),
                new Kps() {
                    @Override
                    public Mls.Kp get(byte[] kref) throws IOException, GeneralSecurityException {
                        return MlsStore.load(cx, line, kref);
                    }

                    @Override
                    public void used(byte[] kref) throws IOException, GeneralSecurityException {
                        MlsStore.used(cx, line, kref);
                    }
                });
    }

    /**
     * Handles one type 47 control message for the line of g4, and acks it whatever the result, like Bugle (bs2/ddjn.smali L5874, bs6/ddjk.smali L242).
     * @param cx app context
     * @param db app database
     * @param g4 the Tachyon client of the line
     * @param smsg the parsed control message
     * @param sb   the subscription that got the message, or a value below zero when none is known
     * @return the inbox id to ack
     */
    static String ctl(Context cx, Db db, Tgm g4, Smc smsg, int sb) {
        synchronized (lk(g4.msis())) {
            return ctl0(cx, db, g4, smsg, sb);
        }
    }

    /**
     * Handles a type 47 control message while the caller holds the line lock.
     * @param cx app context
     * @param db app database
     * @param g4 the Tachyon client of the line
     * @param smsg the parsed control message
     * @param sb   the subscription that got the message, or a value below zero when none is known
     * @return the inbox id to ack
     */
    private static String ctl0(Context cx, Db db, Tgm g4, Smc smsg, int sb) {
        try {
            if (smsg.drop != null) {
                RcsClient.p("mls in: control " + smsg.id + " dropped, " + smsg.drop);
                return smsg.id;
            }
            MlsControl.Server srvm = MlsControl.parseServer(smsg.srv);
            if (srvm.kind == MlsControl.SERVER_ACCEPTED) {
                RcsClient.p("mls in: control " + smsg.id + " accepted " + srvm.messageId);
                return smsg.id;
            }
            if (srvm.kind != MlsControl.SERVER_COMMIT) {
                RcsClient.p("mls in: control " + smsg.id + " kind " + srvm.kind + ", " + smsg.srv.length + " bytes, not applied, acked like Bugle");
                return smsg.id;
            }
            return ctl(open(cx, g4.msis()), new Dbs(cx, db, sb), smsg, srvm);
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            RcsClient.err("mls in: control " + smsg.id + " failed, acked like Bugle", ex);
            return smsg.id;
        }
    }

    /**
     * Applies one kind 2 control message to the line state. A Welcome that names a stored
     * KeyPackage joins its group with the tree. Else the commit advances a group that the line holds.
     * The state and the replay id commit in one store write, then flush marks the inbox id as landed.
     * @param lctx the line inputs
     * @param sink the database sink
     * @param smsg the control message, with no drop reason
     * @param srvm its ServerMlsRcsMessage of kind 2
     * @return the inbox id to ack
     * @throws IOException when a framing, epoch authenticator or Era-ID check fails
     * @throws GeneralSecurityException when the store or a KeyPackage check fails
     * @throws IllegalStateException when the native engine refuses an input
     */
    static String ctl(Lin lctx, Snk sink, Smc smsg, MlsControl.Server srvm) throws IOException, GeneralSecurityException {
        String rpid = "c:" + smsg.id;
        flush(lctx, sink);
        if (!sink.gv(kvid("mx:", lctx, rpid)).isEmpty()) return smsg.id;
        MlsChatStore.Snapshot snap = lctx.stor.load(lctx.line, CHAT);
        byte[][] jn = srvm.welcome.length > 0 ? join(lctx, sink, snap.state(), smsg, srvm) : null;
        if (jn != null) {
            // Messages (fork): an invite may not take over a group that already belongs to another chat (its state
            // would replace that chat's encryption); nothing is saved, so the old group stays as it was
            String joined = new String(jn[1], StandardCharsets.UTF_8);
            String owner = joined.matches("[0-9a-f]{32}") ? joined : smsg.grp.isEmpty() && smsg.from.startsWith("+") ? smsg.from : "";
            String other = sink.gidOwner(lctx.line, joined);
            if (other != null && !other.equals(owner)) {
                throw new IOException("encrypted chat invite " + smsg.id + " reuses the group of another chat, refused");
            }
        }
        byte[] next = jn == null ? cmit(lctx, sink, snap.state(), smsg, srvm) : jn[0];
        if (srvm.privateMessage.length > 0)
            RcsClient.p("mls in: control " + smsg.id + " carries a " + srvm.privateMessage.length + " byte PrivateMessage, not read");
        lctx.stor.receive(lctx.line, CHAT, snap.revision(), next, utf8(rpid), new byte[0], "");
        if (jn != null) {
            String gt = new String(jn[1], StandardCharsets.UTF_8);
            String pk = gt.matches("[0-9a-f]{32}") ? gt : smsg.grp.isEmpty() && smsg.from.startsWith("+") ? smsg.from : "";
            if (!pk.isEmpty()) sink.sv("mg:" + lctx.line + ":" + pk, gt);
            try {
                lctx.kpst.used(jn[2]); // Messages (fork): only after the join is stored
            } catch (IOException | GeneralSecurityException | RuntimeException ex) {
                RcsClient.err("mls in: the used KeyPackage wasn't deleted", ex);
            }
        }
        flush(lctx, sink);
        return smsg.id;
    }

    /**
     * Joins the group of a Welcome with the first stored KeyPackage that it names. Native op 16
     * imports the package, then native op 12 joins with the separate ratchet tree.
     * @param lctx the line inputs
     * @param sink the store, for the group's member list
     * @param stat the line state
     * @param smsg the control message, for its epoch authenticator and Era-ID
     * @param srvm the bundle with the Welcome and the tree
     * @return the state after the join, the group id and the KeyPackageRef, or null when the line holds no package that the Welcome names
     * @throws IOException when a check fails
     * @throws GeneralSecurityException when the KeyPackage store fails
     * @throws IllegalStateException when the native engine refuses an input
     */
    private static byte[][] join(Lin lctx, Snk sink, byte[] stat, Smc smsg, MlsControl.Server srvm)
            throws IOException, GeneralSecurityException {
        Mls.Kp kpkg = null;
        byte[] kref = null;
        for (byte[] cand : refs(srvm.welcome)) {
            try {
                kpkg = lctx.kpst.get(cand);
                kref = cand;
                break;
            } catch (IllegalStateException ex) {
                if (!GONE.equals(ex.getMessage())) throw ex;
            }
        }
        if (kpkg == null) {
            RcsClient.p("mls in: Welcome " + smsg.id + " names no KeyPackage of line " + lctx.line + ", reading its commit");
            return null;
        }
        byte[][] impt = MlsNative.exe(MlsNative.KIM, comn(lctx, stat, kpkg.raw, kpkg.isk, kpkg.esk, MlsNative.u64(kpkg.ln.na)));
        if (impt.length != 2 || !Arrays.equals(impt[1], kref)) throw new IOException("MLS import gave another KeyPackageRef");
        byte[][] jout = MlsNative.exe(MlsNative.TJN, comn(lctx, impt[0], srvm.welcome, srvm.tree));
        if (jout.length != 5) throw new IOException("MLS join output framing is invalid");
        epch(lctx, jout[0], jout[1], jout[3], smsg);
        members(lctx, sink, smsg, new String(jout[1], StandardCharsets.UTF_8), jout[4]);
        return new byte[][]{jout[0], jout[1], kref};
    }

    /**
     * Messages (fork): reads the current roster of a group this line holds (native op 8), w/o storing anything.
     * @param cx  any context
     * @param line the line in E.164
     * @param gid the MLS group id as text
     * @return the packed roster
     * @throws IOException when the line has no state / the group is unknown
     * @throws GeneralSecurityException when the store fails
     */
    static byte[] roster(Context cx, String line, String gid) throws IOException, GeneralSecurityException {
        synchronized (lk(line)) {
            Lin l4 = open(cx, line);
            MlsChatStore.Snapshot snap = l4.stor.load(l4.line, CHAT);
            byte[][] out = MlsNative.exe(MlsNative.STA, comn(l4, snap.state(), gid.getBytes(StandardCharsets.UTF_8)));
            if (out.length != 5) throw new IOException("MLS status output framing is invalid");
            return out[4];
        }
    }

    /**
     * Messages (fork): this line's own leaf certificate.
     * @param cx any context
     * @param line the line in E.164
     * @return the DER leaf
     * @throws IOException when the line has no MLS certificate
     * @throws GeneralSecurityException when the store fails
     */
    static byte[] leaf(Context cx, String line) throws IOException, GeneralSecurityException {
        return open(cx, line).chain[0];
    }

    /**
     * Messages (fork): checks who is in a group this line was just added to, before the state is kept.
     * A 1:1 chat may hold only this line and the sender (any of their devices). A group chat may hold
     * only numbers in its stored member list; a new group w/o a stored list gets its members stored, so
     * they show in the chat details. A failed check throws, so the join is never stored.
     * @param lctx the line inputs
     * @param sink the database sink
     * @param smsg the control message, for the sender and group
     * @param gtx  the MLS group id as text
     * @param rost the packed roster from the join
     * @throws IOException when a member isn't part of the chat
     * @throws GeneralSecurityException when a certificate does not parse
     */
    private static void members(Lin lctx, Snk sink, Smc smsg, String gtx, byte[] rost) throws IOException, GeneralSecurityException {
        boolean grp = !smsg.grp.isEmpty() || gtx.matches("[0-9a-f]{32}");
        java.util.Set<String> ok = new java.util.HashSet<>();
        if (smsg.from.startsWith("+")) ok.add(smsg.from);
        String gi = gtx.matches("[0-9a-f]{32}") ? gtx : smsg.grp;
        boolean known = false;
        if (grp && !gi.isEmpty()) {
            for (String n4 : sink.gv("gm:" + gi).split(",")) {
                if (n4.startsWith("+")) {
                    ok.add(n4);
                    known = true;
                }
            }
        }
        if (grp && !known) {
            // a new group: nothing to compare with yet, so every member gets stored and shown
            java.util.List<String> all = new java.util.ArrayList<>();
            for (MlsRoster.Member m : MlsRoster.read(rost)) for (String t : m.tels) if (!t.equals(lctx.line)) ok.add(t);
            all.addAll(ok);
            java.util.List<String> who = MlsRoster.check(rost, lctx.chain[0], lctx.line, smsg.from, ok, true);
            if (!gi.isEmpty()) sink.sv("gm:" + gi, String.join(",", all));
            RcsClient.p("mls in: joined new group " + gi + " w/ " + who.size() + " other members, stored as its member list");
            return;
        }
        java.util.List<String> who = MlsRoster.check(rost, lctx.chain[0], lctx.line, smsg.from, ok, grp);
        RcsClient.p("mls in: " + (grp ? "group" : "1:1") + " roster checked, " + who.size() + " other member devices");
    }

    /**
     * Messages (fork): looks at who a commit brings into a group, before its state is kept. Nobody else gets into a 1:1
     * chat: that commit is refused. In a group chat the new people are added to the member list and shown in the chat, so
     * nobody can read along unseen.
     * @param lctx   the line inputs
     * @param sink   the database sink
     * @param gid    the MLS group id as text
     * @param before the packed roster before the commit
     * @param after  the packed roster after it
     * @throws IOException when someone doesn't belong in the chat / has no phone number
     * @throws GeneralSecurityException when a certificate does not parse
     */
    static void newcomers(Lin lctx, Snk sink, String gid, byte[] before, byte[] after) throws IOException, GeneralSecurityException {
        String chat = gid.matches("[0-9a-f]{32}") ? gid : sink.gidOwner(lctx.line, gid);
        if (chat == null) return; // no chat uses this group
        java.util.Set<String> known = new java.util.LinkedHashSet<>();
        for (MlsRoster.Member m : MlsRoster.read(before)) known.addAll(m.tels);
        if (chat.startsWith("+")) {
            known.add(chat);
            if (!MlsRoster.strangers(after, lctx.chain[0], lctx.line, known).isEmpty()) throw new IOException("the commit adds someone to the 1:1 chat with " + chat + ", refused");
            return;
        }
        java.util.Set<String> list = new java.util.LinkedHashSet<>();
        for (String n4 : sink.gv("gm:" + chat).split(",")) if (n4.startsWith("+")) list.add(n4);
        known.addAll(list);
        List<String> fresh = new ArrayList<>(new java.util.LinkedHashSet<>(MlsRoster.strangers(after, lctx.chain[0], lctx.line, known)));
        if (fresh.isEmpty()) return;
        if (fresh.contains("")) throw new IOException("the commit adds someone without a phone number to group " + chat + ", refused");
        if (!list.isEmpty()) { // an empty list is read from the server later
            list.addAll(fresh);
            sink.sv("gm:" + chat, String.join(",", list));
        }
        sink.joined(chat, fresh);
        RcsClient.p("mls in: a commit added " + fresh.size() + " member(s) to group " + chat + ", shown in the chat");
    }

    /**
     * Applies the commit of a control message with no Welcome to the group that it names.
     * @param lctx the line inputs
     * @param sink the database sink
     * @param stat the line state
     * @param smsg the control message, for its epoch authenticator and Era-ID
     * @param srvm the bundle with one MLSMessage commit
     * @return the state after the commit
     * @throws IOException when the bundle has no commit, the message is not a commit, or a check fails
     * @throws GeneralSecurityException when a certificate does not parse
     * @throws IllegalStateException when the native engine refuses an input
     */
    private static byte[] cmit(Lin lctx, Snk sink, byte[] stat, Smc smsg, MlsControl.Server srvm) throws IOException, GeneralSecurityException {
        if (srvm.commits.length == 0) throw new IOException("MLS control " + smsg.id + " holds no commit, and its Welcome names no KeyPackage of this line");
        byte[][] outs = MlsNative.exe(MlsNative.RCV, comn(lctx, stat, new byte[0], srvm.commits));
        if (outs.length != 12 || !"commit".equals(new String(outs[1], StandardCharsets.US_ASCII)))
            throw new IOException("MLS control " + smsg.id + " holds no commit");
        byte[][] stas = MlsNative.exe(MlsNative.STA, comn(lctx, outs[0], outs[11]));
        if (stas.length != 5) throw new IOException("MLS status output framing is invalid");
        epch(lctx, outs[0], outs[11], stas[2], smsg);
        byte[][] old = MlsNative.exe(MlsNative.STA, comn(lctx, stat, outs[11])); // Messages (fork)
        if (old.length != 5) throw new IOException("MLS status output framing is invalid");
        newcomers(lctx, sink, new String(outs[11], StandardCharsets.UTF_8), old[4], stas[4]);
        return outs[0];
    }

    /**
     * Compares the new epoch with the Lgqew epoch authenticator and Era-ID.
     * @param lctx the line inputs
     * @param stat the state after the change
     * @param gpid the MLS group id
     * @param auth the epoch authenticator of the new epoch
     * @param smsg the control message
     * @throws IOException when a value differs, or the group has no Era-ID extension
     * @throws IllegalStateException when the native engine refuses an input
     */
    private static void epch(Lin lctx, byte[] stat, byte[] gpid, byte[] auth, Smc smsg) throws IOException {
        if (!Arrays.equals(auth, smsg.ea)) throw new IOException("MLS epoch authenticator differs from control " + smsg.id);
        if (gera(lctx, stat, gpid) != smsg.era) throw new IOException("MLS group Era-ID differs from control " + smsg.id);
    }

    /**
     * Handles a message/mls part for the line of {@code g4}, and stores it for a local retry when it doesn't decrypt, like Bugle (bs6/dkhh.smali L549, L618).
     * @param cx app context
     * @param db app database
     * @param g4 the Tachyon client of the line
     * @param tk the verified auth token
     * @param inid the inbox id
     * @param addr the sender in E.164 from inbox field 8
     * @param grid the group id from inbox field 10, or an empty string
     * @param wire the parsed part
     * @param sb the subscription that got the message, or a value below zero when none is known
     * @return the inbox id to ack
     * @throws IOException when the local retry store fails
     */
    static String app(Context cx, Db db, Tgm g4, byte[] tk, String inid, String addr, String grid, MlsWire wire, int sb) throws IOException {
        synchronized (lk(g4.msis())) {
            return app0(cx, db, g4, tk, inid, addr, grid, wire, sb);
        }
    }

    /**
     * Handles a message/mls part while the caller holds the line lock. A part w/ no Era-ID / Epoch-Authenticator gets dropped like Bugle (bs6/ddlh.smali L347, L419).
     * @param cx app context
     * @param db app database
     * @param g4 the Tachyon client of the line
     * @param tk the verified auth token
     * @param inid the inbox id
     * @param addr the sender in E.164 from inbox field 8
     * @param grid the group id from inbox field 10, or an empty string
     * @param wire the parsed part
     * @param sb the subscription that got the message, or a value below zero when none is known
     * @return the inbox id to ack
     * @throws IOException when the local retry store fails
     */
    private static String app0(Context cx, Db db, Tgm g4, byte[] tk, String inid, String addr, String grid, MlsWire wire, int sb) throws IOException {
        if (wire.era == null || wire.auth == null) {
            RcsClient.p("mls in: message " + inid + " from " + addr + " has no " + (wire.era == null ? "Era-ID" : "Epoch-Authenticator") + " header, dropped like Bugle");
            return inid;
        }
        String msid = wire.id != null ? wire.id : inid;
        boolean blocked = grid.isEmpty() && Numbers.blocked(cx, addr); // Messages (fork)
        try {
            Lin lctx = open(cx, g4.msis());
            String ack = app(lctx, new Dbs(cx, db, sb), inid, addr, grid, wire);
            clr(db, g4, tk, g4.msis(), msid, wire.orig);
            if (blocked) return ack; // Messages (fork): no receipt for a blocked person
            String rto = grid.isEmpty() ? addr : grid;
            if (!Tgm.rcon(cx, Db.RDLV, rto)) RcsClient.p("receipt: delivered is off for " + rto);
            else dlv(g4, tk, lctx, rto, msid, wire);
            return ack;
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            if (blocked) { // Messages (fork): nothing to try again or to report back
                RcsClient.p("mls in: message " + inid + " from a blocked number didn't open, dropped");
                return inid;
            }
            flog(inid, addr, grid, wire, "stored for local retry", ex);
            return stow(cx, db, g4.msis(), inid, addr, grid, wire, sb);
        }
    }

    /**
     * Logs a decrypt failure, w/ the era and the group when the message names an epoch the line has no keys for.
     * @param msid the message id
     * @param addr the sender in E.164
     * @param grid the group id, or an empty string for a one to one thread
     * @param wire the parsed part
     * @param tail what happens next, for the end of the line
     * @param ex   the failure
     */
    private static void flog(String msid, String addr, String grid, MlsWire wire, String tail, Exception ex) {
        if (ex instanceof IllegalStateException && String.valueOf(ex.getMessage()).contains("epoch history is unavailable")) {
            RcsClient.err("mls in: message " + msid + " from " + addr + " names an epoch this line holds no keys for, era " + era(wire) + ", group " + (grid.isEmpty() ? "1:1" : grid) + ", " + tail, ex);
        } else {
            RcsClient.err("mls in: message " + msid + " from " + addr + " failed, " + tail, ex);
        }
    }

    /**
     * Stores a part that didn't decrypt under {@code "mr:" + line + ":" + msid} for a local retry, like Bugle FAIL_RETRY (bs3/dkgn.smali L58-91).
     * @param cx   app context
     * @param db   app database
     * @param line the line in E.164
     * @param inid the inbox id
     * @param addr the sender in E.164
     * @param grid the group id, or an empty string
     * @param wire the parsed part
     * @param sb   the subscription that got the message, or a value below zero when none is known
     * @return the inbox id to ack
     * @throws IOException when the store fails
     */
    private static String stow(Context cx, Db db, String line, String inid, String addr, String grid, MlsWire wire, int sb) throws IOException {
        String msid = wire.id != null ? wire.id : inid;
        String key = "mr:" + line + ":" + msid;
        try {
            if (!db.gv(key).isEmpty()) {
                RcsClient.p("mls in: message " + msid + " already waits for a local retry under " + key + ", entry kept");
                return inid;
            }
            JSONObject jo = new JSONObject().put("n", 1).put("t", System.currentTimeMillis() + RBAS)
                    .put("a", addr).put("g", grid).put("s", sb).put("i", inid).put("d", wire.id)
                    .put("e", wire.era).put("u", wire.auth).put("o", wire.orig)
                    .put("b", Base64.getEncoder().encodeToString(wire.body));
            db.sv(key, jo.toString());
        } catch (JSONException | RuntimeException ex) {
            throw new IOException("error storing message " + msid + " for a local retry: " + ex, ex);
        }
        RcsClient.p("mls in: message " + msid + " from " + addr + " stored as " + key + ", local try 2 of " + RMAX + " in " + RBAS + " ms");
        try {
            RcsAuto.plan(cx, db);
        } catch (IllegalStateException | IllegalArgumentException ex) {
            RcsClient.err("scheduling the local retry of " + msid + ": ", ex);
        }
        return inid;
    }

    /**
     * Runs a due local retry of a stored part. A part that lands gets its delivered receipt, and a part that fails its last try gets a failed-to-decrypt report.
     * @param cx   app context
     * @param db   app database
     * @param line the line in E.164
     * @param g4   the Tachyon client of the line, or null when the line is gone
     * @param tk   the verified auth token, or null when the line has none
     * @param key  the {@code "mr:"} entry key
     */
    static void rtry(Context cx, Db db, String line, Tgm g4, byte[] tk, String key) {
        synchronized (lk(line)) {
            String val = db.gv(key);
            if (val.isEmpty()) return;
            long now = System.currentTimeMillis();
            JSONObject jo;
            MlsWire wire = new MlsWire();
            String inid;
            String addr;
            String grid;
            int sb;
            int n4;
            try {
                jo = new JSONObject(val);
                if (jo.getLong("t") > now) return;
                n4 = jo.getInt("n") + 1;
                inid = jo.getString("i");
                addr = jo.getString("a");
                grid = jo.getString("g");
                sb = jo.getInt("s");
                wire.mime = MlsWire.MT;
                wire.id = jo.optString("d", null);
                wire.era = jo.getString("e");
                wire.auth = jo.getString("u");
                wire.orig = jo.optString("o", null);
                wire.body = Base64.getDecoder().decode(jo.getString("b"));
            } catch (JSONException | IllegalArgumentException ex) {
                RcsClient.err(key + " has an invalid entry, dropped", ex);
                db.del(key);
                return;
            }
            String msid = wire.id != null ? wire.id : inid;
            String rto = grid.isEmpty() ? addr : grid;
            if (grid.isEmpty() && Numbers.blocked(cx, addr)) { // Messages (fork): blocked since it was stored
                db.del(key);
                return;
            }
            try {
                Lin lctx = open(cx, line);
                app(lctx, new Dbs(cx, db, sb), inid, addr, grid, wire);
                clr(db, g4, tk, line, msid, wire.orig);
                RcsClient.p("mls in: message " + msid + " from " + addr + " landed on local try " + n4 + " of " + RMAX);
                if (g4 == null || tk == null) RcsClient.p("receipt: line " + line + " has no client / token, no delivered receipt for " + msid);
                else if (!Tgm.rcon(cx, Db.RDLV, rto)) RcsClient.p("receipt: delivered is off for " + rto);
                else dlv(g4, tk, lctx, rto, msid, wire);
                return;
            } catch (IOException | GeneralSecurityException | RuntimeException ex) {
                flog(msid, addr, grid, wire, "local try " + n4 + " of " + RMAX, ex);
            }
            if (n4 >= RMAX) {
                db.del(key);
                nrep(cx, line, g4, tk, rto, msid, wire);
                return;
            }
            long wait = RBAS << (n4 - 1);
            try {
                db.sv(key, jo.put("n", n4).put("t", now + wait).toString());
            } catch (JSONException ex) {
                RcsClient.err("updating " + key + ", entry dropped: ", ex);
                db.del(key);
                return;
            }
            RcsClient.p("mls in: message " + msid + " gets local try " + (n4 + 1) + " of " + RMAX + " in " + wait + " ms");
        }
    }

    /**
     * Gets the time of the next due local retry.
     * @param db app database
     * @return the due time in ms since the epoch, 0 for an invalid entry, or {@code Long.MAX_VALUE} when nothing waits
     */
    static long due(Db db) {
        long nx = Long.MAX_VALUE;
        for (Map.Entry<String, String> en : db.kvm("mr:").entrySet()) {
            try {
                nx = Math.min(nx, new JSONObject(en.getValue()).getLong("t"));
            } catch (JSONException ex) {
                RcsClient.err(en.getKey() + " has an invalid entry, due now", ex);
                nx = 0L;
            }
        }
        return nx;
    }

    /**
     * Drops the local retry entries of a landed part and of the message it resends, and acks a held message it resends.
     * @param db   app database
     * @param g4   the Tachyon client of the line, or null when the line is gone
     * @param tk   the verified auth token, or null when the line has none
     * @param line the line in E.164
     * @param msid the id of the landed part
     * @param orig the Original-Message-ID of the part, or null
     */
    private static void clr(Db db, Tgm g4, byte[] tk, String line, String msid, String orig) {
        db.del("mr:" + line + ":" + msid);
        db.del("pfr:" + line + ":" + msid);
        if (orig == null) return;
        String k4 = "mr:" + line + ":" + orig;
        if (!db.gv(k4).isEmpty()) {
            db.del(k4);
            RcsClient.p("mls in: resend " + msid + " landed, local retry of " + orig + " dropped");
        }
        String k5 = "pfr:" + line + ":" + orig;
        String hid = db.gv(k5);
        if (hid.isEmpty()) return;
        db.del(k5);
        db.sv("pfa:" + hid, msid);
        RcsClient.p("mls in: resend " + msid + " landed for held message " + orig + ", inbox id " + hid);
        if (g4 == null || tk == null) {
            RcsClient.p("mls in: line " + line + " has no client / token, held message " + hid + " gets its ack on its next try");
            return;
        }
        int gs;
        try {
            gs = Tgm.gst(g4.ackMsg(tk, Collections.singletonList(hid)));
        } catch (IOException ex) {
            RcsClient.err("acking held message " + hid + ", it gets its ack on its next try: ", ex);
            return;
        }
        RcsClient.p("mls in: held message " + hid + " acked, grpc-status " + gs);
        if (gs != 0) return;
        db.del("pfa:" + hid);
        db.del("pfn:" + hid);
    }

    /**
     * Sends a signed failed-to-decrypt report for a held message/mls part, so the sender resends it, like Bugle (bs6/ddpx.smali L934, bs10/ddpq.smali L575, L767).
     * @param cx   app context
     * @param db   app database
     * @param g4   the Tachyon client of the line
     * @param tk   the verified auth token
     * @param inid the inbox id of the held message
     * @param b4   the InboxMessage bytes
     */
    static void hold(Context cx, Db db, Tgm g4, byte[] tk, String inid, byte[] b4) {
        String addr = "";
        String grid = "";
        MlsWire wire = null;
        try {
            Pbr rd = new Pbr(b4);
            while (rd.more()) {
                rd.next();
                if (rd.fld == 8 && rd.wt == 2) addr = RcsClient.idn(rd.blob());
                else if (rd.fld == 10 && rd.wt == 2) grid = RcsClient.gid(rd.blob());
                else if (rd.fld == 12 && rd.wt == 2) wire = MlsWire.read(rd.blob());
                else rd.skip();
            }
        } catch (IOException ex) {
            RcsClient.err("reading held message " + inid + ", no failed-to-decrypt report: ", ex);
            return;
        }
        if (wire == null || !MlsWire.MT.equals(wire.mime)) {
            RcsClient.p("mls in: held message " + inid + " has no message/mls part, no failed-to-decrypt report");
            return;
        }
        String line = g4.msis();
        String msid = wire.id != null ? wire.id : inid;
        String rto = grid.isEmpty() ? addr : grid;
        String key = "pfr:" + line + ":" + msid;
        synchronized (lk(line)) {
            if (!db.gv(key).isEmpty()) {
                RcsClient.p("mls in: held message " + inid + " waits for the resend of " + msid + ", its failed-to-decrypt report went already");
                return;
            }
            if (!Tgm.rcon(cx, Db.RDLV, rto)) {
                RcsClient.p("receipt: delivered is off for " + rto + ", no failed-to-decrypt report for held message " + msid);
                return;
            }
            try {
                fsig(open(cx, line), g4, tk, rto, msid, wire);
            } catch (IOException | GeneralSecurityException | RuntimeException ex) {
                RcsClient.err("sending signed failed receipt for held message " + msid + ": ", ex);
                return;
            }
            db.sv(key, inid);
            RcsClient.p("mls in: held message " + inid + " got a signed failed-to-decrypt report for " + msid + " to " + rto + ", it waits for the resend");
        }
    }

    /**
     * Sends a failed-to-decrypt report for a part that failed every local try, like Bugle (bs2/dcjs.smali L1385, bs2/dchd.smali L266). The signed form goes first, and the unencrypted DELIVERY_FAILED form goes when the signed one fails.
     * @param cx   app context
     * @param line the line in E.164
     * @param g4   the Tachyon client of the line, or null when the line is gone
     * @param tk   the verified auth token, or null when the line has none
     * @param rto  the sender in E.164, or the group id for a group message
     * @param msid the id of the failed message
     * @param wire the parsed part
     */
    private static void nrep(Context cx, String line, Tgm g4, byte[] tk, String rto, String msid, MlsWire wire) {
        if (g4 == null || tk == null) {
            RcsClient.p("receipt: line " + line + " has no client / token, no failed-to-decrypt report for " + msid);
            return;
        }
        if (!Tgm.rcon(cx, Db.RDLV, rto)) {
            RcsClient.p("receipt: delivered is off for " + rto + ", no failed-to-decrypt report for " + msid);
            return;
        }
        RcsClient.p("mls in: message " + msid + " failed " + RMAX + " local tries, a negative delivery receipt goes to " + rto + ", go/mls-client-failure-reason=4");
        try {
            fsig(open(cx, line), g4, tk, rto, msid, wire);
            return;
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            RcsClient.err("sending signed failed receipt for " + msid + ", the unencrypted form goes next: ", ex);
        }
        try {
            Http.Rsp rsp = g4.rcpt(rto, 3, msid, Tgm.rfmt(System.currentTimeMillis()), tk, "");
            RcsClient.p("receipt: unencrypted failed for " + msid + " grpc-status " + Tgm.gst(rsp));
        } catch (IOException ex) {
            RcsClient.err("sending unencrypted failed receipt for " + msid + ": ", ex);
        }
    }

    /**
     * Signs and sends a failed-to-decrypt receipt in the current epoch of the group, like Bugle (bs3/ddpk.smali c() L2138).
     * @param lctx the line inputs
     * @param g4   the Tachyon client of the line
     * @param tk   the verified auth token
     * @param rto  the sender in E.164, or the group id for a group message
     * @param msid the id of the failed message
     * @param wire the parsed part, for its group id
     * @throws IOException              when the group id doesn't parse, the sign fails / the server answers a grpc-status other than 0
     * @throws GeneralSecurityException when the store fails
     * @throws IllegalStateException    when the native engine refuses an input, as it does for a group the line doesn't hold
     */
    private static void fsig(Lin lctx, Tgm g4, byte[] tk, String rto, String msid, MlsWire wire) throws IOException, GeneralSecurityException {
        String rid = RcsMls.mxid(UUID.randomUUID());
        Mls.Rd rdr = new Mls.Rd(wire.body);
        rdr.u16();
        rdr.u16();
        byte[] gpid = rdr.v();
        byte[] stat = lctx.stor.load(lctx.line, CHAT).state();
        long erid = gera(lctx, stat, gpid);
        byte[][] outs = MlsNative.exe(MlsNative.SGN, comn(lctx, stat, gpid,
                new byte[]{(byte) 0xF0, 2}, new byte[0], RcsMls.encodeDlv(rid, erid, msid, 2, 4)));
        if (outs.length != 4) throw new IOException("MLS sign has an invalid output");
        int gst = Tgm.gst(g4.mrcpt(rto, rid, msid, outs[1], null, erid, true, tk));
        if (gst != 0) throw new IOException("error sending signed failed receipt " + rid + ": grpc-status " + gst);
        RcsClient.p("receipt: signed failed-to-decrypt " + rid + " for " + msid + ", era " + erid + ", grpc-status 0");
    }

    /**
     * Reads the Era-ID of a part for a log line.
     * @param wire the parsed part
     * @return the Era-ID, or the read error text
     */
    private static String era(MlsWire wire) {
        try {
            return Long.toString(wire.era());
        } catch (IOException ex) {
            return "unreadable (" + ex.getMessage() + ")";
        }
    }

    /**
     * Decrypts one message/mls part and lands its text as an MLS row. The checks run before the
     * state commits: an application message, the CPIM epoch authenticator, a sender certificate
     * that names tel:addr, the group Era-ID, the AuthenticatedData and the generation.
     * A part with no CPIM Message-ID takes the inbox id, as Bugle sends it. The AuthenticatedData
     * check then binds that id to the ciphertext. A resend (Original-Message-ID) of a message that
     * already landed gets skipped, like Bugle (bs6/ddpx.smali L717).
     * @param lctx the line inputs
     * @param sink the database sink
     * @param inid the inbox id
     * @param addr the sender in E.164
     * @param grid the group id for the thread, or an empty string for a one to one thread
     * @param wire the parsed part
     * @return the inbox id to ack
     * @throws IOException when a header, the framing or a check fails
     * @throws GeneralSecurityException when the store or a certificate parse fails
     * @throws IllegalStateException when the native engine refuses the message
     */
    static String app(Lin lctx, Snk sink, String inid, String addr, String grid, MlsWire wire)
            throws IOException, GeneralSecurityException {
        String msid = wire.id != null ? wire.id : inid;
        String rpid = "a:" + msid;
        flush(lctx, sink);
        if (!sink.gv(kvid("mx:", lctx, rpid)).isEmpty()) return inid;
        if (!sink.gv(kvid("mx:", lctx, "c:r:" + msid)).isEmpty()) return inid; // Messages (fork): a reaction that landed
        if (wire.orig != null) {
            RcsClient.p("mls in: message " + msid + " resends " + wire.orig);
            if (!sink.gv(kvid("mx:", lctx, "a:" + wire.orig)).isEmpty()) {
                RcsClient.p("mls in: " + wire.orig + " already landed, resend " + msid + " not stored");
                return inid;
            }
        }
        if (!addr.startsWith("+")) throw new IOException("message/mls sender " + addr + " is not an E.164 number");
        long erid = wire.era();
        byte[] auth = wire.auth();
        MlsChatStore.Snapshot snap = lctx.stor.load(lctx.line, CHAT);
        byte[][] outs = MlsNative.exe(MlsNative.RCV, comn(lctx, snap.state(), new byte[0], wire.body));
        if (outs.length != 12 || !"application".equals(new String(outs[1], StandardCharsets.US_ASCII)))
            throw new IOException("message/mls part " + inid + " is not an MLS application message");
        if (!Arrays.equals(outs[8], auth)) throw new IOException("MLS epoch authenticator differs from the CPIM header");
        if (!tels(cert(outs[5]), addr)) throw new IOException("MLS sender certificate does not name tel:" + addr);
        if (gera(lctx, outs[0], outs[11]) != erid) throw new IOException("MLS group Era-ID differs from the CPIM header");
        RcsMls.App appm = RcsMls.decodeApp(outs[2], outs[3], msid, erid);
        if (appm.generation != rdu32(outs[6])) throw new IOException("MLS application generation differs from the verified message");
        // Messages (fork): a reaction names its target in the inner CPIM headers; it goes on that message, not into
        // the chat as text. The header names (no values) are logged so a new peer's format shows in a shared log.
        if (appm.headers.length > 0) RcsClient.p("mls in: " + msid + " inner headers " + headerNames(appm.headers));
        if (wire.outer.length > 0) RcsClient.p("mls in: " + msid + " outer headers " + headerNames(wire.outer));
        if (sink.drops(addr, grid)) {
            RcsClient.p("mls in: " + msid + " from a blocked number, dropped");
            lctx.stor.receive(lctx.line, CHAT, snap.revision(), outs[0], utf8("c:r:" + msid), new byte[0], "");
            flush(lctx, sink);
            return inid;
        }
        String[][] allHeaders = java.util.stream.Stream.concat(java.util.Arrays.stream(appm.headers),
                java.util.Arrays.stream(wire.outer)).toArray(String[][]::new);
        String[] reaction = Tgm.reaction(allHeaders, appm.text);
        if (reaction != null) Tgm.typingDone(sink.chatOf(grid.isEmpty() ? sink.tid(addr, 0) : sink.tid(grid, 1)), addr); // Messages (fork)
        if (reaction != null && sink.reaction(reaction[0], msid, addr, reaction[1], "1".equals(reaction[2]))) {
            lctx.stor.receive(lctx.line, CHAT, snap.revision(), outs[0], utf8("c:r:" + msid), new byte[0], "");
            flush(lctx, sink);
            return inid;
        }
        sink.sv(kvid("mt:", lctx, rpid), Long.toString(grid.isEmpty() ? sink.tid(addr, 0) : sink.tid(grid, 1)));
        lctx.stor.receive(lctx.line, CHAT, snap.revision(), outs[0], utf8(rpid), appm.text.getBytes(StandardCharsets.UTF_8), addr);
        flush(lctx, sink);
        if (wire.orig != null) sink.sv(kvid("mx:", lctx, "a:" + wire.orig), "1");
        return inid;
    }

    /**
     * Messages (fork): words inner header names for the log: namespace end + name, with dashes as spaces so the
     * shared log's long-token filter keeps them readable. Values are never logged.
     * @param headers the headers
     * @return the names, comma separated
     */
    private static String headerNames(String[][] headers) {
        StringBuilder sb = new StringBuilder();
        for (String[] h : headers) {
            String space = h[0].replaceAll("^.*[:/](?=[^:/]+[:/]?$)", "").replace(":", "");
            if (sb.length() > 0) sb.append(", ");
            sb.append(space.isEmpty() ? "" : space + " ").append(h[1].replace('-', ' '));
        }
        return sb.toString();
    }

    /**
     * Signs and sends a delivered receipt for a landed MLS message (RCC.16 7.6).
     * @param g4 the Tachyon client of the line
     * @param tk the verified auth token
     * @param lctx the line inputs
     * @param addr the sender in E.164, or the group id for a group message
     * @param msid the id of the landed message
     * @param wire the parsed part
     */
    private static void dlv(Tgm g4, byte[] tk, Lin lctx, String addr, String msid, MlsWire wire) {
        try {
            String rid = RcsMls.mxid(UUID.randomUUID());
            long erid = wire.era();
            Mls.Rd rdr = new Mls.Rd(wire.body);
            rdr.u16();
            rdr.u16();
            byte[] gpid = rdr.v();
            byte[][] outs = MlsNative.exe(MlsNative.SGN, comn(lctx, lctx.stor.load(lctx.line, CHAT).state(), gpid,
                    new byte[]{(byte) 0xF0, 2}, new byte[0], RcsMls.encodeDlv(rid, erid, msid, 1, 0)));
            if (outs.length != 4) throw new IOException("MLS sign has an invalid output");
            Http.Rsp rsp = g4.mrcpt(addr, rid, msid, outs[1], outs[3], erid, false, tk);
            RcsClient.p("receipt: signed delivered " + rid + " for " + msid + " grpc-status " + Tgm.gst(rsp));
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            RcsClient.err("error sending signed delivered receipt for " + msid + ": ", ex);
        }
    }

    /**
     * Hands each pending receive record of the line to the sink. An application record lands
     * one row in its stored thread. Each record then gets its landed mark and completes.
     * @param lctx the line inputs
     * @param sink the database sink
     * @throws IOException when a record has no stored thread or an unknown replay id form
     * @throws GeneralSecurityException when the store fails
     * @throws IllegalStateException when the sink holds a row with the same id and other content
     */
    static void flush(Lin lctx, Snk sink) throws IOException, GeneralSecurityException {
        for (MlsChatStore.ReceiveRecord recd : lctx.stor.pendingReceive(lctx.line, CHAT)) {
            String rpid = new String(recd.replayId(), StandardCharsets.UTF_8);
            if (rpid.startsWith("a:")) {
                String thid = sink.gv(kvid("mt:", lctx, rpid));
                if (thid.isEmpty()) throw new IOException("MLS receive " + rpid + " has no stored thread");
                sink.mrow(Long.parseLong(thid), lctx.line, rpid.substring(2), recd.from,
                        new String(recd.plaintext(), StandardCharsets.UTF_8));
            } else if (!rpid.startsWith("c:")) {
                throw new IOException("MLS receive " + rpid + " has an unknown replay id form");
            }
            sink.sv(kvid("mx:", lctx, rpid), "1");
            lctx.stor.completeReceive(lctx.line, CHAT, lctx.stor.load(lctx.line, CHAT).revision(), recd.replayId());
        }
    }

    /**
     * Reads the KeyPackageRefs that a Welcome names, in wire order.
     * @param wlcm an MLSMessage that holds a Welcome
     * @return the new_member refs
     * @throws IOException when the bytes are not an mls10 Welcome of suite 0x0002, or bytes trail
     */
    static List<byte[]> refs(byte[] wlcm) throws IOException {
        Mls.Rd rdr = new Mls.Rd(wlcm);
        if (rdr.u16() != 1 || rdr.u16() != 3) throw new IOException("MLS Welcome is not an mls10 welcome MLSMessage");
        if (rdr.u16() != 2) throw new IOException("MLS Welcome cipher suite is not 0x0002");
        Mls.Rd secs = rdr.sub();
        List<byte[]> outs = new ArrayList<>();
        while (!secs.end()) {
            outs.add(secs.v());
            secs.v();
            secs.v();
        }
        rdr.v();
        rdr.fin("MLS Welcome");
        return outs;
    }

    /**
     * Reads the leaf certificate of one native roster entry and checks it against the entry key.
     * @param ent the entry: index u32, packed chain, SubjectPublicKeyInfo
     * @return the leaf certificate
     * @throws IOException when the framing is invalid, or the keys differ
     * @throws GeneralSecurityException when the certificate does not parse
     */
    private static X509Certificate cert(byte[] ent) throws IOException, GeneralSecurityException {
        byte[][] flds = MlsNative.unpack(ent);
        if (flds.length != 3 || flds[0].length != 4) throw new IOException("MLS sender entry framing is invalid");
        byte[][] chain = MlsNative.unpack(flds[1]);
        if (chain.length == 0) throw new IOException("MLS sender has no certificate chain");
        X509Certificate leaf = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(chain[0]));
        if (!Arrays.equals(leaf.getPublicKey().getEncoded(), flds[2])) throw new IOException("MLS sender key differs from its certificate");
        return leaf;
    }

    /**
     * Tells whether a certificate names a number as a tel URI in its subjectAltName.
     * @param leaf the certificate
     * @param addr the number in E.164
     * @return true when one URI entry equals tel: and the number
     * @throws CertificateParsingException when the extension does not parse
     */
    static boolean tels(X509Certificate leaf, String addr) throws CertificateParsingException {
        Collection<List<?>> sans = leaf.getSubjectAlternativeNames();
        if (sans == null) return false;
        for (List<?> name : sans) {
            if (Integer.valueOf(6).equals(name.get(0)) && ("tel:" + addr).equals(name.get(1))) return true;
        }
        return false;
    }

    /**
     * Reads the Era-ID of a group with native op 15.
     * @param lctx the line inputs
     * @param stat a state that holds the group
     * @param gpid the MLS group id
     * @return the Era-ID
     * @throws IOException when the group has no Era-ID extension
     * @throws IllegalStateException when the native engine refuses an input
     */
    private static long gera(Lin lctx, byte[] stat, byte[] gpid) throws IOException {
        byte[][] outs = MlsNative.exe(MlsNative.GCT, comn(lctx, stat, gpid));
        if (outs.length != 3 || outs[1].length != 4) throw new IOException("MLS group lacks its Era-ID extension");
        return rdu32(outs[1]);
    }

    /**
     * Builds the native input: the five common fields, then the operation fields.
     * @param lctx the line inputs
     * @param stat the state
     * @param tail the operation fields
     * @return the input fields
     * @throws IOException when a field does not pack
     */
    private static byte[][] comn(Lin lctx, byte[] stat, byte[]... tail) throws IOException {
        byte[][] head = {stat, MlsNative.pack(lctx.chain), lctx.skey, MlsNative.pack(lctx.roots),
                MlsNative.u64(System.currentTimeMillis() / 1000)};
        byte[][] outs = Arrays.copyOf(head, head.length + tail.length);
        System.arraycopy(tail, 0, outs, head.length, tail.length);
        return outs;
    }

    /**
     * Reads one exact big-endian u32.
     * @param data four bytes
     * @return the value
     * @throws IOException when the length is not four
     */
    private static long rdu32(byte[] data) throws IOException {
        Mls.Rd rdr = new Mls.Rd(data);
        long val = rdr.u32();
        rdr.fin("MLS u32 field");
        return val;
    }

    /**
     * Builds a Db key value name for one receive of the line.
     * @param pref "mx:" for the landed mark, or "mt:" for the thread id
     * @param lctx the line inputs
     * @param rpid the replay id
     * @return the key
     */
    private static String kvid(String pref, Lin lctx, String rpid) {
        return pref + lctx.line + ":" + rpid;
    }

    /**
     * Encodes text as UTF-8.
     * @param text the text
     * @return the bytes
     */
    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Messages (fork): sends the MLS-signed delivered receipt for an encrypted file, like {@link #dlv} does for an
     * encrypted text. The group comes from the {@code <mls-file>} MLSMessage.
     * @param cx   app context
     * @param g4   the Tachyon client of the line
     * @param tk   the verified auth token
     * @param addr the sender in E.164
     * @param msid the id of the file message
     * @param msg  the {@code <mls-file>} MLSMessage bytes
     * @param era  the Era-ID header value
     */
    static void fileDlv(Context cx, Tgm g4, byte[] tk, String addr, String msid, byte[] msg, String era) {
        if (!Tgm.rcon(cx, Db.RDLV, addr)) {
            RcsClient.p("receipt: delivered is off for " + addr);
            return;
        }
        try {
            synchronized (lk(g4.msis())) {
                Lin lctx = open(cx, g4.msis());
                String rid = RcsMls.mxid(UUID.randomUUID());
                long erid = Long.parseLong(era == null ? "" : era.trim());
                Mls.Rd rdr = new Mls.Rd(msg);
                rdr.u16();
                rdr.u16();
                byte[] gpid = rdr.v();
                byte[][] outs = MlsNative.exe(MlsNative.SGN, comn(lctx, lctx.stor.load(lctx.line, CHAT).state(), gpid,
                        new byte[]{(byte) 0xF0, 2}, new byte[0], RcsMls.encodeDlv(rid, erid, msid, 1, 0)));
                if (outs.length != 4) throw new IOException("MLS sign has an invalid output");
                Http.Rsp rsp = g4.mrcpt(addr, rid, msid, outs[1], outs[3], erid, false, tk);
                RcsClient.p("receipt: signed delivered " + rid + " for encrypted file " + msid + " grpc-status " + Tgm.gst(rsp));
            }
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            RcsClient.err("error sending signed delivered receipt for encrypted file " + msid + ": ", ex);
        }
    }

    /**
     * Messages (fork): opens the {@code <mls-file>} MLS message of an encrypted file transfer w/ the chat's MLS
     * state, the same checks as an incoming text (epoch authenticator, sender certificate, Era-ID). The opened
     * payload holds the file keys; it's kept under kv fk:&lt;id&gt; so a redelivery (e.g. after a failed download)
     * can still open the file, because an MLS message opens only once.
     * @param cx   app context
     * @param db   app database
     * @param msis our line
     * @param inid the inbox id
     * @param addr the sender in E.164
     * @param msg  the MLSMessage bytes
     * @param era  the Era-ID header value
     * @param auth the Epoch-Authenticator header value (base64)
     * @return the decrypted SecretPayload bytes
     * @throws IOException when a check fails / the message was opened before w/o a kept key
     * @throws GeneralSecurityException when the store / a certificate fails
     */
    static byte[] fileInfo(Context cx, Db db, String msis, String inid, String addr, byte[] msg, String era, String auth)
            throws IOException, GeneralSecurityException {
        String kept = db.gv("fk:" + inid);
        if (!kept.isEmpty()) return java.util.Base64.getDecoder().decode(kept);
        if (era == null || auth == null) throw new IOException("the encrypted file has no " + (era == null ? "Era-ID" : "Epoch-Authenticator") + " header");
        synchronized (lk(msis)) {
            Lin lctx = open(cx, msis);
            Dbs sink = new Dbs(cx, db, -1);
            String rpid = "c:f:" + inid;
            flush(lctx, sink);
            if (!sink.gv(kvid("mx:", lctx, rpid)).isEmpty()) throw new IOException("the key message of " + inid + " was opened before and its key is gone");
            long erid;
            try {
                erid = Long.parseLong(era.trim());
            } catch (NumberFormatException ex) {
                throw new IOException("the encrypted file has an invalid Era-ID", ex);
            }
            byte[] eauth = java.util.Base64.getDecoder().decode(auth.trim());
            MlsChatStore.Snapshot snap = lctx.stor.load(lctx.line, CHAT);
            byte[][] outs = MlsNative.exe(MlsNative.RCV, comn(lctx, snap.state(), new byte[0], msg));
            if (outs.length != 12 || !"application".equals(new String(outs[1], StandardCharsets.US_ASCII)))
                throw new IOException("the file key message is not an MLS application message");
            if (!Arrays.equals(outs[8], eauth)) throw new IOException("the file key message's epoch authenticator differs from the header");
            if (!tels(cert(outs[5]), addr)) throw new IOException("the file key message's sender certificate does not name tel:" + addr);
            if (gera(lctx, outs[0], outs[11]) != erid) throw new IOException("the file key message's Era-ID differs from the header");
            lctx.stor.receive(lctx.line, CHAT, snap.revision(), outs[0], utf8(rpid), new byte[0], "");
            flush(lctx, sink);
            db.sv("fk:" + inid, java.util.Base64.getEncoder().encodeToString(outs[2]));
            return outs[2];
        }
    }
}
