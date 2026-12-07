package com.securepad.storage;

import com.securepad.crypto.EncryptedFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.util.Arrays;

public final class Documents {
    private Documents() {}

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

    public static void exportText(Path path, String text) throws IOException {
        byte[] bytes = encode(text);
        try {
            Files.write(path, bytes);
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
        Path target = path.toAbsolutePath();
        Path temporary = Files.createTempFile(target.getParent(), ".securepad-", ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
