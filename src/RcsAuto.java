// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** Picks a message transport, and sends, retries, and tracks RCS messages. */
final class RcsAuto {
    /**
     * The transports {@link #pick} can choose.
     */
    enum Way { MLS, ETF, WAIT, RCS, SMS, MMS, LOOK }
    static final String AFB = "afb";
    static final String ESAV = ", error saving the send state: ";
    static final String RTRY = "Not sent, trying again: ";
    private static final long CAP = 3600000L;
    private static final long DAY = 86400000L;
    private static final long FB = 300000L;
    private static final long LATE = 3600000L;
    private static final long AGE = 3L * DAY;
    private static final Object[] GATES = new Object[32];
    private static final java.util.concurrent.atomic.AtomicInteger RUNS = new java.util.concurrent.atomic.AtomicInteger();
    static { java.util.Arrays.setAll(GATES,n -> new Object()); }
    /**
     * Not instantiable.
     */
    private RcsAuto() {}

    /**
     * Picks the lock object for a thread.
     * @param th the thread id
     * @return a shared lock, the same one for the same thread
     */
    static Object gate(long th) { return GATES[Long.hashCode(th) & (GATES.length - 1)]; }

    /**
     * Selects the route from the chat settings, current MLS channel and line registration.
     * @param mode the chat transport mode
     * @param fp   the chat encryption pick
     * @param used true when the thread has local history
     * @param live true when an accepted MLS channel exists
     * @param reg  true when the line has an RCS registration
     * @param many true for a group
     * @param file true when the message has an attachment
     * @param caps the capability bits from a lookup / -1 before a lookup
     * @return the transport
     */
    static Way pick(int mode, int fp, boolean used, boolean live, boolean reg, boolean many, boolean file, int caps) {
        boolean auto = mode == Db.AUTO || mode == Db.E2EE;
        if (auto && live && fp != Db.PETF) return Way.MLS;
        if (auto && used) return Way.WAIT;
        if (auto && fp == Db.PETF) return reg && !many && !file ? Way.ETF : Way.WAIT;
        if (auto && (fp == Db.PMLS || mode == Db.E2EE)) return Way.WAIT;
        if (mode == Db.RCS) return reg ? Way.RCS : Way.WAIT;
        if (mode == Db.AUTO && reg) {
            if (caps < 0) return Way.LOOK;
            if ((caps & 1) != 0) return Way.RCS;
        }
        return many || file ? Way.MMS : Way.SMS;
    }

    /**
     * Encodes a phone or group identifier in the selected line's RCS registration scope.
     * @param ad    the phone number / group id
     * @param group true when {@code ad} is a group id
     * @return the encoded destination
     */
    static byte[] dest(String ad, boolean group) {
        Pbw p = new Pbw(); p.num(1,group ? Tgm.GROUP : Tgm.PHONE); p.str(2,ad); p.str(3,Tgm.APP); return p.out();
    }

    /**
     * Adds the caller's existing registration without app impersonation or enrollment.
     * @param tok the registration token
     * @return the encoded request header
     */
    static byte[] head(byte[] tok) {
        Pbw p = new Pbw(); p.str(1,UUID.randomUUID().toString()); p.str(3,Tgm.APP); p.raw(6,tok); p.raw(7,Tgm.ver());
        Pbw q = new Pbw(); q.num(2,27); p.raw(16,q.out()); p.num(202,2); return p.out();
    }

    /**
     * Sends a unary request to an RCS service.
     * @param ms   the line number
     * @param svc  the service path
     * @param fn   the method name
     * @param body the request
     * @return the answer body, or an empty array when the answer has none
     * @throws RcsClient.RegFail when the service refuses the call, with the gRPC status mapped from HTTP when the answer names none
     * @throws IOException       when the connection fails / the TachyonError trailer doesn't decode
     */
    private static byte[] post(String ms, String svc, String fn, byte[] body) throws IOException {
        Http.Rsp rsp = Tgm.jpost(ms,svc,fn,body);
        int gs = Tgm.gst(rsp);
        if (rsp.code != 200 || gs != 0) throw new RcsClient.RegFail(Tgm.why(fn,rsp),rsp.code,gs < 0 ? hgs(rsp.code) : gs,RcsClient.tce(rsp));
        return rsp.body == null || rsp.body.length == 0 ? new byte[0] : Tgm.dfr5(rsp.body);
    }

    /**
     * Messages (fork): sends one request to the Group service (see {@link GroupChat}).
     * @param ms   the line number
     * @param fn   the method name
     * @param body the request
     * @return the answer body
     * @throws IOException when the call fails / the server says no
     */
    static byte[] postGroupRequest(String ms, String fn, byte[] body) throws IOException {
        return post(ms,Tgm.GRP,fn,body);
    }

    /**
     * Maps an HTTP code to a gRPC status, per https://github.com/grpc/grpc/blob/master/doc/http-grpc-status-mapping.md.
     * @param ht the HTTP code
     * @return the gRPC status
     */
    static int hgs(int ht) {
        switch (ht) {
            case 400: return 13;
            case 401: return 16;
            case 403: return 7;
            case 404: return 12;
            case 429: case 502: case 503: case 504: return 14;
            default: return 2;
        }
    }

    /**
     * Sorts a send error the way Bugle does (s17 Q4, bs7/gcdm.smali b(), gRPC table at 1213-1232).
     * @param ex the error
     * @return 3 to refresh the registration and post once more w/o a queued retry (gRPC 16 w/o a TachyonError, bs7/gcdm.smali gives it ERROR_NO_RETRY), 2 to refresh the registration and retry, 1 to retry, 0 for no retry
     */
    static int kind(Exception ex) {
        if (!(ex instanceof RcsClient.RegFail)) return ex instanceof IOException ? 1 : 0;
        RcsClient.RegFail rf = (RcsClient.RegFail) ex;
        int tc = rf.tachyon;
        if (tc == 4 || tc == 5 || tc == 11 || tc == 39) return 2;
        if (tc <= 0 && rf.grpc == 16) return 3;
        if (tc == 32 || tc >= 34 && tc <= 37 || tc == 40 || tc == 47) return 0;
        int gr = rf.grpc;
        return gr == 0 || gr == 3 || gr >= 5 && gr <= 7 || gr == 9 || gr == 11 || gr == 12 || gr == 15 || gr == 16 ? 0 : 1;
    }

    /**
     * Uses one lookup for the whole membership. Never guesses support for a missing member.
     * @param ms the line number
     * @param pe the phone numbers
     * @param tk the registration token
     * @return the capability bits all members share
     * @throws IOException when the lookup fails
     */
    static int caps(String ms, String[] pe, byte[] tk) throws IOException {
        if (pe.length == 0) return 0;
        byte[] r = look(ms,pe,tk);
        int all = 15;
        for (String n : pe) all &= RcsClient.cbits(r,n);
        return all;
    }

    /**
     * Looks up the RCS caps of the members and caches the bits of each number.
     * @param db the app database
     * @param ms the line number
     * @param pe the phone numbers
     * @param tk the registration token
     * @return the capability bits all members share
     * @throws IOException when the lookup fails
     */
    static int caps(Db db, String ms, String[] pe, byte[] tk) throws IOException {
        if (pe.length == 0) return 0;
        byte[] r = look(ms,pe,tk);
        int all = 15 | RcsClient.GSMA; // Messages (fork): keep the GSMA standard bit
        for (String n : pe) {
            int b = RcsClient.cbits(r,n); db.cps(n,b); all &= b;
            db.sv("kh:" + Db.ckey(n),RcsClient.tagv(r,n,Tgm.MTAG[0][0]));
        }
        return all;
    }

    /**
     * Gets the RCS caps the members share, like Bugle's cached caps provider (bs2/bmpb.smali, bs2/bmox.smali).
     * @param db the app database
     * @param ms the line number
     * @param pe the phone numbers
     * @param tk the registration token
     * @return the capability bits all members share (the stale cache bits / 0 when the lookup fails)
     */
    static int capc(Db db, String ms, String[] pe, byte[] tk) {
        int cp = db.cpb(pe,RcsClient.CPT,RcsClient.CPN);
        if (cp >= 0) return cp;
        try {
            return caps(db,ms,pe,tk);
        } catch (IOException ex) {
            int od = db.cpb(pe,Long.MAX_VALUE,Long.MAX_VALUE);
            RcsClient.err("looking up caps, using " + (od < 0 ? "no caps" : "stale caps " + od),ex);
            return Math.max(od,0);
        }
    }

    /**
     * Sends a LookupRegistered call for the members.
     * @param ms the line number
     * @param pe the phone numbers
     * @param tk the registration token
     * @return the unframed reply
     * @throws IOException when the lookup fails
     */
    private static byte[] look(String ms, String[] pe, byte[] tk) throws IOException {
        Pbw p = new Pbw(); p.raw(1,head(tk));
        for (String n : pe) p.raw(2,dest(n,false));
        p.bit(3,true);
        return post(ms,Tgm.REG,"LookupRegistered",p.out());
    }

    /**
     * Returns fresh normalized recipients without changing the saved display values.
     * @param cx  any context
     * @param tel the sending line
     * @param pe  the phone numbers
     * @return the normalized numbers
     * @throws IOException when a number is invalid / listed twice
     */
    static String[] nums(Context cx, Tel tel, String[] pe) throws IOException {
        TelephonyManager tm = cx.getSystemService(TelephonyManager.class).createForSubscriptionId(tel.sid);
        String iso = tm.getSimCountryIso();
        String[] out = pe.clone(); java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int n = 0; n < out.length; n++) {
            String num = PhoneNumberUtils.normalizeNumber(out[n]);
            if (!num.matches("\\+[1-9][0-9]{1,14}")) num = PhoneNumberUtils.formatNumberToE164(num,iso == null ? "" : iso.toUpperCase(Locale.ROOT));
            if (num == null || !seen.add(num)) throw new IOException("Check the participant numbers and country codes.");
            out[n] = num;
        }
        return out;
    }

    /**
     * Creates one ordinary RCS group for first use and keeps it on its sending line.
     * @param db  the app database
     * @param th  the thread id
     * @param tel the sending line
     * @param pe  the other members
     * @param tk  the registration token
     * @param cp  the caps bits the members share, or -1 when unknown / not checked (mode RCS)
     * @return the group id
     * @throws IOException when the group belongs to another line / a member of a new group has no RCS / the create call fails
     */
    static String group(Db db, long th, Tel tel, String[] pe, byte[] tk, int cp) throws IOException {
        String id = db.rgid(th);
        if (!id.isEmpty()) {
            if (!tel.msis.equals(db.gv("rgl:" + th))) throw new IOException("This RCS group belongs to another sending line.");
            return id;
        }
        if (cp >= 0 && (cp & 1) == 0) throw new IOException("a group member has no RCS");
        String key = "rgi:" + th + ":" + tel.msis;
        id = db.gv(key);
        if (id.isEmpty()) { id = UUID.randomUUID().toString().replace("-", ""); db.sv(key,id); }
        Pbw p = new Pbw(); p.raw(1,head(tk)); p.raw(2,dest(id,true));
        if (!db.loc(th)) {
            Pbw m = new Pbw(); m.str(1,"is_upgrade_from_mms_group"); m.str(2,"1");
            Pbw f = new Pbw(); f.raw(9,m.out()); p.raw(3,f.out());
        }
        p.raw(4,dest(tel.msis,false));
        for (String n : pe) { if (!n.equals(tel.msis)) p.raw(4,dest(n,false)); }
        post(tel.msis,Tgm.GRP,"CreateGroup",p.out());
        db.sv("rgl:" + th,tel.msis); db.rgid(th,id);
        String[] al = java.util.Arrays.copyOf(pe,pe.length + 1); al[pe.length] = tel.msis; db.gadd(id,true,al);
        return id;
    }

    /**
     * Lists the other members of an RCS group.
     * @param gi   the group id
     * @param self the number of the line
     * @param tk   the registration token
     * @return the E.164 numbers of the other members
     * @throws IOException when the lookup fails / the group has no other member
     */
    static String[] ros(String gi, String self, byte[] tk) throws IOException {
        Pbw p = new Pbw(); p.raw(1,head(tk)); p.raw(2,dest(gi,true));
        byte[] g = Tgm.fld(post(self,Tgm.GRP,"GetGroupInfo",p.out()),2);
        if (g == null) throw new IOException("GetGroupInfo gave no group for " + gi);
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        Pbr r = new Pbr(g);
        while (r.more()) {
            r.next();
            if (r.fld != 6 || r.wt != 2) { r.skip(); continue; }
            byte[] m = Tgm.fld(r.blob(),1);
            String n = m == null ? "" : RcsClient.idn(m);
            if (n.matches("\\+[1-9][0-9]{1,14}") && !n.equals(self)) out.add(n);
        }
        if (out.isEmpty()) throw new IOException("GetGroupInfo gave no other member for " + gi);
        return out.toArray(new String[0]);
    }

    /**
     * Uploads one file to the RCS content server of a line. The server url is the ACS value
     * ftHTTPCSURI that Acs.sav stores from each full configuration. With no stored url,
     * autoconfiguration runs w/ the ACS back-off.
     * @param cx   any context of the app
     * @param wire the Tachygram client of the line
     * @param ln   the line
     * @param nm   the file name
     * @param mt   the file type
     * @param fb   the file bytes
     * @param tk   the registration token
     * @return the blob url at index 0 and its expiry at index 1
     * @throws IOException when the ACS back-off still runs / autoconfiguration names no content server / the upload fails
     */
    private static String[] upload(Context cx, Tgm wire, Tel ln, String nm, String mt, byte[] fb, byte[] tk) throws IOException {
        android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
        String bs = sp.getString("acs_fts_" + ln.msis,"");
        if (bs.isEmpty()) {
            RcsClient.p("upload: " + ln.msis + " has no stored content server, running autoconfiguration w/ the ACS back-off");
            Cfg c6 = RcsClient.pacs(cx,ln);
            bs = c6 == null ? "" : RcsClient.pick(c6.pick(Cfg.FKEY),"");
        }
        if (bs.isEmpty()) throw new IOException("No RCS content server (ftHTTPCSURI) stored for " + ln.msis + ". Autoconfiguration sends it with the next full configuration.");
        return wire.upf(bs,nm,mt,fb,tk);
    }

    /**
     * Records a successful handoff without changing it to a failed send if the history write fails, and starts the not delivered tracker for a direct chat.
     * @param cx  any context
     * @param db  the app database
     * @param th  the chat thread
     * @param ad  the recipient number, or an empty string for no tracker
     * @param id  the wire message ID
     * @param row the row key
     * @param tx  the text
     * @param ur  the attachment uri, or null
     * @param mt  the attachment media type, or null
     * @param wt  the transport kind
     * @param rp  the reply row key, or empty
     * @return the result text
     */
    private static String kept(Context cx, Db db, long th, String ad, String id, long row, String tx, String ur, String mt, int wt, String rp) {
        String res = (wt == Db.WETF ? "etouffee" : wt == Db.WMLS ? "mls" : "rcs") + " grpc-status 0, " + id;
        try {
            long now = System.currentTimeMillis();
            String key = db.add(row,1,tx,now,wt,Db.SSENT,ur,mt,null);
            db.lnk(id,key);
            if (!rp.isEmpty()) db.setReplyTo(key,rp);
            if (!ad.isEmpty() && Tgm.rcon(cx,3,ad)) {
                db.sv("nd:" + key,th + "," + now + ",0," + ad);
                plan(cx,db);
            }
            earlyReceipt(cx,db,id,key);
        }
        catch (android.database.SQLException | SecurityException | IllegalStateException | IllegalArgumentException ex) {
            return res + ". History write failed: " + ex.getMessage();
        }
        return res;
    }

    /**
     * Messages (fork): applies a receipt that arrived before the row of this sent message was stored.
     * @param cx  any context
     * @param db  the store
     * @param id  the wire message id
     * @param key the row key
     */
    private static void earlyReceipt(Context cx, Db db, String id, String key) {
        int rc = db.takeParkedReceipt(id);
        if (rc <= Db.RNONE) return;
        db.urk(key, rc);
        if (rc >= Db.RDLV) got(cx,db,id);
        RcsClient.p("receipt: " + Db.rnm(rc) + " for " + id + " came before its row, applied to " + key);
    }

    /**
     * Gets the mime type of an attachment.
     * @param cx any context
     * @param ur the attachment uri, or null
     * @return the type, application/octet-stream when the provider names none, or null for no attachment
     */
    private static String type(Context cx, String ur) {
        if (ur == null) return null;
        String mt = cx.getContentResolver().getType(android.net.Uri.parse(ur));
        return mt == null ? "application/octet-stream" : mt;
    }

    /**
     * Gets the text of an error.
     * @param ex the error
     * @return the message, or the class name when it has none
     */
    private static String txt(Exception ex) {
        String m = ex.getMessage();
        return m == null ? ex.getClass().getName() : ex instanceof java.net.UnknownHostException || ex instanceof java.net.SocketTimeoutException ? ex.toString() : m;
    }

    /**
     * Stores an outgoing row as sending, w/ a fresh wire id and a retry entry.
     * @param db  the store
     * @param th  the chat thread
     * @param row the provider thread of the row
     * @param tx  the text
     * @param ur  the attachment uri, or null
     * @param mt  the attachment type, or null
     * @param xp  the transport, Db.WRCS or Db.WETF
     * @param rq  the row key this one answers, or an empty string
     * @param wi  the wire id, or an empty string for a fresh one
     * @return the row key
     * @throws IllegalStateException when the provider refuses the row
     */
    private static String keep(Db db, long th, long row, String tx, String ur, String mt, int xp, String rq, String wi) {
        long now = System.currentTimeMillis();
        String key = db.add(row,1,tx,now,xp,Db.SSEND,ur,mt,null);
        db.lnk(wi.isEmpty() ? RcsMls.mxid(UUID.randomUUID()) : wi,key);
        if (!rq.isEmpty()) db.setReplyTo(key,rq);
        db.sv("rt:" + key,th + "," + now + ",0," + now);
        return key;
    }

    /**
     * Builds a SendMessage request.
     * @param to the recipient
     * @param wr the wrapped message
     * @param tk the registration token
     * @return the request
     */
    private static byte[] req(byte[] to, byte[] wr, byte[] tk) {
        Pbw p = new Pbw(); p.raw(1,to); p.raw(2,wr); p.raw(3,head(tk)); p.num(15,0); return p.out();
    }

    /**
     * Posts a message, and posts it once more w/ a fresh RCS token on gRPC 16 / TachyonError 4, 5, 11, or 39.
     * @param cx   any context
     * @param line the sending line
     * @param to   the recipient
     * @param wr   the wrapped message
     * @param tk   the registration token
     * @throws RcsClient.RegFail when the service refuses the message
     * @throws IOException       when the connection fails / the token refresh fails
     */
    private static void out(Context cx, Tel line, byte[] to, byte[] wr, byte[] tk) throws IOException {
        try {
            post(line.msis,Tgm.MSG,"SendMessage",req(to,wr,tk));
        } catch (RcsClient.RegFail ex) {
            if (kind(ex) < 2) throw ex;
            post(line.msis,Tgm.MSG,"SendMessage",req(to,wr,RcsClient.r16(cx,line)));
        }
    }

    /**
     * Sends a legacy encrypted text over an existing direct session.
     * @param cx   any context
     * @param db   the store
     * @param th   the chat thread
     * @param row  the provider thread of the row
     * @param line the sending line
     * @param ad   the recipient number
     * @param tx   the text
     * @param tk   the registration token
     * @param wi   the wire id, or an empty string for a fresh one
     * @return the service result line, a retry line, or "Send failed: " w/ the error
     * @throws IOException when the recipient has no session
     */
    static String etf(Context cx, Db db, long th, long row, Tel line, String ad, String tx, byte[] tk, String wi) throws IOException {
        if (!RcsClient.etf(cx,db).has(ad)) throw new IOException("No legacy encrypted session for this recipient.");
        String key = keep(db,th,row,tx,null,null,Db.WETF,"",wi);
        try {
            return eship(cx,db,th,key,line,ad,tx,tk);
        } catch (IOException | RuntimeException ex) {
            return miss(cx,db,th,key,kind(ex),txt(ex));
        }
    }

    /**
     * Sends a text into the 1:1 MLS group of the peer and stores it as an MLS row.
     * @param cx   app context
     * @param db   app database
     * @param th   the thread
     * @param line the sending line
     * @param pe   the peer the way the thread stores it
     * @param to   the peer in E.164
     * @param gp   the group id text
     * @param tx   the text
     * @param tk   the RCS-scope token
     * @return the service result line
     * @throws IOException                            when the seal, the post / the ack fails
     * @throws java.security.GeneralSecurityException when the MLS store fails
     */
    static String mls(Context cx, Db db, long th, Tel line, String pe, String to, String gp, String tx, byte[] tk)
            throws IOException, java.security.GeneralSecurityException {
        String id = Mtg.send(MlsIn.open(cx,line.msis),tk,to,gp.getBytes(StandardCharsets.UTF_8),tx,null);
        long row = db.proxy(th,pe);
        db.ssb(row,line.sid);
        String[] rc = db.rec(th);
        return kept(cx,db,th,rc.length == 1 && !db.grp(th) ? rc[0] : "",id,row,tx,null,null,Db.WMLS,"");
    }

    /**
     * Sends a standard RCS message.
     * @param cx   any context
     * @param db   the store
     * @param th   the chat thread
     * @param row  the provider thread of the row
     * @param line the sending line
     * @param ad   the recipient number / group id
     * @param grp  true when {@code ad} is a group id
     * @param tx   the text
     * @param ur   the attachment uri, or null
     * @param tk   the registration token
     * @param rq   the row key this one answers, or an empty string
     * @param wi   the wire id, or an empty string for a fresh one
     * @return the service result line, a retry line, or "Send failed: " w/ the error
     * @throws IOException when the answered row has no wire id
     */
    static String send(Context cx, Db db, long th, long row, Tel line, String ad, boolean grp, String tx, String ur, byte[] tk, String rq, String wi) throws IOException {
        String wq = rq.isEmpty() ? "" : db.gv("w:" + rq);
        if (!rq.isEmpty() && wq.isEmpty()) throw new IOException("message " + rq + " has an invalid reply target");
        String key = keep(db,th,row,tx,ur,type(cx,ur),Db.WRCS,rq,wi);
        try {
            return rship(cx,db,th,key,line,ad,grp,tx,ur,wq,tk);
        } catch (IOException | RuntimeException ex) {
            return miss(cx,db,th,key,kind(ex),txt(ex));
        }
    }

    /**
     * Posts a stored RCS row under its saved wire id.
     * @param cx   any context
     * @param db   the store
     * @param th   the chat thread
     * @param key  the row key
     * @param line the sending line
     * @param ad   the recipient number / group id
     * @param grp  true when {@code ad} is a group id
     * @param tx   the text
     * @param ur   the attachment uri, or null
     * @param wq   the wire id this one answers, or an empty string
     * @param tk   the registration token
     * @return the service result line
     * @throws IllegalStateException when the file read fails
     * @throws IOException           when the upload / the post fails
     */
    private static String rship(Context cx, Db db, long th, String key, Tel line, String ad, boolean grp, String tx, String ur, String wq, byte[] tk) throws IOException {
        Tgm wire = new Tgm(Tgm.jms(line.msis),"",line.msis,true);
        byte[] part = Tgm.grcc("text/plain",tx.getBytes(StandardCharsets.UTF_8));
        byte[] body;
        if (ur == null) body = wq.isEmpty() ? Tgm.grcd(part) : Tgm.replyBlock(wq,part);
        else {
            android.net.Uri u = android.net.Uri.parse(ur);
            String mt = type(cx,ur);
            byte[] fb;
            try {
                fb = LocationData.forSending(cx,RcsClient.rdu(cx,u)); // Messages (fork): w/o the place it was taken
            } catch (IOException ex) {
                throw new IllegalStateException("error reading " + ur + ": " + ex.getMessage(),ex);
            }
            String nm = Shared.displayName(cx,u);
            String[] up = upload(cx,wire,line,nm,mt,fb,tk);
            byte[] fp = Tgm.grcc(Tgm.FTT,Tgm.ftx(nm,mt,fb.length,up[0],up[1],0));
            if (wq.isEmpty()) body = tx.isEmpty() ? Tgm.grcd(fp) : Tgm.grcd(part,fp);
            else body = tx.isEmpty() ? Tgm.replyBlock(wq,fp) : Tgm.replyBlock(wq,part,fp);
        }
        String id = db.gv("w:" + key);
        out(cx,line,dest(ad,grp),wire.destWrap(dest(line.msis,false),body,0,id),tk);
        return done(cx,db,th,key,Db.WRCS,grp ? "" : ad,"rcs grpc-status 0, " + id);
    }

    // ---------------------------------------------------------------- Messages (fork): encrypted file send

    /**
     * Sends a picture / file end-to-end encrypted into a 1:1 MLS chat, in the form Google Messages and iPhones
     * use: the file (and a thumbnail for pictures) encrypted w/ RCC.16 Annex C and uploaded as message/mls-ft,
     * their keys in an RCC.16 FileInfo inside an MLS application message ({@code <mls-file>}), all in an FT-HTTP
     * document w/ the MLS Epoch-Authenticator and Era-ID headers. A caption goes after it as an encrypted text.
     * @param cx   any context
     * @param db   the store
     * @param th   the chat thread
     * @param row  the provider thread of the row
     * @param line the sending line
     * @param ad   the recipient number
     * @param mg   the MLS group id text
     * @param tx   the caption, or an empty string
     * @param ur   the attachment uri
     * @param tk   the registration token
     * @param rq   the row key this one answers, or an empty string
     * @param wi   the wire id, or an empty string for a fresh one
     * @return the service result line, a retry line, or "Send failed: " w/ the error
     */
    static String fsend(Context cx, Db db, long th, long row, Tel line, String ad, String mg, String tx, String ur, byte[] tk, String rq, String wi) {
        String key = keep(db,th,row,tx,ur,type(cx,ur),Db.WMLS,rq,wi);
        try {
            return fship(cx,db,th,key,line,ad,mg,tx,ur,tk);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
            RcsClient.err("send: encrypted file in thread " + th + " failed", ex);
            return miss(cx,db,th,key,kind(ex),txt(ex));
        }
    }

    private static String fship(Context cx, Db db, long th, String key, Tel line, String ad, String mg, String tx, String ur, byte[] tk)
            throws IOException, java.security.GeneralSecurityException {
        Tgm wire = new Tgm(Tgm.jms(line.msis),"",line.msis,true);
        android.net.Uri u = android.net.Uri.parse(ur);
        String mt = type(cx,ur);
        byte[] fb;
        try {
            fb = LocationData.forSending(cx,RcsClient.rdu(cx,u));
        } catch (IOException ex) {
            throw new IllegalStateException("error reading " + ur + ": " + ex.getMessage(),ex);
        }
        String nm = Shared.displayName(cx,u);
        if (nm == null || nm.isEmpty()) nm = "file";
        java.io.File dir = new java.io.File(cx.getCacheDir(),"e2eeup");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't make " + dir);
        java.io.File pin = new java.io.File(dir,UUID.randomUUID() + ".in"), pen = new java.io.File(dir,UUID.randomUUID() + ".enc");
        java.io.File tin = new java.io.File(dir,UUID.randomUUID() + ".tin"), ten = new java.io.File(dir,UUID.randomUUID() + ".tenc");
        try {
            java.nio.file.Files.write(pin.toPath(),fb);
            byte[] fk = Mls.rnd(32);
            MlsMedia.FileEncryptionInfo fe = MlsMedia.encrypt(nm,fk,pin.toPath(),pen.toPath());
            byte[] fc = java.nio.file.Files.readAllBytes(pen.toPath());
            String[] fu = upload(cx,wire,line,"encrypted_file","message/mls-ft",fc,tk);
            byte[] thb = mt.startsWith("image/") ? thumb(fb) : null;
            MlsMedia.FileMetadata tm = null;
            String[] tu = null;
            long tsz = 0;
            if (thb != null) {
                java.nio.file.Files.write(tin.toPath(),thb);
                MlsMedia.FileEncryptionInfo te = MlsMedia.encrypt("",Mls.rnd(32),tin.toPath(),ten.toPath());
                byte[] tc = java.nio.file.Files.readAllBytes(ten.toPath());
                tu = upload(cx,wire,line,"encrypted_file","message/mls-ft",tc,tk);
                tsz = tc.length;
                tm = new MlsMedia.FileMetadata(null,"image/jpeg",te);
            }
            byte[] info = MlsMedia.encodeFileInfo(new MlsMedia.FileInfo(new MlsMedia.FileMetadata(nm,mt,fe),tm,null,null));
            String id = db.gv("w:" + key);
            Object[] sl = Mtg.sealFile(MlsIn.open(cx,line.msis),ad,mg.getBytes(StandardCharsets.UTF_8),id,info);
            StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<file xmlns=\"urn:gsma:params:xml:ns:rcs:rcs:fthttp\">");
            x.append("<mls-file>").append(java.util.Base64.getEncoder().encodeToString((byte[]) sl[0])).append("</mls-file>");
            if (tu != null) x.append("<file-info type=\"thumbnail\"><file-size>").append(tsz)
                    .append("</file-size><content-type>message/mls-ft</content-type><data url=\"").append(xa(tu[0]))
                    .append("\" until=\"").append(xa(tu[1])).append("\"></data></file-info>");
            x.append("<file-info type=\"file\" file-disposition=\"attachment\"><file-size>").append(fc.length)
                    .append("</file-size><file-name>encrypted_file</file-name><content-type>message/mls-ft</content-type><data url=\"")
                    .append(xa(fu[0])).append("\" until=\"").append(xa(fu[1])).append("\"></data></file-info></file>");
            byte[] body = Tgm.grch(Tgm.grcc(Tgm.FTT,x.toString().getBytes(StandardCharsets.UTF_8)),
                    Tgm.grca(MlsWire.NS,"Epoch-Authenticator",java.util.Base64.getEncoder().encodeToString((byte[]) sl[2])),
                    Tgm.grca(MlsWire.NS,"Era-ID",Long.toString((Long) sl[1])));
            out(cx,line,dest(ad,false),wire.destWrap(dest(line.msis,false),body,0,id),tk);
            RcsClient.p("send: thread " + th + " sent an encrypted " + mt + " (" + fb.length + " bytes" + (thb != null ? ", w/ thumbnail" : "") + ") as " + id);
            if (!tx.isEmpty()) {
                try {
                    Mtg.send(MlsIn.open(cx,line.msis),tk,ad,mg.getBytes(StandardCharsets.UTF_8),tx,null);
                } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
                    RcsClient.err("send: the caption of encrypted file " + id + " failed", ex);
                }
            }
            return done(cx,db,th,key,Db.WMLS,ad,"mls grpc-status 0, encrypted file " + id);
        } finally {
            for (java.io.File f : new java.io.File[]{pin,pen,tin,ten}) if (f.exists() && !f.delete()) RcsClient.p("send: can't drop " + f.getName());
        }
    }

    /** Messages (fork): a JPEG thumbnail of a picture, longest side 320 px, or null when it doesn't decode. */
    private static byte[] thumb(byte[] fb) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(fb,0,fb.length,o);
            int s = 1;
            while (Math.max(o.outWidth,o.outHeight) / (s * 2) >= 320) s *= 2;
            o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = s;
            android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeByteArray(fb,0,fb.length,o);
            if (b == null) return null;
            float k = 320f / Math.max(b.getWidth(),b.getHeight());
            if (k < 1f) b = android.graphics.Bitmap.createScaledBitmap(b,Math.max(1,Math.round(b.getWidth() * k)),Math.max(1,Math.round(b.getHeight() * k)),true);
            java.io.ByteArrayOutputStream os = new java.io.ByteArrayOutputStream();
            b.compress(android.graphics.Bitmap.CompressFormat.JPEG,70,os);
            return os.toByteArray();
        } catch (RuntimeException ex) {
            RcsClient.p("send: no thumbnail: " + ex);
            return null;
        }
    }

    private static String xa(String s) {
        return s == null ? "" : s.replace("&","&amp;").replace("\"","&quot;").replace("<","&lt;").replace(">","&gt;");
    }

    /**
     * Posts a stored legacy encrypted row under its saved wire id.
     * @param cx   any context
     * @param db   the store
     * @param th   the chat thread
     * @param key  the row key
     * @param line the sending line
     * @param ad   the recipient number
     * @param tx   the text
     * @param tk   the registration token
     * @return the service result line
     * @throws IOException when the encryption / the post fails
     */
    private static String eship(Context cx, Db db, long th, String key, Tel line, String ad, String tx, byte[] tk) throws IOException {
        byte[] pt = Etf.env(Tgm.ginst(cx),"text/plain",tx.getBytes(StandardCharsets.UTF_8));
        byte[] body = Tgm.grcd(Tgm.grcc(Etf.MT,RcsClient.etf(cx,db).enc(ad,pt)));
        Tgm wire = new Tgm(Tgm.jms(line.msis),"",line.msis,true);
        String id = db.gv("w:" + key);
        out(cx,line,dest(ad,false),wire.destWrap(dest(line.msis,false),body,0,id),tk);
        return done(cx,db,th,key,Db.WETF,ad,"etouffee grpc-status 0, " + id);
    }

    /**
     * Marks a row as sent, drops its retry entry, and starts the not delivered tracker for a direct chat.
     * @param cx  any context
     * @param db  the store
     * @param th  the chat thread
     * @param key the row key
     * @param xp  the transport of the row
     * @param ad  the recipient number, or an empty string for no tracker
     * @param res the service result line
     * @return {@code res}, w/ ", error saving the send state: " and the error appended when a write fails
     */
    private static String done(Context cx, Db db, long th, String key, int xp, String ad, String res) {
        try {
            db.del("rt:" + key);
            db.sxs(key,xp,Db.SSENT);
            db.lnk(db.gv("w:" + key),key);
            if (!ad.isEmpty() && Tgm.rcon(cx,3,ad)) db.sv("nd:" + key,th + "," + System.currentTimeMillis() + ",0," + ad);
            plan(cx,db);
        } catch (android.database.SQLException | IllegalStateException | IllegalArgumentException ex) {
            return res + ESAV + ex.getMessage();
        }
        return res;
    }

    /**
     * Marks a row as failed.
     * @param db  the store
     * @param key the row key
     * @throws IllegalStateException when the row is gone
     */
    private static void fail(Db db, String key) {
        db.sxs(key,0,Db.SFAIL);
        db.lnk(db.gv("w:" + key),key);
    }

    /**
     * Books a failed try: the row waits for the next try, or fails for good.
     * Tries back off from 1 s, doubling, up to 1 h apart, and stop 24 h after the first try.
     * @param cx  any context
     * @param db  the store
     * @param th  the chat thread
     * @param key the row key
     * @param kd  the error kind from {@link #kind}
     * @param msg the error text
     * @return "Not sent, trying again: " / "Send failed: ", w/ {@code msg}
     * @throws IllegalStateException when the row is gone / the job doesn't schedule
     */
    private static String miss(Context cx, Db db, long th, String key, int kd, String msg) {
        String[] rt = db.gv("rt:" + key).split(",");
        long now = System.currentTimeMillis();
        long[] f4 = rt.length == 4 ? fx("rt:" + key,rt,4,1,2) : null;
        long fst = f4 == null ? now : f4[0];
        int n = f4 == null ? 0 : (int) f4[1];
        if (kd == 3) RcsClient.p("send: " + key + " got gRPC 16 w/o a TachyonError, Bugle gives that no retry");
        if (kd == 0 || kd == 3 || now - fst >= DAY) {
            db.del("rt:" + key);
            fail(db,key);
            plan(cx,db);
            return "Send failed: " + Tgm.fe(cx,msg);
        }
        db.sv("rt:" + key,th + "," + fst + "," + (n + 1) + "," + (now + Math.min(1000L << Math.min(n,12),CAP)));
        plan(cx,db);
        return RTRY + Tgm.fe(cx,msg);
    }

    /**
     * Resends a stored RCS / legacy encrypted row under its saved wire id.
     * @param cx  any context
     * @param db  the store
     * @param th  the chat thread
     * @param key the row key
     * @param tap true for a tap on a failed row, which starts a new 24 h window, false for a due retry entry
     * @return the service result line, a retry line, "Send failed: " w/ the error, or an empty string when nothing was due (job)
     */
    static String again(Context cx, Db db, long th, String key, boolean tap) {
        synchronized (gate(th)) {
            long now = System.currentTimeMillis();
            String[] mv = db.gv(key).split(",",4);
            String[] rt = db.gv("rt:" + key).split(",");
            if (mv.length < 2) {
                db.del("rt:" + key);
                return tap ? "Send failed: no row has the key " + key : "";
            }
            if (tap) {
                db.sxs(key,0,Db.SSEND);
                db.sv("rt:" + key,th + "," + now + ",0," + now);
            } else if (rt.length != 4) return "";
            else {
                long[] f4 = fx("rt:" + key,rt,4,3);
                if (f4 == null || f4[0] > now) return "";
            }
            int xp; String ur; String tx; String wq; String ad; String[] np; boolean many; boolean id; Tel ln; byte[] tk; int cp;
            android.content.SharedPreferences sp = cx.getSharedPreferences(Cid.PRF,0);
            try {
                xp = Integer.parseInt(mv[0]);
                ur = mv.length > 2 && !mv[2].isEmpty() ? mv[2] : null;
                tx = db.mtx(Long.parseLong(key.substring(2)));
                String rq = db.replyTo(key);
                wq = rq.isEmpty() ? "" : db.gv("w:" + rq);
                if (!rq.isEmpty() && wq.isEmpty()) throw new IOException("message " + rq + " has an invalid reply target");
                String[] pe = db.currentPeople(th); // Messages (fork)
                many = pe.length > 1 || db.grp(th);
                ad = db.addr(th);
                id = !db.loc(th) && ad.matches("[0-9a-f]{32}");
                ln = RcsClient.asub(cx,db,th);
                np = id ? pe : nums(cx,ln,pe);
                tk = RcsClient.areg(sp,ln.msis);
                boolean auto = RcsClient.amod(RcsClient.smode(db,th),db.fp(th),db.seen(th),sp.getInt("defmode",Db.AUTO)) == Db.AUTO;
                cp = !id && auto && (!many || db.rgid(th).isEmpty()) ? db.cpb(np,Long.MAX_VALUE,Long.MAX_VALUE) : -1;
            } catch (IOException | RuntimeException ex) {
                return miss(cx,db,th,key,0,txt(ex));
            }
            if (tk == null) return miss(cx,db,th,key,1,"This line needs an RCS registration.");
            // Messages (fork): an encrypted file is only ever retried encrypted, in its 1:1 chat. It never falls
            // back to plain RCS or to a text on its own (the user can still tap it and choose).
            if (xp == Db.WMLS) {
                if (many || id || ur == null) return miss(cx,db,th,key,0,"an encrypted file can only be resent in its 1:1 chat");
                String mg;
                try {
                    mg = RcsClient.mgid(cx,db,th,ln,sp);
                    if (!mg.isEmpty() && RcsClient.ended(cx,ln,mg)) mg = "";
                } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
                    return miss(cx,db,th,key,kind(ex),txt(ex));
                }
                if (mg.isEmpty()) return miss(cx,db,th,key,0,"this chat isn't encrypted anymore, so the file wasn't sent unencrypted");
                try {
                    return fship(cx,db,th,key,ln,np[0],mg,tx,ur,tk);
                } catch (IOException | java.security.GeneralSecurityException | RuntimeException ex) {
                    return miss(cx,db,th,key,kind(ex),txt(ex));
                }
            }
            if (xp != Db.WETF && cp >= 0 && (cp & 1) == 0) {
                if (many || !tap && !sp.getBoolean(AFB,false)) return miss(cx,db,th,key,0,many ? "a group member has no RCS" : "the peer has no RCS");
                String res = text(cx,db,th,key);
                return Later.sent(res) ? res : miss(cx,db,th,key,0,res.startsWith("Send failed: ") ? res.substring(13) : res);
            }
            try {
                if (xp == Db.WETF) return eship(cx,db,th,key,ln,np[0],tx,tk);
                return rship(cx,db,th,key,ln,id ? ad : many ? group(db,th,ln,np,tk,cp) : np[0],many || id,tx,ur,wq,tk);
            } catch (IOException | RuntimeException ex) {
                return miss(cx,db,th,key,kind(ex),txt(ex));
            }
        }
    }

    /**
     * Handles a send whose wire id already has a row, so a scheduled item never makes a second row.
     * @param cx  any context
     * @param db  the store
     * @param th  the chat thread
     * @param key the row key the wire id points at
     * @param wi  the wire id
     * @return a retry line when the row waits for a retry, {@link Later#ASNT} w/ the key when it went out, else the result of {@link #again}
     */
    static String dupe(Context cx, Db db, long th, String key, String wi) {
        String[] mv = db.gv(key).split(",",4);
        int st = RcsClient.pi(mv.length < 2 ? "" : mv[1],Db.SNONE);
        if (!db.gv("rt:" + key).isEmpty()) {
            RcsClient.p("send: wire id " + wi + " has row " + key + " w/ a retry queued, no new row");
            return RTRY + "row " + key + " waits for its next try";
        }
        if (st == Db.SSENT || st == Db.SDLV || st == Db.SREAD) {
            RcsClient.p("send: wire id " + wi + " went out as row " + key + ", no new row");
            return Later.ASNT + key;
        }
        RcsClient.p("send: wire id " + wi + " sends row " + key + " again (status " + st + ")");
        return again(cx,db,th,key,true);
    }

    /**
     * Sends a stored RCS row as SMS (same row) / as MMS (new row) in a direct chat, then revokes its RCS copy.
     * @param cx  any context
     * @param db  the store
     * @param th  the chat thread
     * @param key the row key
     * @return the SMS / MMS result line, w/ ", error saving the send state: " and the error appended when a write fails, or "Send failed: " w/ the error
     */
    static String text(Context cx, Db db, long th, String key) {
        synchronized (gate(th)) {
            String res;
            String ur;
            String wi;
            String[] pe;
            Tel ln;
            try {
                String ov = db.gv(key);
                String[] mv = ov.split(",",4);
                if (mv.length < 2) throw new IOException("The message " + key + " is gone.");
                if (mv.length > 3 && !mv[3].isEmpty() && Integer.parseInt(mv[3]) >= Db.RDLV) throw new IOException("The message " + key + " is already delivered.");
                ur = mv.length > 2 && !mv[2].isEmpty() ? mv[2] : null;
                String tx = db.mtx(Long.parseLong(key.substring(2)));
                pe = db.rec(th);
                if (pe.length != 1 || db.grp(th)) throw new IOException("Send as text works in direct chats.");
                ln = RcsClient.asub(cx,db,th);
                wi = db.gv("w:" + key);
                if (ur == null) {
                    db.sxs(key,Db.WSMS,Db.SSEND);
                    boolean ok = false;
                    try {
                        res = RcsClient.sms(cx,ln,pe[0],tx,key,th);
                        ok = true;
                    } finally {
                        if (!ok) db.sv(key,ov);
                    }
                } else res = MmsOut.send(cx,db,th,ln,pe,tx,ur);
            } catch (IOException | RuntimeException ex) {
                return "Send failed: " + Tgm.fe(cx,txt(ex));
            }
            if (!Later.sent(res)) {
                RcsClient.p("revoke: " + key + " didn't go out as text, its RCS copy stays");
                return res;
            }
            rvk(cx,ln,pe,wi);
            try {
                db.del("rt:" + key);
                db.del("nd:" + key);
                if (ur == null) {
                    db.lnk(wi,key);
                } else {
                    db.lnk(wi,"n:" + res.substring("MMS queued: ".length()));
                    db.delete(key);
                }
                late(cx,db,false);
            } catch (android.database.SQLException | IllegalStateException | IllegalArgumentException | SecurityException ex) {
                return res + ESAV + ex.getMessage();
            }
            return res;
        }
    }

    /**
     * Revokes the RCS copy of a row that went out as text, like Bugle's ProcessPendingRevocationsAction.
     * @param cx any context
     * @param ln the sending line
     * @param pe the chat's peer numbers
     * @param wi the wire id of the RCS copy
     */
    private static void rvk(Context cx, Tel ln, String[] pe, String wi) {
        if (wi.isEmpty()) {
            RcsClient.p("revoke: the row has no RCS wire id, nothing to revoke");
            return;
        }
        byte[] tk = RcsClient.areg(cx.getSharedPreferences(Cid.PRF,0),ln.msis);
        if (tk == null) {
            RcsClient.p("revoke: " + wi + " skipped, line " + ln.msis + " has no live RCS token");
            return;
        }
        try {
            byte[] to = dest(nums(cx,ln,pe)[0],false);
            try {
                post(ln.msis,Tgm.MSG,"RevokeMessagesById",rvq(to,wi,tk));
            } catch (RcsClient.RegFail ex) {
                if (kind(ex) < 2) throw ex;
                RcsClient.p("revoke: " + wi + " needs a fresh token, posting again");
                post(ln.msis,Tgm.MSG,"RevokeMessagesById",rvq(to,wi,RcsClient.r16(cx,ln)));
            }
            RcsClient.p("revoke: " + wi + " revoked on line " + ln.msis);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException ex) {
            RcsClient.err("revoking " + wi + ", the text copy stands",ex);
        }
    }

    /**
     * Builds a RevokeMessagesById request (Lgqsj).
     * @param to the peer the RCS copy went to
     * @param wi the wire id to revoke
     * @param tk the registration token
     * @return the request
     */
    private static byte[] rvq(byte[] to, String wi, byte[] tk) {
        Pbw p = new Pbw(); p.raw(1,head(tk)); p.str(2,wi); p.raw(3,to); return p.out();
    }

    /**
     * Runs a job pass on {@link Chat#WORK}: due retries for the retry job, the not delivered tracker for the tracker job.
     * Errors of the pass get thrown on the worker.
     * @param cx  the app context
     * @param net true for the retry job, false for the tracker job
     * @param fin runs when the pass ends, before the next plan
     */
    static void pass(Context cx, boolean net, Runnable fin) {
        RUNS.incrementAndGet();
        Chat.WORK.execute(() -> {
            Db db = new Db(cx);
            try {
                try {
                    if (net) redo(cx,db);
                    else look(cx,db);
                } finally {
                    fin.run();
                    RUNS.decrementAndGet();
                }
                plan(cx,db);
            } finally {
                db.close();
            }
        });
    }

    /**
     * Resends every due retry entry, posts the failure of a row that fails for good, and runs the due MLS decrypt retries.
     * @param cx any context
     * @param db the store
     * @throws IllegalStateException when the platform carries no telephony service
     */
    private static void redo(Context cx, Db db) {
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String,String> en : db.kvm("rt:").entrySet()) {
            String[] rt = en.getValue().split(",");
            long[] f4 = fx(en.getKey(),rt,4,3,0);
            if (f4 == null || f4[0] > now) continue;
            long th = f4[1];
            String res = again(cx,db,th,en.getKey().substring(3),false);
            if (res.startsWith("Send failed: ")) Notify.failed(cx,th,res);
        }
        RcsClient.mrty(cx,db);
    }

    /**
     * Runs the not delivered tracker: text fallback at 5 min (auto fallback on), the notice at 1 h, and the drop at 3 days.
     * Times come from Bugle (rcs_not_delivered_tracker_timeout_seconds and the auto fallback flag).
     * @param cx any context
     * @param db the store
     */
    private static void look(Context cx, Db db) {
        long now = System.currentTimeMillis();
        boolean afb = cx.getSharedPreferences(Cid.PRF,0).getBoolean(AFB,false);
        boolean fresh = false;
        for (java.util.Map.Entry<String,String> en : db.kvm("nd:").entrySet()) {
            String key = en.getKey().substring(3);
            String[] nd = en.getValue().split(",",4);
            long[] f4 = fx(en.getKey(),nd,4,0,1);
            if (f4 == null) continue;
            long th = f4[0];
            long age = now - f4[1];
            String[] mv = db.gv(key).split(",",4);
            boolean dlv = mv.length > 3 && !mv[3].isEmpty() && RcsClient.pi(mv[3],0) >= Db.RDLV;
            if (mv.length < 2 || dlv || age >= AGE || !Tgm.rcon(cx,3,nd[3])) db.del(en.getKey());
            // Messages (fork): an end-to-end encrypted message or file never goes out as a text on its own; it
            // gets the "not delivered" notice instead, and the user can still choose Send as text
            else if (afb && age >= FB && RcsClient.pi(mv[0],0) != Db.WMLS) {
                String res = text(cx,db,th,key);
                db.del(en.getKey());
                if (!Later.sent(res)) Notify.failed(cx,th,res);
            } else if (age >= LATE && "0".equals(nd[2])) {
                db.sv(en.getKey(),nd[0] + "," + nd[1] + ",1," + nd[3]);
                fresh = true;
            }
        }
        late(cx,db,fresh);
    }

    /**
     * Shows / updates / clears the not delivered notification from the tracker entries.
     * @param cx    any context
     * @param db    the store
     * @param fresh true to post even when no notification shows, false to update a notification that shows
     */
    static void late(Context cx, Db db, boolean fresh) {
        java.util.LinkedHashMap<Long,String> ch = new java.util.LinkedHashMap<>();
        int n = 0;
        for (java.util.Map.Entry<String,String> en : db.kvm("nd:").entrySet()) {
            String[] nd = en.getValue().split(",",4);
            long[] f4 = fx(en.getKey(),nd,4,0);
            if (f4 == null || !"1".equals(nd[2])) continue;
            n++;
            ch.put(f4[0],nd[3]);
        }
        if (ch.size() != 1) {
            Notify.late(cx,-1,"",n,fresh);
            return;
        }
        java.util.Map.Entry<Long,String> en = ch.entrySet().iterator().next();
        Notify.late(cx,en.getKey(),who(cx,en.getValue()),n,fresh);
    }

    /**
     * Gets the display name for a number.
     * @param cx any context
     * @param ad the number
     * @return the contact name, or {@code ad} when no contact matches / contacts access isn't granted
     */
    private static String who(Context cx, String ad) {
        if (cx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return ad;
        String nm = Contacts.name(cx,ad);
        return nm == null ? ad : nm;
    }

    /**
     * Drops the tracker entry of a row that got a receipt.
     * @param cx any context
     * @param db the store
     * @param rm the wire id the receipt names
     */
    static void got(Context cx, Db db, String rm) {
        String key = "nd:" + db.gv("x:" + rm);
        if (db.gv(key).isEmpty()) return;
        db.del(key);
        late(cx,db,false);
    }

    /**
     * Schedules the retry job (send retries / MLS decrypt retries) and the tracker job for their next due entries, unless a pass runs.
     * @param cx any context
     * @param db the store
     * @throws IllegalStateException    when the scheduler refuses a job
     * @throws IllegalArgumentException when the manifest declares no RcsKeep$Job service
     */
    static void plan(Context cx, Db db) {
        if (RUNS.get() > 0) return;
        long rd = Long.MAX_VALUE;
        for (java.util.Map.Entry<String,String> en : db.kvm("rt:").entrySet()) {
            long[] f4 = fx(en.getKey(),en.getValue().split(","),4,3);
            if (f4 != null) rd = Math.min(rd,f4[0]);
        }
        if (RcsKeep.role(cx)) rd = Math.min(rd,MlsIn.due(db));
        boolean afb = cx.getSharedPreferences(Cid.PRF,0).getBoolean(AFB,false);
        long td = Long.MAX_VALUE;
        for (java.util.Map.Entry<String,String> en : db.kvm("nd:").entrySet()) {
            String[] nd = en.getValue().split(",",4);
            long[] f4 = fx(en.getKey(),nd,4,1);
            if (f4 == null) continue;
            td = Math.min(td,f4[0] + (afb ? FB : "1".equals(nd[2]) ? AGE : LATE));
        }
        RcsKeep.at(cx,RcsKeep.JOBR,rd,true);
        RcsKeep.at(cx,RcsKeep.JOBT,td,false);
    }

    /**
     * Parses number fields from a stored rt: / nd: entry, logging and skipping an invalid entry.
     * @param k4 the entry key
     * @param v4 the split entry value
     * @param ln the field count the entry needs
     * @param ix the indexes of the fields to parse
     * @return the values in {@code ix} order, or null when the entry is invalid
     */
    private static long[] fx(String k4, String[] v4, int ln, int... ix) {
        long[] o4 = new long[ix.length];
        try {
            if (v4.length != ln) throw new NumberFormatException(v4.length + " fields, not " + ln);
            for (int n4 = 0; n4 < ix.length; n4++) o4[n4] = Long.parseLong(v4[ix[n4]]);
        } catch (NumberFormatException ex) {
            RcsClient.err(k4 + " has an invalid entry " + String.join(",",v4) + ", skipped",ex);
            return null;
        }
        return o4;
    }
}
