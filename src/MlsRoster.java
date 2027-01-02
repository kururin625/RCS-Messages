// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
package dev.oddbyte.jivingjibe;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Messages (fork): checks who is in an MLS group that someone added this line to, before the app keeps it.
 * Pure Java (no native code), so it runs in plain JVM tests.
 */
final class MlsRoster {
    private MlsRoster() {
    }

    /** One roster member: its leaf certificate, the tel: numbers it names, and its SPKI. */
    static final class Member {
        final byte[] leaf;
        final List<String> tels;
        final byte[] spki;

        Member(byte[] leaf, List<String> tels, byte[] spki) {
            this.leaf = leaf;
            this.tels = tels;
            this.spki = spki;
        }
    }

    /**
     * Reads a packed roster (a packed list of index_u32, packed_chain, SPKI_DER).
     * @param rost the packed roster
     * @return the members, in roster order
     * @throws IOException when the framing is invalid / a key differs from its certificate
     * @throws GeneralSecurityException when a certificate does not parse
     */
    static List<Member> read(byte[] rost) throws IOException, GeneralSecurityException {
        List<Member> out = new ArrayList<>();
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        for (byte[] row : unpack(rost)) {
            byte[][] flds = unpack(row);
            if (flds.length != 3 || flds[0].length != 4) throw new IOException("MLS roster member framing is invalid");
            byte[][] chan = unpack(flds[1]);
            if (chan.length == 0) throw new IOException("MLS roster member has no certificate chain");
            X509Certificate leaf = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(chan[0]));
            if (!Arrays.equals(leaf.getPublicKey().getEncoded(), flds[2])) throw new IOException("MLS roster key differs from its certificate");
            out.add(new Member(chan[0], tels(leaf), flds[2]));
        }
        return out;
    }

    /**
     * Checks the roster of a group this line just joined.
     * <ul>
     * <li>this line's own certificate is in it exactly once</li>
     * <li>every other member names, as tel:, this line's number (another device of this line) or a number in {@code allowed}</li>
     * <li>in a 1:1 chat ({@code group} false) the inviter is in it</li>
     * </ul>
     * @param rost    the packed roster from the join
     * @param self    this line's leaf certificate (DER)
     * @param line    this line's number in E.164
     * @param inviter the number that sent the Welcome, in E.164, or empty when unknown
     * @param allowed the numbers that may be in the group (for a 1:1 chat just the inviter)
     * @param group   true for a group chat
     * @return the numbers of the other members, for the log
     * @throws IOException when a member isn't allowed / the roster is malformed
     * @throws GeneralSecurityException when a certificate does not parse
     */
    static List<String> check(byte[] rost, byte[] self, String line, String inviter, Set<String> allowed, boolean group)
            throws IOException, GeneralSecurityException {
        if (!group && !inviter.startsWith("+")) throw new IOException("MLS 1:1 invite from an unknown sender, not joined");
        int me = 0;
        boolean inv = false;
        List<String> who = new ArrayList<>();
        for (Member m : read(rost)) {
            if (Arrays.equals(m.leaf, self)) {
                me++;
                continue;
            }
            String hit = null;
            for (String t : m.tels) if (t.equals(line) || allowed.contains(t)) hit = t;
            if (hit == null) {
                throw new IOException("MLS group holds a member that isn't part of this chat (" + (m.tels.isEmpty() ? "no number"
                        : "tel:" + String.join(" tel:", m.tels)) + "), not joined");
            }
            if (hit.equals(inviter)) inv = true;
            if (!hit.equals(line)) who.add(hit);
        }
        if (me != 1) throw new IOException("MLS group holds this line " + me + " times, not joined");
        if (!group && !inv) throw new IOException("MLS 1:1 group doesn't hold the sender " + inviter + ", not joined");
        return who;
    }

    /**
     * Lists the members that are neither this line nor one of the people who belong in the chat.
     * @param rost    the packed roster
     * @param self    this line's leaf certificate (DER)
     * @param line    this line's number in E.164
     * @param allowed the numbers of the people who belong in the chat
     * @return one number for each stranger, or an empty string for one whose certificate names none
     * @throws IOException when the roster is malformed
     * @throws GeneralSecurityException when a certificate does not parse
     */
    static List<String> strangers(byte[] rost, byte[] self, String line, Collection<String> allowed) throws IOException, GeneralSecurityException {
        List<String> out = new ArrayList<>();
        for (Member m : read(rost)) {
            if (Arrays.equals(m.leaf, self)) continue;
            boolean belongs = false;
            for (String t : m.tels) belongs |= t.equals(line) || allowed.contains(t);
            if (!belongs) out.add(m.tels.isEmpty() ? "" : m.tels.get(0));
        }
        return out;
    }

    /**
     * Lists the tel: numbers a certificate names in its subject alternative names.
     * @param leaf the certificate
     * @return the numbers, w/o the tel: prefix
     * @throws GeneralSecurityException when the names don't parse
     */
    static List<String> tels(X509Certificate leaf) throws GeneralSecurityException {
        List<String> out = new ArrayList<>();
        Collection<List<?>> sans = leaf.getSubjectAlternativeNames();
        if (sans == null) return out;
        for (List<?> n : sans) {
            if (Integer.valueOf(6).equals(n.get(0)) && n.get(1) instanceof String && ((String) n.get(1)).startsWith("tel:")) {
                out.add(((String) n.get(1)).substring(4));
            }
        }
        return out;
    }

    /**
     * Reads a packed list: u32 count, then u32 length and bytes for each item, big-endian.
     * @param b the packed bytes
     * @return the items
     * @throws IOException when the framing is invalid
     */
    static byte[][] unpack(byte[] b) throws IOException {
        try {
            ByteBuffer bb = ByteBuffer.wrap(b);
            long n = bb.getInt() & 0xffffffffL;
            if (n > b.length) throw new IOException("packed list count is too large");
            byte[][] out = new byte[(int) n][];
            for (int i = 0; i < n; i++) {
                long l = bb.getInt() & 0xffffffffL;
                if (l > bb.remaining()) throw new IOException("packed list item is too long");
                out[i] = new byte[(int) l];
                bb.get(out[i]);
            }
            if (bb.hasRemaining()) throw new IOException("packed list has trailing bytes");
            return out;
        } catch (java.nio.BufferUnderflowException ex) {
            throw new IOException("packed list is cut short", ex);
        }
    }
}
