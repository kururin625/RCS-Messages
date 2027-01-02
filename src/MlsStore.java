// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores encrypted MLS KeyPackages and their private material by line. */
final class MlsStore {
    private static final String ALIAS = "mls-package-store-v1";
    private static final byte[] AAD = Mls.u("MlsStore-v2");

    /**
     * Creates an ordinary and a last-resort package, then commits both records.
     *
     * @param cx app context for no-backup storage / the AndroidKeyStore key
     * @param line the account line, not empty
     * @param chain the leaf-first X.509 certificate chain
     * @param signer the private key for the leaf certificate
     * @return two MLSMessage-wrapped KeyPackages, ordinary first
     * @throws IOException when the store write fails
     * @throws GeneralSecurityException when package creation / encryption fails
     */
    static synchronized byte[][] batch(Context cx, String line, byte[][] chain, PrivateKey signer)
            throws IOException, GeneralSecurityException {
        return batch(cx.getNoBackupFilesDir(), key(), line, chain, signer);
    }

    /**
     * Loads private material by line and KeyPackageRef.
     *
     * @param cx app context for no-backup storage / the AndroidKeyStore key
     * @param line the account line, not empty
     * @param ref the KeyPackageRef bytes
     * @return the checked KeyPackage with init and encryption private scalars
     * @throws IOException when stored bytes don't parse
     * @throws GeneralSecurityException when decryption / package checks fail
     */
    static synchronized Mls.Kp load(Context cx, String line, byte[] ref)
            throws IOException, GeneralSecurityException {
        return load(cx.getNoBackupFilesDir(), key(), line, ref);
    }

    /**
     * Messages (fork): deletes a one-time package once a join used it, so its keys can't open that invite again. The
     * last-resort package stays.
     * @param cx   app context for no-backup storage / the AndroidKeyStore key
     * @param line the account line, not empty
     * @param ref  the KeyPackageRef bytes
     * @throws IOException when the store can't be read / written
     * @throws GeneralSecurityException when decryption / encryption fails
     */
    static synchronized void used(Context cx, String line, byte[] ref) throws IOException, GeneralSecurityException {
        used(cx.getNoBackupFilesDir(), key(), line, ref);
    }

    static synchronized void used(File dir, SecretKey key, String line, byte[] ref) throws IOException, GeneralSecurityException {
        Path file = path(dir, line);
        List<Mls.Kp> rows = read(file, key, line), left = new ArrayList<>();
        for (Mls.Kp k : rows) if (k.last || !Arrays.equals(Mls.kpr(k.raw), ref)) left.add(k);
        if (left.size() == rows.size()) return;
        write(file, key, line, left);
        RcsClient.p("mls: a used one-time KeyPackage was deleted, " + left.size() + " left");
    }

    /**
     * Creates and commits two fresh package records with the supplied AES key.
     *
     * @param dir the per-line store directory
     * @param key the AES key for GCM encryption
     * @param line the account line, not empty
     * @param chain the leaf-first X.509 certificate chain
     * @param signer the private key for the leaf certificate
     * @return two MLSMessage-wrapped KeyPackages, ordinary first
     * @throws IOException when the atomic file commit fails
     * @throws GeneralSecurityException when package creation / encryption fails
     */
    static synchronized byte[][] batch(File dir, SecretKey key, String line, byte[][] chain, PrivateKey signer)
            throws IOException, GeneralSecurityException {
        Files.createDirectories(dir.toPath());
        Path file = path(dir, line);
        List<Mls.Kp> rows = read(file, key, line);
        Mls.Kp a = Mls.ckp(chain, signer, false);
        Mls.Kp b = Mls.ckp(chain, signer, true);
        a.last = false;
        b.last = true;
        check(a);
        check(b);
        if (Arrays.equals(Mls.kpr(a.raw), Mls.kpr(b.raw))) {
            throw new GeneralSecurityException("MLS generated duplicate package references");
        }
        rows.add(a);
        rows.add(b);
        byte[][] out = {wrap(a.raw), wrap(b.raw)};
        write(file, key, line, rows);
        return out;
    }

    /**
     * Loads an unexpired record without adding secrets to Mls.KS.
     *
     * @param dir the per-line store directory
     * @param key the AES key for GCM decryption
     * @param line the account line, not empty
     * @param ref the KeyPackageRef bytes
     * @return the checked KeyPackage with its saved role and private scalars
     * @throws IOException when stored bytes don't parse
     * @throws GeneralSecurityException when decryption / package checks fail
     */
    static synchronized Mls.Kp load(File dir, SecretKey key, String line, byte[] ref)
            throws IOException, GeneralSecurityException {
        for (Mls.Kp k : read(path(dir, line), key, line)) {
            if (Arrays.equals(Mls.kpr(k.raw), ref)) return k;
        }
        throw new IllegalStateException("MLS package reference is not stored for this line");
    }

    /**
     * Encrypts bytes with AES-GCM, binding the line as associated data.
     *
     * @param plain the bytes to encrypt
     * @param key the JCA AES key
     * @param line the account line, not empty
     * @return the nonce followed by the ciphertext and tag
     * @throws GeneralSecurityException when AES-GCM / line hashing fails
     */
    static byte[] pack(byte[] plain, java.security.Key key, String line) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key);
        c.updateAAD(aad(line));
        return Mls.cat(c.getIV(), c.doFinal(plain));
    }

    /**
     * Decrypts bytes and checks the GCM tag and the line binding.
     *
     * @param enc the nonce followed by the ciphertext and tag
     * @param key the JCA AES key
     * @param line the account line, not empty
     * @return the decrypted bytes
     * @throws IOException when the encrypted value is too short
     * @throws GeneralSecurityException when the tag / line binding fails
     */
    static byte[] unpack(byte[] enc, java.security.Key key, String line)
            throws GeneralSecurityException, IOException {
        if (enc.length < 28) throw new IOException("encrypted MLS store ended early");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Arrays.copyOf(enc, 12)));
        c.updateAAD(aad(line));
        return c.doFinal(enc, 12, enc.length - 12);
    }

    /**
     * Reads the unexpired records and checks each package.
     *
     * @param file the path for the line
     * @param key the AES key for decryption
     * @param line the account line
     * @return the checked unexpired package records
     * @throws IOException when the file format fails
     * @throws GeneralSecurityException when decryption / package checks fail
     */
    private static List<Mls.Kp> read(Path file, SecretKey key, String line)
            throws IOException, GeneralSecurityException {
        List<Mls.Kp> rows = new ArrayList<>();
        byte[] enc;
        try {
            enc = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return rows;
        }
        Mls.Rd r = new Mls.Rd(unpack(enc, key, line));
        if (r.u16() != 2) throw new IOException("unsupported MLS store version");
        long count = r.u32();
        for (long n = 0; n < count; n++) {
            Mls.Kp k = new Mls.Kp();
            int role = r.u8();
            if (role > 1) throw new IOException("stored MLS package role is invalid");
            k.last = role == 1;
            k.raw = r.v();
            k.isk = r.v();
            k.esk = r.v();
            Mls.Kp p = Mls.pkp(k.raw);
            if (Long.compareUnsigned(System.currentTimeMillis() / 1000, p.ln.na) <= 0) {
                check(k);
                rows.add(k);
            }
        }
        r.fin("MLS store");
        return rows;
    }

    /**
     * Checks the package signatures, lifetime, and both saved private scalars.
     *
     * @param k the package and private material to check
     * @throws IOException when the KeyPackage bytes don't parse
     * @throws GeneralSecurityException when a signature / key association fails
     */
    private static void check(Mls.Kp k) throws IOException, GeneralSecurityException {
        Mls.Kp p = Mls.pkp(k.raw);
        Mls.vkp(p);
        if (k.isk == null || k.esk == null || k.isk.length != 32 || k.esk.length != 32
                || !Arrays.equals(Mls.xpk(k.isk), p.ik)
                || !Arrays.equals(Mls.xpk(k.esk), p.ln.ek)) {
            throw new GeneralSecurityException("stored MLS private material does not match its package");
        }
        k.ik = p.ik;
        k.ln = p.ln;
        k.ext = p.ext;
        k.sg = p.sg;
    }

    /**
     * Maps a nonempty line to its hashed file name.
     *
     * @param dir the per-line store directory
     * @param line the account line
     * @return the line-specific file path
     * @throws GeneralSecurityException when SHA-256 is missing
     */
    private static Path path(File dir, String line) throws GeneralSecurityException {
        if (line.isEmpty()) throw new IllegalArgumentException("MLS line key is empty");
        return dir.toPath().resolve("mls-" + Mls.hx(Mls.sha(Mls.u(line))) + ".bin");
    }

    /**
     * Encodes raw KeyPackage bytes as an MLSMessage key_package.
     *
     * @param raw the serialized KeyPackage
     * @return the MLSMessage-wrapped package bytes
     */
    private static byte[] wrap(byte[] raw) {
        return new Mls.Wr().u16(1).u16(5).raw(raw).b();
    }

    /**
     * Encrypts all records and commits them with an atomic file replacement.
     *
     * @param file the line-specific store path
     * @param key the AES key for encryption
     * @param line the account line
     * @param rows the package records to commit together
     * @throws IOException when sync / move / directory sync / read-back fails
     * @throws GeneralSecurityException when encryption / line hashing fails
     */
    private static void write(Path file, SecretKey key, String line, List<Mls.Kp> rows)
            throws IOException, GeneralSecurityException {
        Mls.Wr w = new Mls.Wr().u16(2).u32(rows.size());
        for (Mls.Kp k : rows) w.u8(k.last ? 1 : 0).v(k.raw).v(k.isk).v(k.esk);
        byte[] enc = pack(w.b(), key, line);
        Path dir = file.getParent();
        Path tmp = Files.createTempFile(dir, ".mls-", ".tmp");
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                ByteBuffer data = ByteBuffer.wrap(enc);
                while (data.hasRemaining()) ch.write(data);
                ch.force(true);
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            try (FileChannel ch = FileChannel.open(dir, StandardOpenOption.READ)) {
                ch.force(true);
            }
            if (!Arrays.equals(enc, Files.readAllBytes(file))) {
                throw new IOException("MLS store read-back differs after atomic write");
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Loads the AndroidKeyStore AES key / creates it on first use.
     *
     * @return the non-exported AES key
     * @throws IOException when the AndroidKeyStore can't load
     * @throws GeneralSecurityException when key access / creation fails
     */
    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        java.security.Key old = ks.getKey(ALIAS, null);
        if (old instanceof SecretKey) return (SecretKey) old;
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    /**
     * Binds encryption to the line and store format.
     *
     * @param line the account line, not empty
     * @return the AES-GCM additional authenticated data
     * @throws GeneralSecurityException when SHA-256 is missing
     */
    private static byte[] aad(String line) throws GeneralSecurityException {
        return Mls.cat(AAD, Mls.sha(Mls.u(line)));
    }
}
