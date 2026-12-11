package com.securepad.storage;

import com.securepad.crypto.EncryptedFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Arrays;

public final class Documents {
    private Documents() {}

    public record Version(String sha256) {}

    public static Version version(byte[] ciphertext) {
        try {
            return new Version(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ciphertext)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Version version(Path path) throws IOException {
        try {
            return version(readBounded(path, EncryptedFormat.MAX_FILE_BYTES));
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    public static void requireVersion(Path path, Version expected) throws IOException {
        if (!Objects.equals(expected, version(path))) {
            throw new IOException("The file changed outside SecurePad. Use Save As to keep your edits in a new file.");
        }
    }

    public static byte[] readEncrypted(Path path) throws IOException {
        byte[] bytes = readBounded(path, EncryptedFormat.MAX_FILE_BYTES);
        EncryptedFormat.validate(bytes);
        return bytes;
    }

    public static String importText(Path path) throws IOException {
        return decode(readBounded(path, EncryptedFormat.MAX_TEXT_BYTES));
    }

    public static EncryptedFormat.Opened open(Path path, char[] password) throws IOException, GeneralSecurityException {
        return EncryptedFormat.open(readEncrypted(path), password);
    }

    public static void save(Path path, String text, EncryptedFormat.Key key)
            throws IOException, GeneralSecurityException {
        byte[] bytes = encode(text);
        try {
            atomicWrite(path, EncryptedFormat.seal(bytes, key));
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public static Version saveChecked(Path path, String text, EncryptedFormat.Key key, Version expected)
            throws IOException, GeneralSecurityException {
        byte[] bytes = encode(text);
        try {
            byte[] ciphertext = EncryptedFormat.seal(bytes, key);
            Version written = version(ciphertext);
            atomicWrite(path, ciphertext, () -> requireVersion(path, expected), false, expected == null);
            return written;
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public static void exportText(Path path, String text) throws IOException {
        byte[] bytes = encode(text);
        try {
            atomicWrite(path, bytes, () -> {}, true);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public static String decode(byte[] bytes) throws IOException {
        CharBuffer decoded = null;
        try {
            decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            return decoded.toString();
        } finally {
            if (decoded != null && decoded.hasArray()) {
                Arrays.fill(decoded.array(), '\0');
            }
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static byte[] encode(String text) throws IOException {
        if (text.length() > EncryptedFormat.MAX_TEXT_BYTES) {
            throw new IOException("Documents are limited to 16 MiB of UTF-8 text.");
        }
        ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
        try {
            if (encoded.remaining() > EncryptedFormat.MAX_TEXT_BYTES) {
                throw new IOException("Documents are limited to 16 MiB of UTF-8 text.");
            }
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } finally {
            if (encoded.hasArray()) {
                Arrays.fill(encoded.array(), (byte) 0);
            }
        }
    }

    private static byte[] readBounded(Path path, int maximum) throws IOException {
        try (var input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(maximum + 1);
            if (bytes.length > maximum) {
                throw new IOException("This file exceeds SecurePad’s size limit.");
            }
            return bytes;
        }
    }

    private static void atomicWrite(Path path, byte[] bytes) throws IOException {
        atomicWrite(path, bytes, () -> {});
    }

    @FunctionalInterface
    private interface CommitCheck {
        void verify() throws IOException;
    }

    private static void atomicWrite(Path path, byte[] bytes, CommitCheck check) throws IOException {
        atomicWrite(path, bytes, check, false);
    }

    private static void atomicWrite(Path path, byte[] bytes, CommitCheck check, boolean privateFile) throws IOException {
        atomicWrite(path, bytes, check, privateFile, false);
    }

    private static void atomicWrite(Path path, byte[] bytes, CommitCheck check,
                                    boolean privateFile, boolean newTarget) throws IOException {
        Path target = path.toAbsolutePath();
        Path temporary = privateFile
                ? Files.createTempFile(target.getParent(), ".securepad-", ".tmp", PrivateFiles.permissions(false))
                : Files.createTempFile(target.getParent(), ".securepad-", ".tmp");
        try {
            if (privateFile && System.getProperty("os.name").startsWith("Windows")) {
                PrivateFiles.setPrivateWindowsOwner(temporary);
                PrivateFiles.requirePrivateWindowsAcl(temporary);
            }
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            check.verify();
            if (newTarget && System.getProperty("os.name").startsWith("Windows")) {
                // Windows' same-directory move without replacement fails if a competing file
                // appears after the check. ATOMIC_MOVE permits replacement on this provider.
                Files.move(temporary, target);
            } else {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
