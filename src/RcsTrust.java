// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CRL;
import java.security.cert.CertPath;
import java.security.cert.CertPathValidator;
import java.security.cert.CertStore;
import java.security.cert.CertificateFactory;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXParameters;
import java.security.cert.PKIXCertPathChecker;
import java.security.cert.CertPathValidatorException;
import java.security.cert.Certificate;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
/**
 * Checks RCS peer and local certificate chains against the provisioned vendor roots.
 */
final class RcsTrust {
    private static final String EKU = "2.23.146.2.1.3";
    private static final String PI = "2.23.146.2.1.4";
    private static final String ACS = "2.23.146.2.1.5";
    private static final String VID = "2.23.146.2.1.6";
    private static final long DAY = 86400L;
    private static final int MAX_PARTICIPANTS = 16;
    private static final int MAX_PROOFS = 128;
    private static final int MAX_CHAIN = 8;
    private static final int MAX_DEVICES = 128;
    private static final int MAX_CRLS = 32;
    private static final int MAX_CERT_BYTES = 1048576;
    private static final int MAX_CRL_BYTES = 8388608;
    private static final long MAX_INPUT_BYTES = 16777216L;

    /**
     * Outcome codes for a trust check.
     */
    enum Code { TRUSTED, MISSING_EXPECTED_SET, MISSING_PROOFS, MISSING_CRL,
        PEER_SET_MISMATCH, INVALID_INPUT, INVALID_CHAIN, INVALID_PROFILE, INVALID_BINDING,
        INVALID_PARTICIPANT_SIGNATURE, MISSING_ISSUER_KEY, REVOKED_OR_UNCHECKABLE, EXPIRED_OR_SHORT_LIVED }
    /**
     * A peer from the expected participant set, w/ its key and allowed device keys.
     */
    static final class Peer {
        final String number;
        final byte[] key;
        final Set<String> devices;
        final boolean valid;
        /**
         * Builds a peer, clones the key, and flags the peer invalid when the sizes or devices are out of limits.
         * @param number  the global phone number
         * @param key     the participant public key (X.509 encoded), or null
         * @param devices the allowed device public keys (X.509 encoded), or null
         */
        Peer(String number, byte[] key, byte[][] devices) {
            this.number = number;
            this.key = key == null ? null : key.clone();
            this.devices = new HashSet<>();
            long size = key == null ? 0 : key.length;
            boolean ok = key != null && key.length > 0 && key.length <= MAX_CERT_BYTES && devices != null && devices.length <= MAX_DEVICES;
            if (devices != null) for (byte[] d : devices) {
                if (d == null || d.length == 0 || d.length > MAX_CERT_BYTES) ok = false;
                else {
                    size += d.length;
                    if (size > MAX_INPUT_BYTES || !this.devices.add(hex(d))) ok = false;
                }
            }
            this.valid = ok;
        }
    }
    /**
     * A cert chain a peer sent as proof.
     */
    static final class Proof {
        final byte[][] chain;
        final boolean valid;
        /**
         * Builds a proof and flags it invalid when the chain is out of limits.
         * @param chain the DER certs, leaf first
         */
        Proof(byte[][] chain) {
            this.valid = bounded(chain, MAX_CHAIN, MAX_CERT_BYTES, MAX_INPUT_BYTES);
            this.chain = valid ? copy(chain) : null;
        }
    }
    /**
     * The provisioned trust data (vendor roots, CRLs, and validation time).
     */
    static final class Provision {
        final byte[][] roots;
        final byte[][] crls;
        final Instant now;
        final boolean valid;
        /**
         * Builds the provisioned data w/ the vendor roots and flags it invalid when the CRLs are out of limits.
         * @param crls the DER CRLs, or null
         * @param now  the validation time
         */
        Provision(byte[][] crls, Instant now) {
            this.roots = RcsRoots.der();
            this.valid = crls == null || crls.length == 0 || bounded(crls, MAX_CRLS, MAX_CRL_BYTES, MAX_INPUT_BYTES);
            this.crls = crls == null || !valid ? null : copy(crls);
            this.now = now;
        }
    }
    /**
     * The outcome of a trust check.
     */
    static final class Result {
        final boolean trusted;
        final Code code;
        final String detail;
        /**
         * Builds a result.
         * @param code   the outcome code
         * @param detail the message for the outcome
         */
        Result(Code code, String detail) {
            this.trusted = code == Code.TRUSTED;
            this.code = code;
            this.detail = detail;
        }
    }
    /**
     * Checks peer cert proofs against the expected participant set.
     * @param expected the expected participants
     * @param proofs   the cert proofs the peers sent
     * @param pv       the provisioned roots, CRLs, and time
     * @return the trust result
     */
    static Result check(Set<Peer> expected, List<Proof> proofs, Provision pv) { return check(expected, proofs, pv, 0); }
    /**
     * Checks peer cert proofs for a KDS query (leaf certs need 30 days of validity left).
     * @param expected the expected participants
     * @param proofs   the cert proofs the peers sent
     * @param pv       the provisioned roots, CRLs, and time
     * @return the trust result
     */
    static Result checkKdsQuery(Set<Peer> expected, List<Proof> proofs, Provision pv) { return check(expected, proofs, pv, 30); }
    /**
     * Checks peer cert proofs before an add (leaf certs need 30 days of validity left).
     * @param expected the expected participants
     * @param proofs   the cert proofs the peers sent
     * @param pv       the provisioned roots, CRLs, and time
     * @return the trust result
     */
    static Result checkForAdd(Set<Peer> expected, List<Proof> proofs, Provision pv) { return check(expected, proofs, pv, 30); }
    /**
     * Checks peer cert proofs against the expected participant set.
     * @param expected the expected participants
     * @param proofs   the cert proofs the peers sent
     * @param pv       the provisioned roots, CRLs, and time
     * @param minDays  the days of validity a leaf cert must have left
     * @return the trust result
     */
    private static Result check(Set<Peer> expected, List<Proof> proofs, Provision pv, int minDays) {
        if (expected == null || expected.isEmpty()) return rs(Code.MISSING_EXPECTED_SET, "Expected participant set is absent");
        if (expected.size() > MAX_PARTICIPANTS || proofs != null && proofs.size() > MAX_PROOFS) return rs(Code.INVALID_INPUT, "Peer trust input count exceeds the profile limit");
        if (pv == null) return rs(Code.INVALID_INPUT, "Provisioned peer trust inputs are absent");
        if (!pv.valid) return rs(Code.INVALID_INPUT, "Provisioned trust data exceeds the input limit");
        if (pv.crls == null || pv.crls.length == 0) return rs(Code.MISSING_CRL, "Provisioned CA revocation data is absent");
        if (pv.crls.length > MAX_CRLS) return rs(Code.INVALID_INPUT, "Provisioned peer trust input count exceeds the profile limit");
        if (pv.now == null) return rs(Code.INVALID_INPUT, "Validation time is absent");
        if (proofs == null || proofs.isEmpty()) return rs(Code.MISSING_PROOFS, "Peer certificate proofs are absent");
        Map<String, Peer> want = new HashMap<>();
        for (Peer p : expected) {
            if (p == null || !p.valid || !num(p.number) || p.key == null || p.key.length == 0 || want.put(p.number, p) != null)
                return rs(Code.INVALID_INPUT, "Expected participant set is malformed");
            try { curve(key(p.key)); }
            catch (GeneralSecurityException e) { return rs(Code.INVALID_INPUT, "Expected participant key is invalid"); }
        }
        for (Peer p : expected) if (p.devices.isEmpty()) return rs(Code.MISSING_EXPECTED_SET, "Allowed device keys are absent for " + p.number);
        Map<String, List<Proof>> got = new HashMap<>();
        Map<String, Set<String>> seen = new HashMap<>();
        Set<String> used = new HashSet<>();
        long proofBytes = 0;
        for (Proof pr : proofs) {
            if (pr == null || !pr.valid || pr.chain == null || pr.chain.length == 0 || pr.chain[0] == null || pr.chain[0].length == 0 || pr.chain[0].length > MAX_CERT_BYTES)
                return rs(Code.INVALID_INPUT, "Peer proof has no leaf certificate");
            for (byte[] b : pr.chain) {
                if (b == null || b.length == 0 || b.length > MAX_CERT_BYTES) return rs(Code.INVALID_INPUT, "Peer chain certificate exceeds the input limit");
                proofBytes += b.length;
                if (proofBytes > MAX_INPUT_BYTES) return rs(Code.INVALID_INPUT, "Peer proof data exceeds the input limit");
            }
            try {
                X509Certificate c = cert(pr.chain[0]);
                String hit = null;
                for (String n : nums(c)) if (want.containsKey(n)) {
                    if (hit != null && !hit.equals(n)) return rs(Code.PEER_SET_MISMATCH, "One proof maps to multiple participants");
                    hit = n;
                }
                if (hit == null) return rs(Code.PEER_SET_MISMATCH, "Peer proof has no expected participant number");
                String dev = hex(c.getPublicKey().getEncoded());
                if (!want.get(hit).devices.contains(dev)) return rs(Code.INVALID_BINDING, "Peer certificate key is not an allowed device key");
                if (!used.add(dev)) return rs(Code.PEER_SET_MISMATCH, "Duplicate device key in peer proofs");
                got.computeIfAbsent(hit, k -> new ArrayList<>()).add(pr);
                seen.computeIfAbsent(hit, k -> new HashSet<>()).add(dev);
            } catch (GeneralSecurityException | IOException e) {
                return rs(Code.INVALID_PROFILE, "Peer leaf or number binding is invalid");
            }
        }
        if (!got.keySet().equals(want.keySet())) return rs(Code.PEER_SET_MISMATCH, "Peer proofs differ from the expected participant set");
        for (String n : want.keySet()) if (!seen.get(n).equals(want.get(n).devices)) return rs(Code.PEER_SET_MISMATCH, "Peer device proofs differ from the expected device set for " + n);
        List<X509Certificate> roots = new ArrayList<>();
        List<X509CRL> crls = new ArrayList<>();
        long crlBytes = 0;
        try {
            for (byte[] b : pv.roots) roots.add(cert(b));
            for (byte[] b : pv.crls) {
                if (b == null || b.length == 0 || b.length > MAX_CRL_BYTES) return rs(Code.INVALID_INPUT, "Provisioned CRL exceeds the input limit");
                crlBytes += b.length;
                if (crlBytes > MAX_INPUT_BYTES) return rs(Code.INVALID_INPUT, "Provisioned CRLs exceed the input limit");
                crls.add(crl(b));
            }
        } catch (GeneralSecurityException | IOException e) {
            return rs(Code.INVALID_INPUT, "Provisioned trust data cannot be parsed");
        }
        for (Map.Entry<String, List<Proof>> e : got.entrySet()) {
            for (Proof pr : e.getValue()) {
                Result r = peer(want.get(e.getKey()), pr, pv, roots, crls, minDays);
                if (!r.trusted) return r;
            }
        }
        return rs(Code.TRUSTED, "All expected peers passed certificate and identity checks");
    }
    /**
     * Checks a proof for a single peer.
     * @param p       the expected peer
     * @param proof   the cert proof
     * @param pv      the provisioned data
     * @param roots   the parsed vendor roots
     * @param crls    the parsed CRLs
     * @param minDays the days of validity the leaf cert must have left
     * @return the trust result
     */
    private static Result peer(Peer p, Proof proof, Provision pv, List<X509Certificate> roots, List<X509CRL> crls, int minDays) {
        try {
            List<X509Certificate> chain = new ArrayList<>();
            for (byte[] b : proof.chain) chain.add(cert(b));
            X509Certificate leaf = chain.get(0);
            Set<TrustAnchor> anchors = new HashSet<>();
            for (X509Certificate root : roots) {
                root(root, pv.now);
                anchors.add(new TrustAnchor(root, null));
            }
            if (chain.size() > 1 && roots.stream().anyMatch(r -> equal(r, chain.get(chain.size() - 1)))) chain.remove(chain.size() - 1);
            if (chain.size() < 2) return rs(Code.INVALID_CHAIN, "RCS chain lacks an intermediate CA");
            int n = 1;
            while (n < chain.size()) {
                inter(chain.get(n), pv.now);
                n++;
            }
            certSigs(chain, roots);
            crlCheck(chain, roots, crls, pv.now);
            pkix(chain, anchors, crls, pv.now);
            int vendor = chainVendor(chain, roots);
            if (vendor < 0) return rs(Code.INVALID_CHAIN, "Peer chain does not end at a provisioned vendor root");
            leaf(leaf, pv.now, minDays);
            Pi pi = pi(leaf, pv.now);
            if (pi.vendor != vendor) return rs(Code.INVALID_BINDING, "Participant vendor ID differs from the trusted root");
            if (!Arrays.equals(p.key, pi.key)) return rs(Code.INVALID_BINDING, "Participant key differs from the expected key");
            if (!p.devices.contains(hex(leaf.getPublicKey().getEncoded()))) return rs(Code.INVALID_BINDING, "Client certificate key is not an allowed device key");
            if (!nums(leaf).contains(p.number)) return rs(Code.INVALID_BINDING, "Certificate number differs from the expected participant");
            if (!piSig(leaf, pi)) return rs(Code.INVALID_PARTICIPANT_SIGNATURE, "Participant information signature failed");
            if (!has(leaf, ACS)) return rs(Code.INVALID_PROFILE, "ACSParticipantInformation extension is absent");
            return rs(Code.TRUSTED, "Peer credential passed");
        } catch (Expired e) {
            return rs(Code.EXPIRED_OR_SHORT_LIVED, e.getMessage());
        } catch (MissingIssuer e) {
            return rs(Code.MISSING_ISSUER_KEY, e.getMessage());
        } catch (MissingCrl e) {
            return rs(Code.MISSING_CRL, e.getMessage());
        } catch (Revoked e) {
            return rs(Code.REVOKED_OR_UNCHECKABLE, e.getMessage());
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return rs(Code.INVALID_PROFILE, "Peer certificate profile validation failed: " + e.getMessage());
        }
    }
    /**
     * Checks the local cert chain against the local identity.
     * @param der  the DER cert chain, leaf first
     * @param self the local peer
     * @param now  the validation time
     * @return the trust result
     */
    static Result own(byte[][] der, Peer self, Instant now) {
        if (der == null || der.length < 2 || der.length > MAX_CHAIN || self == null || !self.valid || !num(self.number) || now == null)
            return rs(Code.INVALID_INPUT, "Local certificate trust inputs are incomplete");
        List<X509Certificate> chain = new ArrayList<>();
        List<X509Certificate> roots = new ArrayList<>();
        long size = 0;
        try {
            for (byte[] b : der) {
                if (b == null || b.length == 0 || b.length > MAX_CERT_BYTES) return rs(Code.INVALID_INPUT, "Local certificate chain exceeds the profile limit");
                size += b.length;
                if (size > MAX_INPUT_BYTES) return rs(Code.INVALID_INPUT, "Local certificate chain exceeds the input limit");
                chain.add(cert(b));
            }
            for (byte[] b : RcsRoots.der()) {
                X509Certificate r = cert(b);
                root(r, now);
                roots.add(r);
            }
            if (chain.size() > 1 && roots.stream().anyMatch(r -> equal(r, chain.get(chain.size() - 1)))) chain.remove(chain.size() - 1);
            if (chain.size() < 2) return rs(Code.INVALID_CHAIN, "Local certificate chain lacks an intermediate CA");
            int n = 1;
            while (n < chain.size()) { inter(chain.get(n), now); n++; }
            certSigs(chain, roots);
            Set<TrustAnchor> anchors = new HashSet<>();
            for (X509Certificate r : roots) anchors.add(new TrustAnchor(r, null));
            pkix(chain, anchors, Collections.emptyList(), now);
            int vendor = chainVendor(chain, roots);
            if (vendor < 0) return rs(Code.INVALID_CHAIN, "Local certificate chain does not end at a provisioned vendor root");
            X509Certificate leaf = chain.get(0);
            leaf(leaf, now, 0);
            Pi pi = pi(leaf, now);
            if (pi.vendor != vendor || !Arrays.equals(self.key, pi.key)) return rs(Code.INVALID_BINDING, "Local ParticipantInformation differs from the expected key or vendor");
            if (!self.devices.contains(hex(leaf.getPublicKey().getEncoded())) || !nums(leaf).contains(self.number)) return rs(Code.INVALID_BINDING, "Local certificate differs from the expected number or device key");
            if (!piSig(leaf, pi)) return rs(Code.INVALID_PARTICIPANT_SIGNATURE, "Local ParticipantInformation signature failed");
            if (!has(leaf, ACS)) return rs(Code.INVALID_PROFILE, "ACSParticipantInformation extension is absent");
            return rs(Code.TRUSTED, "Local certificate passed issuer and identity checks");
        } catch (Expired e) {
            return rs(Code.EXPIRED_OR_SHORT_LIVED, e.getMessage());
        } catch (MissingIssuer e) {
            return rs(Code.MISSING_ISSUER_KEY, e.getMessage());
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return rs(Code.INVALID_PROFILE, "Local certificate profile check failed: " + e.getMessage());
        }
    }

    /**
     * Checks each cert signature in a chain against its issuer.
     * @param chain the certs, leaf first
     * @param roots the vendor roots
     * @throws GeneralSecurityException when an issuer is missing or a name, alg, or signature is invalid
     * @throws IOException              when a cert doesn't parse
     */
    private static void certSigs(List<X509Certificate> chain, List<X509Certificate> roots) throws GeneralSecurityException, IOException {
        int n = 0;
        while (n < chain.size()) {
            X509Certificate c = chain.get(n);
            X509Certificate issuer = n + 1 < chain.size() ? chain.get(n + 1) : rootFor(c, roots);
            if (issuer == null) throw new MissingIssuer("Issuer certificate or public key is missing for " + c.getIssuerX500Principal());
            if (!Arrays.equals(c.getIssuerX500Principal().getEncoded(), issuer.getSubjectX500Principal().getEncoded())) throw new GeneralSecurityException("certificate issuer name differs from issuer subject name");
            int bits = issuer.getPublicKey() instanceof java.security.interfaces.ECPublicKey ? ((java.security.interfaces.ECPublicKey)issuer.getPublicKey()).getParams().getCurve().getField().getFieldSize() : 0;
            String want = bits == 256 ? "SHA256withECDSA" : bits == 384 ? "SHA384withECDSA" : bits == 521 ? "SHA512withECDSA" : "";
            if (!want.equals(sigAlg(certSigAlg(c)))) throw new GeneralSecurityException("certificate signature algorithm does not match issuer key");
            c.verify(issuer.getPublicKey());
            n++;
        }
    }

    /**
     * Reads the signature AlgorithmIdentifier from a cert.
     * @param c the cert
     * @return the DER bytes of the alg
     * @throws GeneralSecurityException when the inner and outer algs differ
     * @throws IOException              when the cert doesn't parse
     */
    private static byte[] certSigAlg(X509Certificate c) throws GeneralSecurityException, IOException {
        Der cert = new Der(c.getEncoded()).child(0x30);
        Der tbs = cert.child(0x30);
        if (tbs.p < tbs.end && (tbs.b[tbs.p] & 255) == 0xa0) tbs.any();
        tbs.child(0x02);
        byte[] inner = tbs.child(0x30).raw();
        byte[] outer = cert.child(0x30).raw();
        if (!Arrays.equals(inner, outer)) throw new GeneralSecurityException("certificate signature AlgorithmIdentifiers differ");
        return outer;
    }

    /**
     * Reads the signature AlgorithmIdentifier from a CRL.
     * @param c the CRL
     * @return the DER bytes of the alg
     * @throws GeneralSecurityException when the inner and outer algs differ
     * @throws IOException              when the CRL doesn't parse
     */
    private static byte[] crlSigAlg(X509CRL c) throws GeneralSecurityException, IOException {
        Der list = new Der(c.getEncoded()).child(0x30);
        Der tbs = list.child(0x30);
        if (tbs.p < tbs.end && (tbs.b[tbs.p] & 255) == 0x02) tbs.child(0x02);
        byte[] inner = tbs.child(0x30).raw();
        byte[] outer = list.child(0x30).raw();
        if (!Arrays.equals(inner, outer)) throw new GeneralSecurityException("CRL signature AlgorithmIdentifiers differ");
        return outer;
    }

    /**
     * Checks the CRL distribution points ext of a cert.
     * @param c the cert
     * @throws GeneralSecurityException when the ext is absent/invalid
     */
    private static void crlDp(X509Certificate c) throws GeneralSecurityException {
        try {
            Der all = ext(c, "2.5.29.31");
            Der points = all.child(0x30);
            int count = 0;
            while (!points.end()) {
                Der point = points.child(0x30);
                Der name = point.child(0xa0).child(0xa0);
                int uris = 0;
                while (!name.end()) {
                    Der uri = name.any();
                    if (uri.tag != 0x86) throw new GeneralSecurityException("CRL distribution point must contain URI names only");
                    String s = new String(uri.val(), StandardCharsets.US_ASCII);
                    java.net.URI u = java.net.URI.create(s);
                    if (!u.isAbsolute() || !u.getScheme().equalsIgnoreCase("http") || u.getHost() == null) throw new GeneralSecurityException("CRL distribution URI is invalid");
                    uris++;
                }
                if (uris == 0 || !point.end()) throw new GeneralSecurityException("CRL distribution point is incomplete");
                count++;
            }
            if (count == 0 || !all.end()) throw new GeneralSecurityException("CRL distribution points are absent");
        } catch (IOException e) {
            throw new GeneralSecurityException("CRL distribution points are invalid", e);
        }
    }
    /**
     * Checks the intermediate certs of a chain against the signed CRLs.
     * @param chain the certs, leaf first
     * @param roots the vendor roots
     * @param crls  the CRLs
     * @param now   the validation time
     * @throws GeneralSecurityException when a CRL is missing/stale/badly signed or lists a cert
     * @throws IOException              when a CRL doesn't parse
     */
    private static void crlCheck(List<X509Certificate> chain, List<X509Certificate> roots, List<X509CRL> crls, Instant now) throws GeneralSecurityException, IOException {
        int n = 1;
        while (n < chain.size()) {
            X509Certificate c = chain.get(n);
            X509Certificate issuer = n + 1 < chain.size() ? chain.get(n + 1) : rootFor(c, roots);
            if (issuer == null) throw new MissingIssuer("Issuer certificate or public key is missing for " + c.getIssuerX500Principal());
            X509CRL chosen = null;
            for (X509CRL r : crls) {
                if (!r.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) continue;
                try {
                    int bits = issuer.getPublicKey() instanceof java.security.interfaces.ECPublicKey ? ((java.security.interfaces.ECPublicKey)issuer.getPublicKey()).getParams().getCurve().getField().getFieldSize() : 0;
                    String want = bits == 256 ? "SHA256withECDSA" : bits == 384 ? "SHA384withECDSA" : bits == 521 ? "SHA512withECDSA" : "";
                    if (!want.equals(sigAlg(crlSigAlg(r)))) throw new GeneralSecurityException("CRL signature algorithm does not match issuer key");
                    r.verify(issuer.getPublicKey());
                    chosen = r;
                } catch (GeneralSecurityException | IOException | ClassCastException e) { throw new Revoked("CRL signature check failed for issuer " + issuer.getSubjectX500Principal()); }
                break;
            }
            if (chosen == null) throw new MissingCrl("Signed CRL is missing for issuer " + issuer.getSubjectX500Principal());
            Date next = chosen.getNextUpdate();
            if (chosen.getThisUpdate().toInstant().isAfter(now) || next == null || next.toInstant().isBefore(now))
                throw new Revoked("Signed CRL is stale or not yet valid for issuer " + issuer.getSubjectX500Principal());
            if (chosen.isRevoked(c)) throw new Revoked("Intermediate CA certificate appears on its issuer CRL");
            n++;
        }
    }
    /**
     * Finds the root that issued a cert.
     * @param c     the cert
     * @param roots the vendor roots
     * @return the root, or null when none matches
     */
    private static X509Certificate rootFor(X509Certificate c, List<X509Certificate> roots) {
        for (X509Certificate r : roots) if (c.getIssuerX500Principal().equals(r.getSubjectX500Principal())) return r;
        return null;
    }
    /**
     * Runs PKIX path validation on a chain.
     * @param chain the certs, leaf first
     * @param roots the trust anchors
     * @param crls  the CRLs
     * @param now   the validation time
     * @throws GeneralSecurityException when the path doesn't validate
     */
    private static void pkix(List<X509Certificate> chain, Set<TrustAnchor> roots, List<X509CRL> crls, Instant now) throws GeneralSecurityException {
        CertPath path = CertificateFactory.getInstance("X.509").generateCertPath(chain);
        PKIXParameters params = new PKIXParameters(roots);
        params.setDate(Date.from(now));
        params.setRevocationEnabled(false);
        List<CRL> store = new ArrayList<>(crls);
        params.addCertStore(CertStore.getInstance("Collection", new CollectionCertStoreParameters(store)));
        params.addCertPathChecker(new RcsChecker());
        CertPathValidator v = CertPathValidator.getInstance("PKIX");
        v.validate(path, params);
    }
    /**
     * Checks a vendor root cert against the root profile.
     * @param c   the root cert
     * @param now the validation time
     * @throws GeneralSecurityException when the cert breaks the profile
     * @throws IOException              when an ext doesn't parse
     */
    private static void root(X509Certificate c, Instant now) throws GeneralSecurityException, IOException {
        c.checkValidity(Date.from(now));
        boolean[] ku = c.getKeyUsage();
        long life = c.getNotAfter().getTime() - c.getNotBefore().getTime();
        if (c.getVersion() != 3 || c.getSerialNumber().signum() <= 0 || c.getSerialNumber().bitLength() > 159 || life < 365 * DAY * 1000 || life > 3652 * DAY * 1000 || c.getBasicConstraints() < 0 || ku == null || ku.length < 7 || !ku[5] || !ku[6] || !only(ku, 5, 6) || !critical(c, "2.5.29.19") || !critical(c, "2.5.29.15") || critical(c, VID) || !has(c, "2.5.29.14") || !exts(c, "2.5.29.14", "2.5.29.15", "2.5.29.19", "2.5.29.32", VID))
            throw new GeneralSecurityException("invalid vendor root CA profile");
        integer(c, VID);
        if (!(c.getPublicKey() instanceof java.security.interfaces.ECPublicKey)) throw new GeneralSecurityException("vendor root key is not EC");
        int bits = ((java.security.interfaces.ECPublicKey)c.getPublicKey()).getParams().getCurve().getField().getFieldSize();
        if (bits != 384 && bits != 521) throw new GeneralSecurityException("vendor root EC curve is not permitted");
    }
    /**
     * Checks an intermediate CA cert against the profile.
     * @param c   the intermediate cert
     * @param now the validation time
     * @throws GeneralSecurityException when the cert breaks the profile
     */
    private static void inter(X509Certificate c, Instant now) throws GeneralSecurityException {
        c.checkValidity(Date.from(now));
        long life = c.getNotAfter().getTime() - c.getNotBefore().getTime();
        boolean[] ku = c.getKeyUsage();
        List<String> eku = c.getExtendedKeyUsage();
        if (c.getVersion() != 3 || c.getSerialNumber().signum() <= 0 || c.getSerialNumber().bitLength() > 159 || life < 365 * DAY * 1000 || life > 1827 * DAY * 1000 || c.getBasicConstraints() < 0 || ku == null || ku.length < 7 || !ku[5] || !ku[6] || !only(ku, 5, 6) || eku == null || !eku.equals(Collections.singletonList(EKU)) || !critical(c, "2.5.29.19") || !critical(c, "2.5.29.15") || !has(c, "2.5.29.31") || critical(c, "2.5.29.31") || !has(c, "2.5.29.14") || critical(c, "2.5.29.14") || !has(c, "2.5.29.35") || critical(c, "2.5.29.35") || !exts(c, "2.5.29.14", "2.5.29.15", "2.5.29.19", "2.5.29.31", "2.5.29.32", "2.5.29.35", "2.5.29.37", "1.3.6.1.5.5.7.1.1"))
            throw new GeneralSecurityException("invalid intermediate CA profile");
        crlDp(c);
        curve(c.getPublicKey());
    }
    /**
     * Checks a client leaf cert against the profile.
     * @param c       the leaf cert
     * @param now     the validation time
     * @param minDays the days of validity the cert must have left
     * @throws GeneralSecurityException when the cert breaks the profile
     * @throws IOException              when an ext doesn't parse
     */
    private static void leaf(X509Certificate c, Instant now, int minDays) throws GeneralSecurityException, IOException {
        c.checkValidity(Date.from(now));
        long life = c.getNotAfter().getTime() - c.getNotBefore().getTime();
        boolean[] ku = c.getKeyUsage();
        List<String> eku = c.getExtendedKeyUsage();
        if (life < 45 * DAY * 1000 || life > 76 * DAY * 1000 || minDays > 0 && c.getNotAfter().toInstant().isBefore(now.plus(Duration.ofDays(minDays)))) throw new Expired("Client certificate lifetime or remaining validity is insufficient");
        if (c.getVersion() != 3 || c.getSerialNumber().signum() <= 0 || c.getSerialNumber().bitLength() > 159 || c.getBasicConstraints() >= 0 || ku == null || ku.length == 0 || !ku[0] || !only(ku, 0) || eku == null || !eku.equals(Collections.singletonList(EKU)) || !critical(c, "2.5.29.15") || !has(c, "2.5.29.32") || critical(c, "2.5.29.32") || !has(c, PI) || !has(c, "2.5.29.17") || !has(c, ACS) || !has(c, "2.5.29.35") || critical(c, "2.5.29.35") || !exts(c, "2.5.29.14", "2.5.29.15", "2.5.29.17", "2.5.29.19", "2.5.29.32", "2.5.29.35", "2.5.29.37", "1.3.6.1.5.5.7.1.1", PI, ACS)) throw new GeneralSecurityException("invalid client certificate profile");
        policy(c);
        name(c.getSubjectX500Principal());
        curve(c.getPublicKey());
    }
    /**
     * Checks that a subject has a single common name that is a UUIDv4.
     * @param subject the cert subject
     * @throws IOException              when the name doesn't parse
     * @throws GeneralSecurityException when the name breaks the profile
     */
    private static void name(javax.security.auth.x500.X500Principal subject) throws IOException, GeneralSecurityException {
        Der top = new Der(subject.getEncoded());
        Der seq = top.child(0x30);
        Der set = seq.child(0x31);
        Der attr = set.child(0x30);
        Der oid = attr.child(0x06);
        Der val = attr.any();
        if (!Arrays.equals(oid.val(), new byte[]{0x55, 0x04, 0x03}) || (val.tag != 0x0c && val.tag != 0x13) || !attr.end() || !set.end() || !seq.end() || !top.end()) throw new GeneralSecurityException("client subject must contain one UTF8 or printable common name");
        String s = new String(val.val(), val.tag == 0x13 ? StandardCharsets.US_ASCII : StandardCharsets.UTF_8);
        if (!s.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")) throw new GeneralSecurityException("client subject common name is not UUIDv4");
    }
    /**
     * Checks the cert policies ext for the RCS E2EE policy.
     * @param c the cert
     * @throws IOException              when the ext doesn't parse
     * @throws GeneralSecurityException when the policy is absent/has qualifiers
     */
    private static void policy(X509Certificate c) throws IOException, GeneralSecurityException {
        Der top = ext(c, "2.5.29.32");
        Der seq = top.child(0x30);
        boolean found = false;
        while (!seq.end()) {
            Der item = seq.child(0x30);
            Der oid = item.child(0x06);
            if (Arrays.equals(oid.val(), new byte[]{0x67, (byte)0x81, 0x12, 0x02, 0x01, 0x02})) found = true;
            if (!item.end()) throw new GeneralSecurityException("certificate policy qualifier is not allowed");
        }
        if (!found) throw new GeneralSecurityException("RCS E2EE certificate policy is absent");
    }
    /**
     * Parses the ParticipantInformation ext of a cert.
     * @param c   the leaf cert
     * @param now the validation time
     * @return the parsed info
     * @throws IOException              when the ext doesn't parse
     * @throws GeneralSecurityException when the info is invalid/expired
     */
    private static Pi pi(X509Certificate c, Instant now) throws IOException, GeneralSecurityException {
        if (!critical(c, PI)) throw new GeneralSecurityException("ParticipantInformation extension is not critical");
        Der all = ext(c, PI);
        Der seq = all.child(0x30);
        Pi p = new Pi();
        Der v = seq.child(0x02);
        p.vraw = v.raw();
        p.vendor = exactInt(v.big());
        p.valid = seq.child(0x30).raw();
        Der val = new Der(p.valid).child(0x30);
        p.nb = time(val.any());
        p.na = time(val.any());
        if (!val.end() || p.na - p.nb < 45 * DAY || p.na - p.nb > 76 * DAY || p.nb > now.getEpochSecond() || p.na <= now.getEpochSecond()) throw new Expired("Participant signature validity is expired or outside the profile");
        p.alg = seq.child(0x30).raw();
        p.sig = bit(seq.child(0x03));
        p.key = c.getPublicKey().getEncoded();
        p.rolls = new ArrayList<>();
        if (!seq.end() && (seq.b[seq.p] & 255) == 0x30) p.key = seq.child(0x30).raw();
        if (!seq.end()) {
            Der wrapper = seq.any();
            if (wrapper.tag != 0xa0 || !seq.end()) throw new GeneralSecurityException("invalid ParticipantKeyRoll field");
            Der rolls = new Der(wrapper.val());
            while (!rolls.end()) {
                Der one = rolls.child(0x30);
                byte[] alg = one.child(0x30).raw();
                byte[] sig = bit(one.child(0x03));
                byte[] old = one.child(0x30).raw();
                if (!one.end()) throw new GeneralSecurityException("invalid ParticipantKeyRoll sequence");
                p.rolls.add(new Roll(alg, sig, old));
            }
            if (p.rolls.isEmpty() || p.rolls.size() > 5) throw new GeneralSecurityException("ParticipantKeyRoll count is outside the profile");
        }
        if (!seq.end() || !all.end()) throw new GeneralSecurityException("trailing ParticipantInformation data");
        return p;
    }
    /**
     * Checks the ParticipantInformation signature and its key roll chain.
     * @param c the leaf cert
     * @param p the parsed info
     * @return true when every signature is valid
     * @throws GeneralSecurityException when a key or alg is invalid
     * @throws IOException              when the cert doesn't parse
     */
    private static boolean piSig(X509Certificate c, Pi p) throws GeneralSecurityException, IOException {
        Der top = new Der(c.getTBSCertificate());
        Der body = top.child(0x30);
        if (body.p < body.end && (body.b[body.p] & 255) == 0xa0) body.any();
        body.child(0x02);
        body.child(0x30);
        body.child(0x30);
        body.child(0x30);
        Der subject = body.child(0x30);
        Der spki = body.child(0x30);
        byte[] san = ext(c, "2.5.29.17").raw();
        byte[] tbs = seq(subject.raw(), p.vraw, p.valid, spki.raw(), san);
        PublicKey k = key(p.key);
        if (!verify(p.alg, k, tbs, p.sig)) return false;
        byte[] prev = p.key;
        for (Roll r : p.rolls) {
            if (!verify(r.alg, key(r.old), prev, r.sig)) return false;
            prev = r.old;
        }
        return true;
    }
    /**
     * Reads the global numbers from the tel URIs in the SAN of a cert.
     * @param c the cert
     * @return the numbers
     * @throws GeneralSecurityException when the SAN is absent/malformed or has no number
     */
    private static List<String> nums(X509Certificate c) throws GeneralSecurityException {
        Collection<List<?>> all = c.getSubjectAlternativeNames();
        if (all == null) throw new GeneralSecurityException("certificate SAN is absent");
        List<String> out = new ArrayList<>();
        for (List<?> e : all) {
            if (e.size() < 2 || !(e.get(0) instanceof Integer)) throw new GeneralSecurityException("SAN entry is malformed");
            if (!Integer.valueOf(6).equals(e.get(0))) continue;
            if (!(e.get(1) instanceof String)) throw new GeneralSecurityException("SAN URI is not text");
            java.net.URI u;
            try { u = new java.net.URI((String)e.get(1)); }
            catch (java.net.URISyntaxException x) { throw new GeneralSecurityException("SAN URI is malformed", x); }
            String n = u.getRawSchemeSpecificPart();
            if (!"tel".equalsIgnoreCase(u.getScheme()) || u.getRawFragment() != null || !num(n)) throw new GeneralSecurityException("SAN URI is not a global number tel URI");
            out.add(n);
        }
        if (out.isEmpty()) throw new GeneralSecurityException("global number tel URI is absent");
        return out;
    }
    /**
     * Finds the vendor ID of the root a chain ends at.
     * @param chain the certs, leaf first
     * @param roots the vendor roots
     * @return the vendor ID, or -1 when the chain doesn't end at a root
     * @throws GeneralSecurityException when the vendor ID ext is invalid
     * @throws IOException              when the vendor ID ext doesn't parse
     */
    private static int chainVendor(List<X509Certificate> chain, List<X509Certificate> roots) throws GeneralSecurityException, IOException {
        X509Certificate top = chain.get(chain.size() - 1);
        for (X509Certificate root : roots) {
            if (equal(top, root)) return integer(root, VID);
            if (Arrays.equals(top.getIssuerX500Principal().getEncoded(), root.getSubjectX500Principal().getEncoded())) {
                boolean verified = false;
                try { top.verify(root.getPublicKey()); verified = true; }
                catch (java.security.SignatureException e) { verified = false; }
                catch (java.security.InvalidKeyException e) { verified = false; }
                if (verified) return integer(root, VID);
            }
        }
        return -1;
    }
    /**
     * Parses a DER cert.
     * @param b the DER bytes
     * @return the cert
     * @throws GeneralSecurityException when the size is out of limit/the bytes aren't a single exact DER value
     * @throws IOException              when the cert doesn't parse
     */
    private static X509Certificate cert(byte[] b) throws GeneralSecurityException, IOException {
        if (b == null || b.length == 0 || b.length > MAX_CERT_BYTES) throw new GeneralSecurityException("certificate size is outside the input limit");
        ByteArrayInputStream in = new ByteArrayInputStream(b);
        X509Certificate c = (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
        if (in.available() != 0 || !Arrays.equals(b, c.getEncoded())) throw new GeneralSecurityException("certificate is not one exact DER value");
        return c;
    }
    /**
     * Parses a DER CRL.
     * @param b the DER bytes
     * @return the CRL
     * @throws GeneralSecurityException when the size is out of limit/the bytes aren't a single exact DER value
     * @throws IOException              when the CRL doesn't parse
     */
    private static X509CRL crl(byte[] b) throws GeneralSecurityException, IOException {
        if (b == null || b.length == 0 || b.length > MAX_CRL_BYTES) throw new GeneralSecurityException("CRL size is outside the input limit");
        ByteArrayInputStream in = new ByteArrayInputStream(b);
        X509CRL c = (X509CRL)CertificateFactory.getInstance("X.509").generateCRL(in);
        if (in.available() != 0 || !Arrays.equals(b, c.getEncoded())) throw new GeneralSecurityException("CRL is not one exact DER value");
        return c;
    }
    /**
     * Reads the vendor ID integer from a cert ext.
     * @param c   the cert
     * @param oid the ext OID
     * @return the vendor ID
     * @throws IOException              when the ext doesn't parse
     * @throws GeneralSecurityException when the ID is invalid
     */
    /**
     * Messages (fork): BigInteger.intValueExact without it (that method is Android 12+, Android 11 crashed in the
     * encryption certificate checks).
     * @param b the number
     * @return the number as an int
     * @throws ArithmeticException when it doesn't fit an int, like intValueExact
     */
    private static int exactInt(java.math.BigInteger b) {
        if (b.bitLength() > 31) throw new ArithmeticException("BigInteger out of int range");
        return b.intValue();
    }

    private static int integer(X509Certificate c, String oid) throws IOException, GeneralSecurityException {
        Der top = ext(c, oid);
        Der n = top.child(0x02);
        if (!top.end() || n.big().signum() < 0) throw new GeneralSecurityException("invalid vendor ID extension");
        return exactInt(n.big());
    }
    /**
     * Reads the value of a cert ext.
     * @param c   the cert
     * @param oid the ext OID
     * @return the unwrapped ext value
     * @throws IOException              when the ext doesn't parse
     * @throws GeneralSecurityException when the ext is missing/wrapped wrong
     */
    private static Der ext(X509Certificate c, String oid) throws IOException, GeneralSecurityException {
        byte[] b = c.getExtensionValue(oid);
        if (b == null) throw new GeneralSecurityException("missing extension " + oid);
        Der top = new Der(b);
        Der value = top.child(0x04);
        if (!top.end()) throw new GeneralSecurityException("invalid extension wrapper");
        return new Der(value.val());
    }
    /**
     * Checks whether a cert marks an ext critical.
     * @param c   the cert
     * @param oid the ext OID
     * @return true when the ext is critical
     */
    private static boolean critical(X509Certificate c, String oid) { Set<String> x=c.getCriticalExtensionOIDs(); return x!=null && x.contains(oid); }
    /**
     * Checks whether a cert has an ext.
     * @param c   the cert
     * @param oid the ext OID
     * @return true when the ext is present
     */
    private static boolean has(X509Certificate c, String oid) { return c.getExtensionValue(oid)!=null; }
    /**
     * Checks that every ext on a cert is in an allow list.
     * @param c     the cert
     * @param allow the allowed ext OIDs
     * @return true when no other ext is present
     */
    private static boolean exts(X509Certificate c, String... allow) {
        Set<String> all = new HashSet<>();
        Set<String> crit = c.getCriticalExtensionOIDs();
        Set<String> non = c.getNonCriticalExtensionOIDs();
        if (crit != null) all.addAll(crit);
        if (non != null) all.addAll(non);
        for (String oid : all) {
            boolean found = false;
            for (String a : allow) if (a.equals(oid)) found = true;
            if (!found) return false;
        }
        return true;
    }
    /**
     * Checks that every set bit is in an allow list.
     * @param bits  the bits (for example key usage)
     * @param allow the allowed bit indexes
     * @return true when no other bit is set
     */
    private static boolean only(boolean[] bits, int... allow) { for(int n=0;n<bits.length;n++)if(bits[n]){boolean found=false;for(int a:allow)if(a==n)found=true;if(!found)return false;}return true; }
    /**
     * Maps a signature AlgorithmIdentifier to a JCA name.
     * @param a the DER bytes of the alg
     * @return the JCA signature name
     * @throws IOException              when the alg doesn't parse
     * @throws GeneralSecurityException when the alg has params/isn't permitted
     */
    private static String sigAlg(byte[] a) throws IOException, GeneralSecurityException {
        Der top = new Der(a);
        Der d = top.child(0x30);
        byte[] o = d.child(0x06).val();
        if (!d.end() || !top.end()) throw new GeneralSecurityException("signature AlgorithmIdentifier parameters are not permitted");
        if(Arrays.equals(o,new byte[]{0x2a,(byte)0x86,0x48,(byte)0xce,0x3d,0x04,0x03,0x02}))return "SHA256withECDSA";
        if(Arrays.equals(o,new byte[]{0x2a,(byte)0x86,0x48,(byte)0xce,0x3d,0x04,0x03,0x03}))return "SHA384withECDSA";
        if(Arrays.equals(o,new byte[]{0x2a,(byte)0x86,0x48,(byte)0xce,0x3d,0x04,0x03,0x04}))return "SHA512withECDSA";
        throw new GeneralSecurityException("signature algorithm is not permitted");
    }
    /**
     * Gets the curve size from an EC public key.
     * @param k the key
     * @return 256 or 384
     * @throws GeneralSecurityException when the key isn't an EC key/the curve isn't allowed
     */
    private static int curve(PublicKey k) throws GeneralSecurityException {
        if (!(k instanceof java.security.interfaces.ECPublicKey) || k.getEncoded() == null) throw new GeneralSecurityException("key is not an encoded EC key");
        try {
            Der top = new Der(k.getEncoded());
            Der spki = top.child(0x30);
            Der alg = spki.child(0x30);
            byte[] oid = alg.child(0x06).val();
            byte[] crv = alg.child(0x06).val();
            Der bits = spki.child(0x03);
            if (!alg.end() || bits.val().length < 2 || bits.val()[0] != 0 || !spki.end() || !top.end() || !Arrays.equals(oid, new byte[]{0x2a,(byte)0x86,0x48,(byte)0xce,0x3d,0x02,0x01})) throw new GeneralSecurityException("EC SubjectPublicKeyInfo is invalid");
            if (Arrays.equals(crv, new byte[]{0x2a,(byte)0x86,0x48,(byte)0xce,0x3d,0x03,0x01,0x07})) return 256;
            if (Arrays.equals(crv, new byte[]{0x2b,(byte)0x81,0x04,0x00,0x22})) return 384;
            throw new GeneralSecurityException("EC curve is not allowed");
        } catch (IOException e) { throw new GeneralSecurityException("EC SubjectPublicKeyInfo is invalid", e); }
    }
    /**
     * Checks a signature after matching its alg to the key curve.
     * @param a the DER bytes of the signature alg
     * @param k the signing key
     * @param m the signed message
     * @param s the signature
     * @return true when the signature is valid
     * @throws GeneralSecurityException when the alg doesn't match the key/the check fails
     * @throws IOException              when the alg doesn't parse
     */
    private static boolean verify(byte[] a,PublicKey k,byte[] m,byte[] s)throws GeneralSecurityException,IOException{String got=sigAlg(a);String want=curve(k)==256?"SHA256withECDSA":"SHA384withECDSA";if(!got.equals(want))throw new GeneralSecurityException("signature algorithm does not match signing key");return verify(got,k,m,s);}
    /**
     * Checks a signature w/ a JCA alg name.
     * @param a the JCA signature name
     * @param k the signing key
     * @param m the signed message
     * @param s the signature
     * @return true when the signature is valid
     * @throws GeneralSecurityException when the alg or key is invalid
     */
    private static boolean verify(String a,PublicKey k,byte[] m,byte[] s)throws GeneralSecurityException{Signature v=Signature.getInstance(a);v.initVerify(k);v.update(m);return v.verify(s);}
    /**
     * Decodes an EC public key.
     * @param b the X.509 encoded key
     * @return the key
     * @throws GeneralSecurityException when the key is invalid
     */
    private static PublicKey key(byte[] b) throws GeneralSecurityException {
        java.security.spec.X509EncodedKeySpec s=new java.security.spec.X509EncodedKeySpec(b);
        try{return java.security.KeyFactory.getInstance("EC").generatePublic(s);}
        catch(java.security.spec.InvalidKeySpecException e){throw new GeneralSecurityException("participant key is invalid",e);}
    }
    /**
     * Parses an ASN.1 UTCTime/GeneralizedTime value.
     * @param d the time element
     * @return the time in epoch seconds
     * @throws GeneralSecurityException when the encoding or value is invalid
     */
    private static long time(Der d) throws GeneralSecurityException {
        String s = new String(d.val(), StandardCharsets.US_ASCII);
        try {
            java.time.format.DateTimeFormatter f;
            if (d.tag == 0x17 && s.matches("[0-9]{12}Z")) {
                f = new java.time.format.DateTimeFormatterBuilder()
                        .appendValueReduced(java.time.temporal.ChronoField.YEAR, 2, 2, 1950)
                        .appendPattern("MMddHHmmss'Z'")
                        .toFormatter(java.util.Locale.ROOT)
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT);
            } else if (d.tag == 0x18 && s.matches("[0-9]{14}Z")) {
                f = java.time.format.DateTimeFormatter.ofPattern("uuuuMMddHHmmss'Z'", java.util.Locale.ROOT)
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT);
            } else throw new GeneralSecurityException("participant validity time encoding is invalid");
            return java.time.LocalDateTime.parse(s, f).toEpochSecond(java.time.ZoneOffset.UTC);
        } catch (java.time.DateTimeException e) {
            throw new GeneralSecurityException("participant validity time is invalid", e);
        }
    }
    /**
     * Reads the content from a BIT STRING that has no unused bits.
     * @param d the BIT STRING element
     * @return the content bytes
     * @throws GeneralSecurityException when the string isn't byte aligned
     */
    private static byte[] bit(Der d)throws GeneralSecurityException{byte[] b=d.val();if(b.length<1||b[0]!=0)throw new GeneralSecurityException("signature BIT STRING is not aligned");return Arrays.copyOfRange(b,1,b.length);}
    /**
     * Encodes bytes as a length-prefixed vector.
     * @param b the bytes
     * @return the vector
     */
    private static byte[] vec(byte[] b){ByteArrayOutputStream o=new ByteArrayOutputStream();writeVec(o,b);return o.toByteArray();}
    /**
     * Writes a length-prefixed vector to a stream.
     * @param o the stream
     * @param b the bytes
     */
    private static void writeVec(ByteArrayOutputStream o,byte[] b){int n=b.length;if(n<64)o.write(n);else if(n<16384){o.write(0x40|n>>>8);o.write(n);}else{o.write(0x80|n>>>24);o.write(n>>>16);o.write(n>>>8);o.write(n);}o.write(b,0,b.length);}
    /**
     * Wraps byte arrays in a DER SEQUENCE.
     * @param a the encoded items
     * @return the DER bytes
     */
    private static byte[] seq(byte[]... a){ByteArrayOutputStream o=new ByteArrayOutputStream();for(byte[] b:a)o.write(b,0,b.length);return der(0x30,o.toByteArray());}
    /**
     * Encodes a DER value.
     * @param tag the tag byte
     * @param b   the content
     * @return the DER bytes
     */
    private static byte[] der(int tag,byte[] b){ByteArrayOutputStream o=new ByteArrayOutputStream();o.write(tag);int n=b.length;if(n<128)o.write(n);else{int z=0;for(int q=n;q>0;q>>>=8)z++;o.write(0x80|z);for(int q=z-1;q>=0;q--)o.write(n>>>(8*q));}o.write(b,0,n);return o.toByteArray();}
    /**
     * Concatenates byte arrays.
     * @param a the arrays
     * @return the joined bytes
     */
    private static byte[] cat(byte[]... a){ByteArrayOutputStream o=new ByteArrayOutputStream();for(byte[] b:a)o.write(b,0,b.length);return o.toByteArray();}
    /**
     * Checks for a global phone number (+ and 2 to 15 digits).
     * @param n the number, or null
     * @return true when {@code n} is a global number
     */
    private static boolean num(String n){return n!=null&&n.matches("\\+[1-9][0-9]{1,14}");}
    /**
     * Encodes bytes as a Base64 string for set lookups.
     * @param b the bytes
     * @return the Base64 string
     */
    private static String hex(byte[] b){return java.util.Base64.getEncoder().encodeToString(b);}
    /**
     * Checks whether two certs have the same encoding.
     * @param a the first cert
     * @param b the second cert
     * @return true when the encodings match
     */
    private static boolean equal(X509Certificate a,X509Certificate b){try{return Arrays.equals(a.getEncoded(),b.getEncoded());}catch(GeneralSecurityException e){return false;}}
    /**
     * Checks that a list of byte arrays is within the limits.
     * @param a     the arrays
     * @param count the max array count
     * @param item  the max size of an array
     * @param total the max total size
     * @return true when the list is non-empty and within the limits
     */
    private static boolean bounded(byte[][] a, int count, int item, long total) {
        if (a == null || a.length == 0 || a.length > count) return false;
        long size = 0;
        for (byte[] b : a) {
            if (b == null || b.length == 0 || b.length > item) return false;
            size += b.length;
            if (size > total) return false;
        }
        return true;
    }
    /**
     * Deep copies a list of byte arrays.
     * @param a the arrays, or null
     * @return the copy, or null when {@code a} is null
     */
    private static byte[][] copy(byte[][] a){if(a==null)return null;byte[][] r=new byte[a.length][];for(int n=0;n<a.length;n++)r[n]=a[n]==null?null:a[n].clone();return r;}
    /**
     * Builds a result.
     * @param c the outcome code
     * @param s the message
     * @return the result
     */
    private static Result rs(Code c,String s){return new Result(c,s);}
    /**
     * Path checker that marks the ParticipantInformation ext as handled.
     */
    private static final class RcsChecker extends PKIXCertPathChecker {
        /**
         * Rejects forward checking.
         * @param forward true for forward checking
         * @throws CertPathValidatorException when {@code forward} is true
         */
        public void init(boolean forward) throws CertPathValidatorException {
            if (forward) throw new CertPathValidatorException("RCS path checker requires reverse order");
        }
        /**
         * Says this checker doesn't support forward checking.
         * @return false
         */
        public boolean isForwardCheckingSupported() { return false; }
        /**
         * Lists the ext this checker handles.
         * @return the ParticipantInformation OID
         */
        public Set<String> getSupportedExtensions() { return Collections.singleton(PI); }
        /**
         * Marks the ParticipantInformation ext as resolved on an X.509 cert.
         * @param c          the cert
         * @param unresolved the unresolved critical ext OIDs, or null
         * @throws CertPathValidatorException when the cert isn't X.509
         */
        public void check(Certificate c, Collection<String> unresolved) throws CertPathValidatorException {
            if (!(c instanceof X509Certificate)) throw new CertPathValidatorException("non-X.509 certificate in RCS path");
            if (unresolved != null) unresolved.remove(PI);
        }
    }
    /**
     * Parsed ParticipantInformation (vendor ID, validity, signature, key, and key rolls).
     */
    private static final class Pi{int vendor;byte[] vraw,valid,alg,sig,key;long nb,na;List<Roll> rolls;}
    /**
     * A key roll entry (alg, signature, and old key).
     */
    private static final class Roll{final byte[] alg,sig,old;Roll(byte[] a,byte[] s,byte[] o){alg=a;sig=s;old=o;}}
    /**
     * Signals an expired or too short lived cert/validity.
     */
    private static final class Expired extends GeneralSecurityException{private static final long serialVersionUID=1L;Expired(String s){super(s);}}
    /**
     * Signals a revoked cert or an unusable CRL.
     */
    private static final class Revoked extends GeneralSecurityException{private static final long serialVersionUID=1L;Revoked(String s){super(s);}}
    /**
     * Signals a missing CRL.
     */
    private static final class MissingCrl extends GeneralSecurityException{private static final long serialVersionUID=1L;MissingCrl(String s){super(s);}}
    /**
     * Signals a missing issuer cert or key.
     */
    private static final class MissingIssuer extends GeneralSecurityException{private static final long serialVersionUID=1L;MissingIssuer(String s){super(s);}}

    /**
     * Minimal DER reader over a byte range.
     */
    private static final class Der{
        final byte[] b;int p,end,tag,start,len,head;
        /**
         * Reads a whole buffer.
         * @param b the DER bytes
         * @throws IOException when {@code b} is null
         */
        Der(byte[] b)throws IOException{if(b==null)throw new IOException("missing DER");this.b=b;p=0;end=b.length;tag=-1;start=0;len=b.length;head=0;}
        /**
         * Reads a child element range.
         * @param b  the buffer
         * @param t  the tag
         * @param h  the offset of the header
         * @param st the offset of the content
         * @param n  the content length
         * @param en the end offset of the content
         */
        private Der(byte[] b,int t,int h,int st,int n,int en){this.b=b;this.tag=t;this.head=h;this.start=st;this.len=n;this.p=st;this.end=en;}
        /**
         * Reads the next element and checks its tag.
         * @param t the expected tag
         * @return the element
         * @throws IOException when the DER is invalid/the tag differs
         */
        Der child(int t)throws IOException{Der d=any();if(d.tag!=t)throw new IOException("unexpected DER tag");return d;}
        /**
         * Reads the next element.
         * @return the element
         * @throws IOException when the DER is short/invalid/not minimal
         */
        Der any()throws IOException{
            if(end-p<2)throw new IOException("short DER header");
            int h=p,t=b[p++]&255;
            if((t&31)==31)throw new IOException("high-tag-number DER is unsupported");
            int q=b[p++]&255,n=q;
            if((q&128)!=0){
                int z=q&127;
                if(z==0||z>4||z>end-p)throw new IOException("invalid DER length");
                if(z>1&&b[p]==0)throw new IOException("nonminimal DER length");
                long size=0;
                for(int x=0;x<z;x++)size=size<<8|(b[p++]&255L);
                if(size<128||size>Integer.MAX_VALUE)throw new IOException("nonminimal or oversized DER length");
                n=(int)size;
            }
            if(n>end-p)throw new IOException("short DER value");
            Der d=new Der(b,t,h,p,n,p+n);p+=n;return d;
        }
        /**
         * Gets the content bytes.
         * @return the content
         */
        byte[] val(){return Arrays.copyOfRange(b,start,end);}
        /**
         * Gets the header and content bytes.
         * @return the encoded element
         */
        byte[] raw(){return tag<0?b.clone():Arrays.copyOfRange(b,head,end);}
        /**
         * Gets the content as an integer.
         * @return the integer
         */
        java.math.BigInteger big(){return new java.math.BigInteger(val());}
        /**
         * Checks whether the reader reached the end.
         * @return true when no bytes remain
         */
        boolean end(){return p==end;}
    }
}
