package com.spotify.native_crypto;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// The core calls these by name for device-identity crypto on phones. Raw 32-byte keys are wrapped in fixed
// PKCS8/X509 prefixes so the platform JCA providers can parse them, exactly as Spotify's own class does.
public final class NativeCryptoProvider {
    private static final byte[] ED25519_PKCS8_PREFIX = {48, 46, 2, 1, 0, 48, 5, 6, 3, 43, 101, 112, 4, 34, 4, 32};
    private static final byte[] ED25519_X509_PREFIX = {48, 42, 48, 5, 6, 3, 43, 101, 112, 3, 33, 0};
    private static final byte[] X25519_PKCS8_PREFIX = {48, 46, 2, 1, 0, 48, 5, 6, 3, 43, 101, 110, 4, 34, 4, 32};
    private static final byte[] X25519_X509_PREFIX = {48, 42, 48, 5, 6, 3, 43, 101, 110, 3, 33, 0};

    /** Returns null when the platform lacks one of the algorithms, which is what Spotify passes then. */
    public static NativeCryptoProvider createIfSupported() {
        try {
            Cipher.getInstance("ChaCha20-Poly1305");
            KeyPairGenerator.getInstance("Ed25519");
            KeyFactory.getInstance("Ed25519");
            Signature.getInstance("Ed25519");
            KeyPairGenerator.getInstance("X25519");
            KeyFactory.getInstance("X25519");
            KeyAgreement.getInstance("X25519");
            Mac.getInstance("HmacSHA512");
            MessageDigest.getInstance("SHA-512");
            return new NativeCryptoProvider();
        } catch (GeneralSecurityException unsupported) {
            return null;
        }
    }

    public byte[] chachaDecrypt(byte[] key, byte[] nonce, byte[] ciphertext, byte[] aad) throws GeneralSecurityException {
        return chacha(Cipher.DECRYPT_MODE, key, nonce, ciphertext, aad);
    }

    public byte[] chachaEncrypt(byte[] key, byte[] nonce, byte[] plaintext, byte[] aad) throws GeneralSecurityException {
        return chacha(Cipher.ENCRYPT_MODE, key, nonce, plaintext, aad);
    }

    public byte[][] ed25519GenerateKeypair() throws GeneralSecurityException {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        return new byte[][]{last32(pair.getPrivate().getEncoded()), last32(pair.getPublic().getEncoded())};
    }

    public byte[] ed25519PublicKeyFromSeed(byte[] seed) throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
        generator.initialize(255, new SeedRandom(seed));
        return last32(generator.generateKeyPair().getPublic().getEncoded());
    }

    public byte[] ed25519Sign(byte[] seed, byte[] data) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(concat(ED25519_PKCS8_PREFIX, seed))));
        signature.update(data);
        return signature.sign();
    }

    public boolean ed25519Verify(byte[] pubkey, byte[] data, byte[] sig) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("Ed25519");
        signature.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(concat(ED25519_X509_PREFIX, pubkey))));
        signature.update(data);
        return signature.verify(sig);
    }

    public byte[] hkdfSha512(byte[] salt, byte[] info, byte[] ikm, int length) throws GeneralSecurityException {
        if (length > 16320) return null;
        byte[] prk = hmacSha512(salt.length == 0 ? new byte[64] : salt, ikm);
        byte[] out = new byte[length];
        byte[] block = new byte[0];
        for (int counter = 1, offset = 0; offset < length; counter++) {
            block = hmacSha512(prk, concat(concat(block, info), new byte[]{(byte) counter}));
            int n = Math.min(64, length - offset);
            System.arraycopy(block, 0, out, offset, n);
            offset += n;
        }
        return out;
    }

    public byte[] sha512(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-512").digest(data);
    }

    public byte[] sha512Incremental(byte[][] fragments) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        for (byte[] fragment : fragments) digest.update(fragment);
        return digest.digest();
    }

    public byte[][] x25519GenerateKeypair() throws GeneralSecurityException {
        KeyPair pair = KeyPairGenerator.getInstance("X25519").generateKeyPair();
        return new byte[][]{last32(pair.getPrivate().getEncoded()), last32(pair.getPublic().getEncoded())};
    }

    public byte[] x25519SharedSecret(byte[] ourPrivate, byte[] peerPublic) throws GeneralSecurityException {
        KeyFactory factory = KeyFactory.getInstance("X25519");
        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(factory.generatePrivate(new PKCS8EncodedKeySpec(concat(X25519_PKCS8_PREFIX, ourPrivate))));
        agreement.doPhase(factory.generatePublic(new X509EncodedKeySpec(concat(X25519_X509_PREFIX, peerPublic))), true);
        return agreement.generateSecret();
    }

    private static byte[] chacha(int mode, byte[] key, byte[] nonce, byte[] input, byte[] aad) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
        cipher.init(mode, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce));
        cipher.updateAAD(aad);
        return cipher.doFinal(input);
    }

    private static byte[] hmacSha512(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(key, "HmacSHA512"));
        return mac.doFinal(data);
    }

    private static byte[] last32(byte[] encoded) {
        return encoded.length < 32 ? null : Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    // Feeds the given seed to the Ed25519 generator so the derived key pair is deterministic.
    private static final class SeedRandom extends SecureRandom {
        private final byte[] seed;
        private int used;

        SeedRandom(byte[] seed) { this.seed = seed; }

        @Override
        public void nextBytes(byte[] bytes) {
            if (used + bytes.length > seed.length) throw new IllegalStateException("Ed25519 generator wanted more seed bytes");
            System.arraycopy(seed, used, bytes, 0, bytes.length);
            used += bytes.length;
        }
    }
}
