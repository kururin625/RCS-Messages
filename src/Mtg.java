// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Starts a 1:1 MLS group from this line and sends message/mls into it in the form Bugle uses.
 * Target: new file Mtg.java beside MlsIn.java. The group state lives in the MlsIn.CHAT row of
 * the line, so MlsIn.ctl and MlsIn.app read the answers of the peer with no change.
 */
final class Mtg {
    private static final int GINF = 10, TADD = 11, MADD = 13;
    private static final long MBB = 300000L, MBC = 86400000L;

    /** Says MLS can't work for a chat, so a send may go out w/o MLS. */
    static final class NoMls extends IOException {
        /**
         * Builds the refusal.
         * @param m4 the reason
         */
        NoMls(String m4) {
            super(m4);
        }
    }

    /** Says the server refused the 1:1 group id as in use, so the next try picks a new one. */
    static final class Rgid extends IOException {
        /**
         * Builds the refusal.
         * @param m4 the server text
         */
        Rgid(String m4) {
            super(m4);
        }
    }

    /** Holds one new group: the state after the accept and the CreateMlsConversation fields. */
    static final class Plan {
        final byte[] stat, gpid, wlcm, ginf, tree, eaut;

        /**
         * Holds the values.
         * @param stat the line state after op 4 and op 10, with the group at epoch 1
         * @param gpid the group id, UUID text in UTF-8
         * @param wlcm the Welcome MLSMessage
         * @param ginf the GroupInfo MLSMessage of epoch 1
         * @param tree the ratchet tree of epoch 1
         * @param eaut the epoch authenticator of epoch 1
         */
        Plan(byte[] stat, byte[] gpid, byte[] wlcm, byte[] ginf, byte[] tree, byte[] eaut) {
            this.stat = stat;
            this.gpid = gpid;
            this.wlcm = wlcm;
            this.ginf = ginf;
            this.tree = tree;
            this.eaut = eaut;
        }
    }

    /** Holds one sealed message/mls send: the entry id, the content part and the request body. */
    static final class Snd {
        final String msid;
        final byte[] part, body;

        /**
         * Holds the values.
         * @param msid the entry id, which the AAD also names
         * @param part the Lgrcd content part of entry field 12
         * @param body the SendMessage request
         */
        Snd(String msid, byte[] part, byte[] body) {
            this.msid = msid;
            this.part = part;
            this.body = body;
        }
    }

    /**
     * Builds a new group with the peer at the given Era-ID and group id.
     * @param lin  the line inputs
     * @param stat the current line state
     * @param peer the peer number in E.164
     * @param kpms the claimed KeyPackage MLSMessages of the peer, in KDS order
     * @param era  the Era-ID
     * @param gtxt the group id, UUID text in UTF-8
     * @return the plan, with the state after the accept
     * @throws NoMls                    when a peer got no KeyPackage
     * @throws IOException              when an output has the wrong framing / the roster check fails
     * @throws GeneralSecurityException when a roster certificate does not parse
     * @throws IllegalStateException    when the native engine refuses an input, with its text
     */
    static Plan make(MlsIn.Lin lin, byte[] stat, String[] peers, List<byte[]> kpms, long era, byte[] gtxt) throws IOException, GeneralSecurityException {
        byte[][] grp = MlsNative.exe(MlsNative.GRP, inpt(lin, stat, Mls.u32b(era), gtxt));
        if (grp.length != 4) throw new IOException("MLS create output framing is invalid");
        byte[] gpid = grp[1];
        boolean one = kpms.size() == 1;
        byte[][] add = one
                ? MlsNative.exe(TADD, inpt(lin, grp[0], gpid, kpms.get(0), new byte[0]))
                : MlsNative.exe(MADD, inpt(lin, grp[0], gpid, MlsNative.pack(kpms.toArray(new byte[0][])), new byte[0]));
        if (add.length != (one ? 7 : 6)) throw new IOException("MLS add output framing is invalid");
        byte[][] wels = MlsNative.unpack(add[2]);
        if (wels.length != 1) throw new IOException("MLS add gave " + wels.length + " Welcome messages");
        byte[][] acc = MlsNative.exe(MlsNative.ACC, inpt(lin, add[0], gpid));
        if (acc.length != 4) throw new IOException("MLS accept output framing is invalid");
        check(lin, acc[3], peers, kpms.size());
        byte[][] info = MlsNative.exe(GINF, inpt(lin, acc[0], gpid));
        if (info.length != 5) throw new IOException("MLS GroupInfo output framing is invalid");
        return new Plan(info[0], gpid, wels[0], info[1], add[3], acc[2]);
    }

    /**
     * Makes a fresh 1:1 group id.
     * @return a random dashed UUID as UTF-8 text
     */
    static byte[] ngid() {
        return UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reads the group id from a GetMlsGroupInfo answer.
     * @param gres the unframed Lgqeq answer
     * @return the group id from the GroupContext of the GroupInfo in Lgqeq f4 Lgqes f1
     * @throws IOException when the answer has no GroupInfo / the GroupInfo isn't an mls10 group_info MLSMessage
     */
    private static byte[] gtid(byte[] gres) throws IOException {
        byte[] gqes = Tgm.fld(gres, 4);
        byte[] ginf = gqes == null ? null : Tgm.fld(gqes, 1);
        if (ginf == null) throw new IOException("answer from GetMlsGroupInfo has no GroupInfo");
        Mls.Rd rdr = new Mls.Rd(ginf);
        if (rdr.u16() != 1 || rdr.u16() != 4) throw new IOException("answer from GetMlsGroupInfo has an invalid GroupInfo");
        rdr.u16();
        rdr.u16();
        return rdr.v();
    }

    /**
     * Builds the CreateMlsConversation request of bs6/dbyq.smali 213-743: the peer phone Lgqvh,
     * and Lgqdy {1 id, 2 Lgqea {2 Lgqfb {2 Welcome, 3 GroupInfo, 4 epoch authenticator, 5 tree}}}
     * with no commit in Lgqfb field 1.
     * @param kdsc the KDS client of the line, for the RCS header
     * @param tokn the RCS-scope token
     * @param peer the peer number in E.164
     * @param msid the Lgqdy id, made by RcsMls.mxid
     * @param plan the plan from make
     * @return the Lgqeg bytes
     */
    static byte[] body(Tgm kdsc, byte[] tokn, String to, String msid, Plan plan) {
        return kdsc.cmc(tokn, to, msid, Tgm.gfb(new byte[0], plan.wlcm, plan.ginf, plan.eaut, plan.tree));
    }

    /**
     * Builds the content part of a message/mls entry in the order Bugle sends it (bs6/dclw.smali a()). It carries no IMDN header.
     * @param ctxt the PrivateMessage MLSMessage
     * @param era  the Era-ID
     * @param eaut the epoch authenticator of the epoch that encrypts
     * @param orig the id of the message this one resends, or null
     * @return the Lgrcd bytes for entry field 12
     */
    static byte[] part(byte[] ctxt, long era, byte[] eaut, String orig) {
        byte[] pt = Tgm.grcc(MlsWire.MT, ctxt);
        byte[] ea = Tgm.grca(MlsWire.NS, "Epoch-Authenticator", Base64.getEncoder().encodeToString(eaut));
        byte[] eh = Tgm.grca(MlsWire.NS, "Era-ID", Long.toString(era));
        return orig == null ? Tgm.grch(pt, ea, eh) : Tgm.grch(pt, ea, eh, Tgm.grca(MlsWire.NS, "Original-Message-ID", orig));
    }

    /**
     * Reads the cached mls-kds tag value of each peer, the KDS hint Bugle puts in a claim (bs6/ddlr.smali L1700).
     * @param dbh   app database
     * @param peers the peer numbers in E.164
     * @return the hint of each peer, in the order of {@code peers}
     * @throws NoMls when a peer has no cached hint / a hint that isn't a number
     */
    static int[] khs(Db dbh, String[] peers) throws NoMls {
        int[] o4 = new int[peers.length];
        for (int n4 = 0; n4 < peers.length; n4++) {
            String h4 = dbh.gv("kh:" + Db.ckey(peers[n4]));
            if (!h4.matches("[0-9]{1,9}")) throw new NoMls(peers[n4] + " has an invalid mls-kds tag: '" + h4 + "'");
            o4[n4] = Integer.parseInt(h4);
        }
        return o4;
    }

    /**
     * Makes a 1:1 MLS group with the peer and posts CreateMlsConversation for it to the Mls service on {@code host}.
     * @param lin  the line inputs
     * @param dbh  app database
     * @param kdsc the KDS client of the line, with its API key
     * @param tokn the RCS-scope token
     * @param peer the peer number in E.164
     * @param host the Tachyon host of the line
     * @return the plan of the new group
     * @throws NoMls                    when a peer has no mls-kds hint / KDS gives fewer KeyPackages than peers / CreateMlsConversation gets an MlsError Bugle doesn't retry
     * @throws Rgid                     when the server refuses the 1:1 group id as in use
     * @throws IOException              when a call fails, a check fails, or the store write fails
     * @throws GeneralSecurityException when a certificate or the store fails
     * @throws IllegalStateException    when the native engine refuses an input
     */
    static Plan start(MlsIn.Lin lin, Db dbh, Tgm kdsc, byte[] tokn, String to, String[] peers, String host) throws IOException, GeneralSecurityException {
        Http.Rsp gmir = Tgm.hpost(host, Tgm.MLS, "GetMlsGroupInfo", kdsc.gmib(tokn, to));
        long era;
        byte[] gtxt;
        if (gmir.code == 200 && Tgm.gst(gmir) == 5) {
            era = 1;
            gtxt = to.matches("[0-9a-f]{32}") ? to.getBytes(StandardCharsets.UTF_8) : ngid();
        } else {
            byte[] gres = Tgm.pay(gmir, "GetMlsGroupInfo");
            era = Tgm.gera(gres) + 1;
            gtxt = gtid(gres);
        }
        boolean one = peers.length == 1 && to.equals(peers[0]);
        gtxt = ownGroup(dbh, lin.line, to, one, gtxt); // Messages (fork)
        String nkey = "mn:" + lin.line + ":" + to, ogid = new String(gtxt, StandardCharsets.UTF_8);
        String[] rg = dbh.gv(nkey).split(" ", 2);
        if (one && rg.length == 2 && rg[0].equals(ogid)) {
            RcsClient.p("mls: server refused 1:1 group " + ogid + " as in use, using replacement " + rg[1]);
            gtxt = rg[1].getBytes(StandardCharsets.UTF_8);
        }
        RcsClient.p("mls: " + lin.line + " sets up " + to + " at era " + era + ", group " + new String(gtxt, StandardCharsets.UTF_8));
        List<byte[]> kpms = Tgm.ckps(kdsc.krpc("ClaimKeyPackages", kdsc.ckp(tokn, khs(dbh, peers), peers)));
        RcsClient.p("mls: KDS gave " + kpms.size() + " KeyPackage(s) for " + peers.length + " peer(s) of " + to);
        if (kpms.size() < peers.length) throw new NoMls("KDS gave " + kpms.size() + " KeyPackage(s) for " + peers.length + " peer(s)");
        String msid = RcsMls.mxid(UUID.randomUUID());
        synchronized (MlsIn.lk(lin.line)) {
            MlsChatStore.Snapshot snap = lin.stor.load(lin.line, MlsIn.CHAT);
            Plan plan = make(lin, snap.state(), peers, kpms, era, gtxt);
            Http.Rsp cmr = Tgm.hpost(host, Tgm.MLS, "CreateMlsConversation", body(kdsc, tokn, to, msid, plan));
            try {
                Tgm.pay(cmr, "CreateMlsConversation");
            } catch (RcsClient.RegFail ex) {
                int me, rsn;
                try {
                    me = Tgm.mle(cmr);
                    rsn = Tgm.mlr(cmr);
                } catch (IOException e4) {
                    RcsClient.p("mls: CreateMlsConversation for " + to + " has an invalid mlserror-bin trailer: " + e4);
                    throw ex;
                }
                RcsClient.p("mls: CreateMlsConversation for " + to + " got MlsError " + me + ", reason " + rsn + ": " + ex.getMessage());
                if (one && me == 13 && rsn == 28) {
                    String nw = new String(ngid(), StandardCharsets.UTF_8);
                    dbh.sv(nkey, ogid + " " + nw);
                    RcsClient.p("mls: server refused 1:1 group " + new String(gtxt, StandardCharsets.UTF_8) + " as in use, next try uses " + nw);
                    throw new Rgid(ex.getMessage());
                }
                if (dead(me)) throw new NoMls(ex.getMessage() + " (" + Tgm.mln(me) + ")");
                throw ex;
            }
            lin.stor.advance(lin.line, MlsIn.CHAT, snap.revision(), plan.stat);
            dbh.sv("mx:" + lin.line + ":c:" + msid, "1");
            return plan;
        }
    }

    /**
     * Messages (fork): the server names the group id for a new setup. An id that another chat already uses would replace
     * that chat's encryption, and its messages would then be encrypted for the wrong person. A 1:1 chat gets a fresh id
     * instead, a group chat can't be set up.
     * @param dbh  app database
     * @param line the line in E.164
     * @param to   the chat: a number, or an RCS group id
     * @param one  true for a 1:1 chat
     * @param gtxt the group id from the server
     * @return the group id to use
     * @throws IOException when the id belongs to another chat and this is a group chat
     */
    static byte[] ownGroup(Db dbh, String line, String to, boolean one, byte[] gtxt) throws IOException {
        String gid = new String(gtxt, StandardCharsets.UTF_8), owner = MlsIn.chatOfGroup(dbh, line, gid);
        boolean taken = owner != null && !owner.equals(to) || one && gid.matches("[0-9a-f]{32}"); // that's what group chats use
        if (!taken) return gtxt;
        RcsClient.p("mls: the server named a group for " + to + " that belongs to another chat, not used");
        if (!one) throw new IOException("The server named the encryption of another chat for this group.");
        return ngid();
    }

    /**
     * Messages (fork): stops a send in a 1:1 chat when anyone but that person is in its encryption.
     * @param lin  the line inputs
     * @param peer the peer number in E.164, or a group id, which isn't checked here
     * @param rost the packed roster
     * @throws IOException when someone else is in it
     */
    private static void onlyPeer(MlsIn.Lin lin, String peer, byte[] rost) throws IOException, GeneralSecurityException {
        if (!peer.startsWith("+")) return;
        List<String> others = MlsRoster.strangers(rost, lin.chain[0], lin.line, java.util.Collections.singleton(peer));
        if (others.isEmpty()) return;
        RcsClient.p("mls: " + others.size() + " member(s) in the encryption of " + peer + " aren't part of the chat, nothing sent");
        throw new IOException("Someone who isn't part of this chat is in its encryption. Nothing sent.");
    }

    /**
     * Encrypts one text for a group and commits the new state with the part to the outbox.
     * The AAD is the Bugle form of RcsMls.encodeAad with the entry id and the Era-ID of the group.
     * @param lin the line inputs
     * @param tokn the RCS-scope token
     * @param peer the peer number in E.164
     * @param gpid the group id
     * @param text the text
     * @param orig the id of the message this one resends, or null
     * @return the sealed send
     * @throws IOException when an output has the wrong framing, the group has no Era-ID, or the store write fails
     * @throws GeneralSecurityException when the store fails
     * @throws IllegalStateException when the native engine refuses an input
     */
    static Snd seal(MlsIn.Lin lin, byte[] tokn, String peer, byte[] gpid, String text, String orig) throws IOException, GeneralSecurityException {
        return seal(lin, tokn, peer, gpid, text, orig, "");
    }

    /**
     * Messages (fork): seals one text w/ inner CPIM message headers (a reaction), see {@link #seal}.
     * @param heads the header lines for the inner CPIM, each ending in CRLF, or empty for none
     */
    static Snd seal(MlsIn.Lin lin, byte[] tokn, String peer, byte[] gpid, String text, String orig, String heads)
            throws IOException, GeneralSecurityException {
        String msid = RcsMls.mxid(UUID.randomUUID());
        synchronized (MlsIn.lk(lin.line)) {
            MlsChatStore.Snapshot snap = lin.stor.load(lin.line, MlsIn.CHAT);
            byte[][] stas = MlsNative.exe(MlsNative.STA, inpt(lin, snap.state(), gpid));
            if (stas.length != 5) throw new IOException("MLS status output framing is invalid");
            onlyPeer(lin, peer, stas[4]); // Messages (fork)
            byte[][] ctls = MlsNative.exe(MlsNative.GCT, inpt(lin, stas[0], gpid));
            if (ctls.length != 3 || ctls[1].length != 4) throw new IOException("MLS group lacks its Era-ID extension");
            long era = rdu32(ctls[1]);
            byte[][] encs = MlsNative.exe(MlsNative.ENC, inpt(lin, ctls[0], gpid, RcsMls.encodeAad(msid, era),
                    RcsMls.encodeApp(rdu32(stas[3]), heads, text)));
            if (encs.length != 6 || !Arrays.equals(encs[3], stas[3])) throw new IOException("MLS key generation differs from the status");
            byte[] part = part(encs[1], era, encs[5], orig);
            byte[] body = new Tgm(Tgm.jms(lin.line), "", lin.line, true).mbody(peer, msid, part, tokn);
            lin.stor.send(lin.line, MlsIn.CHAT, snap.revision(), encs[0], msid.getBytes(StandardCharsets.UTF_8), part);
            return new Snd(msid, part, body);
        }
    }

    /**
     * Checks whether a group carries the end_mls extension.
     * @param lin  the line inputs
     * @param gpid the group id
     * @return true when the group ended MLS
     * @throws IOException              when the native output framing is invalid
     * @throws GeneralSecurityException when the store fails
     * @throws IllegalStateException    when the native engine refuses an input
     */
    static boolean over(MlsIn.Lin lin, byte[] gpid) throws IOException, GeneralSecurityException {
        synchronized (MlsIn.lk(lin.line)) {
            byte[][] ctls = MlsNative.exe(MlsNative.GCT, inpt(lin, lin.stor.load(lin.line, MlsIn.CHAT).state(), gpid));
            if (ctls.length != 3 || ctls[2].length != 1) throw new IOException("MLS group controls framing is invalid");
            return ctls[2][0] != 0;
        }
    }

    /**
     * Marks one sent message as acknowledged in the outbox.
     * @param lin the line inputs
     * @param msid the entry id
     * @throws IOException when the id is not pending, or the store write fails
     * @throws GeneralSecurityException when the store fails
     */
    static void done(MlsIn.Lin lin, String msid) throws IOException, GeneralSecurityException {
        synchronized (MlsIn.lk(lin.line)) {
            lin.stor.ack(lin.line, MlsIn.CHAT, lin.stor.load(lin.line, MlsIn.CHAT).revision(), msid.getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Seals one text, posts SendMessage to the Tachygram host of the line and marks the send done after gRPC status 0.
     * A failed post leaves the part in the outbox.
     * @param lin the line inputs
     * @param tokn the RCS-scope token
     * @param peer the peer number in E.164
     * @param gpid the group id
     * @param text the text
     * @param orig the id of the message this one resends, or null
     * @return the entry id
     * @throws IOException when the seal, the post or the ack fails, with the server text
     * @throws GeneralSecurityException when the store fails
     * @throws IllegalStateException when the native engine refuses an input
     */
    static String send(MlsIn.Lin lin, byte[] tokn, String peer, byte[] gpid, String text, String orig) throws IOException, GeneralSecurityException {
        return send(lin, tokn, peer, gpid, text, orig, "");
    }

    /**
     * Messages (fork): seals and sends one text w/ inner CPIM message headers (a reaction), see {@link #send}.
     * @param heads the header lines for the inner CPIM, each ending in CRLF, or empty for none
     */
    static String send(MlsIn.Lin lin, byte[] tokn, String peer, byte[] gpid, String text, String orig, String heads)
            throws IOException, GeneralSecurityException {
        Snd snd = seal(lin, tokn, peer, gpid, text, orig, heads);
        Tgm.pay(Tgm.jpost(lin.line, Tgm.MSG, "SendMessage", snd.body), "SendMessage");
        done(lin, snd.msid);
        return snd.msid;
    }

    /**
     * Runs the Advanced screen action mlsgo: makes a group with the peer when Db holds none for
     * the pair, then sends the check text 69616D6E657264 into it. Db key "mg:" + line + ":" + peer
     * holds the group id text.
     * @param cntx app context
     * @param kdsc the KDS client of the line, with its API key
     * @param tokn the RCS-scope token
     * @param line the line in E.164
     * @param peer the peer number in E.164
     * @return one line for the result box
     * @throws IOException when a step fails, with its text
     * @throws GeneralSecurityException when a key or the store fails
     * @throws IllegalStateException when the native engine refuses an input
     */
    static String trial(Context cntx, Tgm kdsc, byte[] tokn, String line, String peer) throws IOException, GeneralSecurityException {
        Db dbh = new Db(cntx);
        try {
            boolean had = !dbh.gv("mg:" + line + ":" + peer).isEmpty();
            String gtxt = grp(cntx, dbh, kdsc, tokn, line, peer, new String[]{peer});
            if (gtxt.isEmpty()) return "No MLS for " + peer + ", nothing sent. The log has the reason";
            String made = had ? "" : "Made MLS group " + gtxt + ". ";
            return made + "Sent message/mls " + send(MlsIn.open(cntx, line), tokn, peer, gtxt.getBytes(StandardCharsets.UTF_8), "69616D6E657264", null);
        } finally {
            dbh.close();
        }
    }

    /**
     * Tells if an MlsError from CreateMlsConversation means MLS can't work for the chat (Bugle bs10/ddhj.smali a(), minus UNKNOWN).
     * @param me the wire MlsError, or a value below zero when the answer has none
     * @return true for UNPARSABLE_COMMIT, MISMATCHED_CONFIRMATION_TAG, ENCRYPTION_NOT_AVAILABLE, INVALID_COMMIT, INVALID_INPUT, MLS_GROUP_HAS_END_MLS, MISSING_MLS_CONTROL_MESSAGE, MLS_GROUP_NOT_FOUND, and ERA_ADVANCEMENT_QUOTA_REACHED
     */
    static boolean dead(int me) {
        switch (me) {
            case 6: case 7: case 10: case 11: case 13: case 14: case 15: case 16: case 17: return true;
            default: return false;
        }
    }

    /**
     * Gets the 1:1 MLS group id for a line and a peer, making the group when Db holds none for the pair.
     * @param cntx app context
     * @param dbh  app database
     * @param kdsc the KDS client of the line, with its API key
     * @param tokn the RCS-scope token
     * @param line the line in E.164
     * @param peer the peer number in E.164
     * @return the group id text, or an empty string when MLS can't work for the chat
     * @throws IOException              when the line has no MLS cert, a call fails, a check fails, or an earlier setup error still backs off
     * @throws GeneralSecurityException when a key or the store fails
     * @throws IllegalStateException    when the native engine refuses an input
     */
    static String grp(Context cntx, Db dbh, Tgm kdsc, byte[] tokn, String line, String to, String[] peers) throws IOException, GeneralSecurityException {
        String gkey = "mg:" + line + ":" + to;
        String gtxt = dbh.gv(gkey);
        if (!gtxt.isEmpty()) return gtxt;
        String bkey = "mb:" + line + ":" + to;
        String[] bk = dbh.gv(bkey).split(",", 3);
        long now = System.currentTimeMillis();
        int nf = bk.length == 3 ? Integer.parseInt(bk[0]) : 0;
        if (nf > 0 && now < Long.parseLong(bk[1])) {
            RcsClient.p("mls: setup for " + to + " backs off until " + java.time.Instant.ofEpochMilli(Long.parseLong(bk[1])) + " after " + nf + " failure(s): " + bk[2]);
            throw new IOException("MLS setup backs off until " + java.time.Instant.ofEpochMilli(Long.parseLong(bk[1])) + ": " + bk[2]);
        }
        String host = Tgm.bare(cntx.getSharedPreferences(Cid.PRF, 0).getString("acs_imh_" + line, RcsClient.RGD));
        MlsIn.Lin lin = MlsIn.open(cntx, line);
        try {
            Plan pl;
            boolean rg = false, tr = false;
            while (true) {
                try {
                    pl = start(lin, dbh, kdsc, tokn, to, peers, host);
                    break;
                } catch (Rgid ex) {
                    if (rg) throw ex;
                    rg = true;
                    RcsClient.p("mls: setup for " + to + " runs again with the replacement group id");
                } catch (IOException | GeneralSecurityException | IllegalStateException ex) {
                    if (tr || ex instanceof NoMls) throw ex;
                    tr = true;
                    RcsClient.p("mls: setup for " + to + " failed, trying again at once: " + ex);
                }
            }
            gtxt = new String(pl.gpid, StandardCharsets.UTF_8);
        } catch (NoMls ex) {
            RcsClient.p("mls: no MLS for " + to + ", the send goes w/o MLS: " + ex.getMessage());
            dbh.del(bkey);
            return "";
        } catch (IOException | GeneralSecurityException | IllegalStateException ex) {
            long nx = now + Math.min(MBB << Math.min(nf, 20), MBC);
            dbh.sv(bkey, (nf + 1) + "," + nx + "," + ex.getMessage());
            RcsClient.p("mls: setup for " + to + " failed (" + (nf + 1) + " in a row), backing off until " + java.time.Instant.ofEpochMilli(nx) + ": " + ex);
            throw ex;
        }
        dbh.sv(gkey, gtxt);
        dbh.del(bkey);
        dbh.del("mn:" + line + ":" + to);
        return gtxt;
    }

    /**
     * Checks the roster after the accept: this line once, and each other member with a leaf that
     * names tel: and the peer number, with the roster key equal to the leaf key.
     * @param lin the line inputs
     * @param rost the packed roster from op 4
     * @param peer the peer number in E.164
     * @param devs the count of added KeyPackages
     * @throws NoMls       when a peer got no KeyPackage
     * @throws IOException when the count, the framing, a key or a number differs
     * @throws GeneralSecurityException when a certificate does not parse
     */
    private static void check(MlsIn.Lin lin, byte[] rost, String[] peers, int devs) throws IOException, GeneralSecurityException {
        byte[][] rows = MlsNative.unpack(rost);
        if (rows.length != devs + 1) throw new IOException("MLS group holds " + rows.length + " members, not " + (devs + 1));
        int self = 0;
        int[] hits = new int[peers.length];
        for (byte[] row : rows) {
            byte[][] flds = MlsNative.unpack(row);
            if (flds.length != 3 || flds[0].length != 4) throw new IOException("MLS roster member framing is invalid");
            byte[][] chan = MlsNative.unpack(flds[1]);
            if (chan.length == 0) throw new IOException("MLS roster member has no certificate chain");
            X509Certificate leaf = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(chan[0]));
            if (!Arrays.equals(leaf.getPublicKey().getEncoded(), flds[2])) throw new IOException("MLS roster key differs from its certificate");
            if (Arrays.equals(chan[0], lin.chain[0])) {
                self++;
                continue;
            }
            int at = -1;
            for (int n4 = 0; n4 < peers.length && at < 0; n4++) if (MlsIn.tels(leaf, peers[n4])) at = n4;
            if (at < 0) throw new IOException("MLS KeyPackage certificate does not name tel:" + String.join(" or tel:", peers));
            hits[at]++;
        }
        if (self != 1) throw new IOException("MLS group holds this line " + self + " times");
        for (int n4 = 0; n4 < peers.length; n4++) if (hits[n4] == 0) throw new NoMls("KDS gave no KeyPackage for " + peers[n4]);
    }

    /**
     * Builds the native input: the five common fields, then the operation fields.
     * @param lin the line inputs
     * @param stat the state
     * @param tail the operation fields
     * @return the input fields
     * @throws IOException when a field does not pack
     */
    static byte[][] inpt(MlsIn.Lin lin, byte[] stat, byte[]... tail) throws IOException {
        byte[][] head = {stat, MlsNative.pack(lin.chain), lin.skey, MlsNative.pack(lin.roots),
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
     * Messages (fork): encrypts the FileInfo of an encrypted file transfer as an MLS application message in the
     * group (the {@code <mls-file>} part), the AAD naming the transfer's message id like a text. The group state
     * advances at once; the message itself rides in the FT-HTTP document, not the MLS outbox.
     * @param lin  the line inputs
     * @param peer the peer number in E.164
     * @param gpid the group id
     * @param msid the message id of the transfer
     * @param info the RCC.16 FileInfo protobuf
     * @return the MLSMessage bytes, the Era-ID and the epoch authenticator
     * @throws IOException when an output has the wrong framing / the group has no Era-ID / the store write fails
     * @throws GeneralSecurityException when the store fails
     */
    static Object[] sealFile(MlsIn.Lin lin, String peer, byte[] gpid, String msid, byte[] info) throws IOException, GeneralSecurityException {
        synchronized (MlsIn.lk(lin.line)) {
            MlsChatStore.Snapshot snap = lin.stor.load(lin.line, MlsIn.CHAT);
            byte[][] stas = MlsNative.exe(MlsNative.STA, inpt(lin, snap.state(), gpid));
            if (stas.length != 5) throw new IOException("MLS status output framing is invalid");
            onlyPeer(lin, peer, stas[4]);
            byte[][] ctls = MlsNative.exe(MlsNative.GCT, inpt(lin, stas[0], gpid));
            if (ctls.length != 3 || ctls[1].length != 4) throw new IOException("MLS group lacks its Era-ID extension");
            if (ctls[2].length == 1 && ctls[2][0] != 0) throw new IOException("the encrypted chat ended (end_mls)");
            long era = rdu32(ctls[1]);
            byte[][] encs = MlsNative.exe(MlsNative.ENC, inpt(lin, ctls[0], gpid, RcsMls.encodeAad(msid, era),
                    RcsMls.encodeFileApp(rdu32(stas[3]), info)));
            if (encs.length != 6 || !Arrays.equals(encs[3], stas[3])) throw new IOException("MLS key generation differs from the status");
            lin.stor.advance(lin.line, MlsIn.CHAT, snap.revision(), encs[0]);
            return new Object[]{encs[1], era, encs[5]};
        }
    }
}
