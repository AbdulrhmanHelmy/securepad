package com.securepad;

import com.securepad.crypto.EncryptedFormat;
import com.securepad.storage.Documents;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import javax.crypto.AEADBadTagException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EncryptedFormatTest {
    private static char[] password() {
        return "a locally generated test password".toCharArray();
    }

    @Test
    void roundTripsUnicodeAndArabic() throws Exception {
        byte[] text = "العربية\nSecurePad — 日本語 👋".getBytes(StandardCharsets.UTF_8);
        try (var key = EncryptedFormat.createKey(password())) {
            var opened = EncryptedFormat.open(EncryptedFormat.seal(text, key), password());
            try (var openedKey = opened.key()) {
                assertArrayEquals(text, opened.plaintext());
            }
        }
    }

    @Test
    void emptyDocumentHasOnlyHeaderAndTag() throws Exception {
        try (var key = EncryptedFormat.createKey(password())) {
            byte[] encrypted = EncryptedFormat.seal(new byte[0], key);
            assertEquals(EncryptedFormat.HEADER_BYTES + EncryptedFormat.TAG_BYTES, encrypted.length);
            var opened = EncryptedFormat.open(encrypted, password());
            try (var openedKey = opened.key()) {
                assertEquals(0, opened.plaintext().length);
            }
        }
    }

    @Test
    void acceptsMaximumPayloadAndRejectsLargerPlaintext() throws Exception {
        byte[] large = new byte[EncryptedFormat.MAX_TEXT_BYTES];
        Arrays.fill(large, (byte) 'a');
        try (var key = EncryptedFormat.createKey(password())) {
            var opened = EncryptedFormat.open(EncryptedFormat.seal(large, key), password());
            try (var openedKey = opened.key()) {
                assertArrayEquals(large, opened.plaintext());
            }
            assertThrows(IOException.class, () -> EncryptedFormat.seal(new byte[large.length + 1], key));
        }
    }

    @Test
    void rejectsWrongPassword() throws Exception {
        try (var key = EncryptedFormat.createKey(password())) {
            byte[] encrypted = EncryptedFormat.seal(new byte[] {1}, key);
            assertThrows(AEADBadTagException.class, () -> EncryptedFormat.open(encrypted, "different".toCharArray()));
        }
    }

    @Test
    void detectsTamperedHeaderCiphertextAndTag() throws Exception {
        try (var key = EncryptedFormat.createKey(password())) {
            byte[] original = EncryptedFormat.seal(new byte[] {1, 2, 3}, key);
            for (int offset : new int[] {11, 27, 39, original.length - 1}) {
                byte[] changed = original.clone();
                changed[offset] ^= 1;
                assertThrows(AEADBadTagException.class, () -> EncryptedFormat.open(changed, password()));
            }
        }
    }

    @Test
    void rejectsTruncatedFiles() throws Exception {
        try (var key = EncryptedFormat.createKey(password())) {
            byte[] original = EncryptedFormat.seal(new byte[] {1, 2, 3}, key);
            assertThrows(IOException.class, () -> EncryptedFormat.open(Arrays.copyOf(original, 38), password()));
            assertThrows(AEADBadTagException.class,
                    () -> EncryptedFormat.open(Arrays.copyOf(original, original.length - 1), password()));
        }
    }

    @Test
    void rejectsUnsupportedHeadersAndExcessiveWorkFactors() throws Exception {
        try (var key = EncryptedFormat.createKey(password())) {
            byte[] original = EncryptedFormat.seal(new byte[0], key);
            for (int offset : new int[] {0, 4, 5, 6}) {
                byte[] changed = original.clone();
                changed[offset] = 99;
                assertThrows(IOException.class, () -> EncryptedFormat.open(changed, password()));
            }
            ByteBuffer.wrap(original).putInt(7, Integer.MAX_VALUE);
            assertThrows(IOException.class, () -> EncryptedFormat.open(original, password()));
            ByteBuffer.wrap(original).putInt(7, 1);
            assertThrows(IOException.class, () -> EncryptedFormat.open(original, password()));
            assertThrows(IOException.class, () -> EncryptedFormat.open(new byte[100], password()));
        }
    }

    @Test
    void generatesFreshNoncesOnRepeatedSaves() throws Exception {
        var nonces = new HashSet<String>();
        try (var key = EncryptedFormat.createKey(password())) {
            for (int index = 0; index < 1024; index++) {
                byte[] encrypted = EncryptedFormat.seal(new byte[] {1}, key);
                assertTrue(nonces.add(HexFormat.of().formatHex(encrypted, 27, 39)));
            }
        }
    }

    @Test
    void closedKeyCannotEncrypt() throws Exception {
        var key = EncryptedFormat.createKey(password());
        key.close();
        assertThrows(IllegalStateException.class, () -> EncryptedFormat.seal(new byte[0], key));
    }

    @Test
    void invalidUtf8IsClearedAndRejected() {
        byte[] bytes = {(byte) 0xc0, (byte) 0x80};
        assertThrows(IOException.class, () -> Documents.decode(bytes));
        assertArrayEquals(new byte[2], bytes);
    }
}
