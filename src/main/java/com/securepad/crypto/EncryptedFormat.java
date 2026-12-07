package com.securepad.crypto;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class EncryptedFormat {
    public static final int MAX_TEXT_BYTES = 16 * 1024 * 1024;
    public static final int HEADER_BYTES = 39;
    public static final int TAG_BYTES = 16;
    public static final int MAX_FILE_BYTES = MAX_TEXT_BYTES + HEADER_BYTES + TAG_BYTES;
    private static final int MAGIC = 0x53504144;
    private static final int ITERATIONS = 600_000;
    private static final int MAX_ITERATIONS = 1_200_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private EncryptedFormat() {}

    public static final class Key implements AutoCloseable {
        private final byte[] salt;
        private final int iterations;
        private final byte[] bytes;
        private boolean closed;

        private Key(byte[] salt, int iterations, byte[] bytes) {
            this.salt = salt;
            this.iterations = iterations;
            this.bytes = bytes;
        }

        @Override
        public synchronized void close() {
            Arrays.fill(bytes, (byte) 0);
            closed = true;
        }
    }

    public record Opened(Key key, byte[] plaintext) {}

    private record Header(int iterations, byte[] salt, byte[] nonce) {}

    public static Key createKey(char[] password) throws GeneralSecurityException {
        return derive(password, randomBytes(16), ITERATIONS);
    }

    public static Opened open(byte[] encrypted, char[] password)
            throws IOException, GeneralSecurityException {
        Header header = parse(encrypted);
        Key key = derive(password, header.salt(), header.iterations());
        try {
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, key, header.nonce());
            cipher.updateAAD(encrypted, 0, HEADER_BYTES);
            return new Opened(key, cipher.doFinal(encrypted, HEADER_BYTES, encrypted.length - HEADER_BYTES));
        } catch (GeneralSecurityException | RuntimeException failure) {
            key.close();
            throw failure;
        }
    }

    public static byte[] seal(byte[] plaintext, Key key) throws IOException, GeneralSecurityException {
        if (plaintext.length > MAX_TEXT_BYTES) {
            throw new IOException("Documents are limited to 16 MiB of UTF-8 text.");
        }
        byte[] nonce = randomBytes(12);
        ByteBuffer output = ByteBuffer.allocate(HEADER_BYTES + plaintext.length + TAG_BYTES);
        output.putInt(MAGIC).put((byte) 1).put((byte) 1).put((byte) 1);
        output.putInt(key.iterations).put(key.salt).put(nonce);
        Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce);
        cipher.updateAAD(output.array(), 0, HEADER_BYTES);
        cipher.doFinal(ByteBuffer.wrap(plaintext), output);
        return output.array();
    }

    public static void validate(byte[] bytes) throws IOException {
        parse(bytes);
    }

    private static Header parse(byte[] bytes) throws IOException {
        if (bytes.length < HEADER_BYTES + TAG_BYTES || bytes.length > MAX_FILE_BYTES) {
            throw new IOException("Invalid encrypted document size.");
        }
        ByteBuffer input = ByteBuffer.wrap(bytes);
        if (input.getInt() != MAGIC) {
            throw new IOException("This file does not have a SecurePad signature.");
        }
        if (input.get() != 1 || input.get() != 1 || input.get() != 1) {
            throw new IOException("Unsupported SecurePad format or algorithm.");
        }
        int iterations = input.getInt();
        if (iterations < ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new IOException("Invalid password derivation cost.");
        }
        byte[] salt = new byte[16];
        byte[] nonce = new byte[12];
        input.get(salt).get(nonce);
        return new Header(iterations, salt, nonce);
    }

    private static Key derive(char[] password, byte[] salt, int iterations) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return new Key(salt, iterations, key);
        } finally {
            spec.clearPassword();
        }
    }

    private static Cipher cipher(int mode, Key key, byte[] nonce) throws GeneralSecurityException {
        synchronized (key) {
            if (key.closed) {
                throw new IllegalStateException("The document key is closed.");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key.bytes, "AES"), new GCMParameterSpec(128, nonce));
            return cipher;
        }
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
