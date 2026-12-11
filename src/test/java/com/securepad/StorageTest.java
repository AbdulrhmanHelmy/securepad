package com.securepad;

import com.securepad.crypto.EncryptedFormat;
import com.securepad.storage.Documents;
import com.securepad.storage.Recovery;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.crypto.AEADBadTagException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StorageTest {
    @TempDir
    Path directory;

    @Test
    void repeatedSavesReplaceEncryptedContentsAndLeaveNoTempFile() throws Exception {
        Path file = directory.resolve("writing.spad");
        char[] password = "original test passphrase".toCharArray();
        try (var key = EncryptedFormat.createKey(password)) {
            Documents.save(file, "private message version 1", key);
            byte[] first = Files.readAllBytes(file);
            Documents.save(file, "private message version 2", key);
            assertFalse(Arrays.equals(first, Files.readAllBytes(file)));
        }
        var opened = Documents.open(file, password);
        try (var key = opened.key()) {
            assertEquals("private message version 2", Documents.decode(opened.plaintext()));
        }
        try (var files = Files.list(directory)) {
            assertEquals(List.of(file), files.toList());
        }
        assertEncrypted(file, "private message");
    }

    @Test
    void failedReplacementPreservesTargetAndCleansTemporaryFile() throws Exception {
        Path target = Files.createDirectory(directory.resolve("occupied.spad"));
        Path marker = Files.createFile(target.resolve("marker"));
        try (var key = EncryptedFormat.createKey("test passphrase".toCharArray())) {
            assertThrows(IOException.class, () -> Documents.save(target, "test content", key));
        }
        assertTrue(Files.exists(marker));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(target), files.toList());
        }
    }

    @Test
    void passwordRotationUsesFreshSaltAndRejectsOldPassword() throws Exception {
        Path file = directory.resolve("rotation.spad");
        char[] oldPassword = "old example password".toCharArray();
        char[] newPassword = "new example password".toCharArray();
        try (var oldKey = EncryptedFormat.createKey(oldPassword);
             var newKey = EncryptedFormat.createKey(newPassword)) {
            Documents.save(file, "sensitive test text", oldKey);
            byte[] first = Files.readAllBytes(file);
            Documents.save(file, "sensitive test text", newKey);
            assertFalse(Arrays.equals(Arrays.copyOfRange(first, 11, 27),
                    Arrays.copyOfRange(Files.readAllBytes(file), 11, 27)));
        }
        assertThrows(AEADBadTagException.class, () -> Documents.open(file, oldPassword));
        var opened = Documents.open(file, newPassword);
        try (var key = opened.key()) {
            assertEquals("sensitive test text", Documents.decode(opened.plaintext()));
        }
    }

    @Test
    void encryptedRecoveryCanBeDiscoveredAndOpenedAfterKeyRelease() throws Exception {
        Recovery recovery = new Recovery(directory.resolve("recovery"));
        Path path = recovery.allocate();
        char[] password = "checkpoint password".toCharArray();
        try (var key = EncryptedFormat.createKey(password)) {
            Documents.save(path, "initial draft", key);
            Documents.save(path, "latest unsaved draft العربية", key);
        }
        Files.writeString(path.resolveSibling("unrelated.spad"), "outside recovery namespace");
        assertEquals(List.of(path), new Recovery(path.getParent()).list());
        assertEncrypted(path, "latest unsaved draft");
        var opened = Documents.open(path, password);
        try (var key = opened.key()) {
            assertEquals("latest unsaved draft العربية", Documents.decode(opened.plaintext()));
        }
    }

    @Test
    void explicitExportAndImportUseUtf8() throws Exception {
        Path text = directory.resolve("export.txt");
        String original = "one\nالعربية";
        Documents.exportText(text, original);
        assertEquals(original, Files.readString(text));
        assertEquals(original, Documents.importText(text));
    }

    @Test
    void checkedSaveRejectsExternalReplacementWithoutChangingTheTarget() throws Exception {
        Path file = directory.resolve("writing.spad");
        try (var key = EncryptedFormat.createKey("version check test".toCharArray())) {
            var base = Documents.saveChecked(file, "initial", key, null);
            assertEquals(base, Documents.version(file));
            Documents.save(file, "external edit", key);
            var external = Documents.version(file);
            assertNotEquals(base, external);
            assertThrows(IOException.class, () -> Documents.saveChecked(file, "local edits", key, base));
            assertEquals(external, Documents.version(file));
            Files.delete(file);
            assertThrows(IOException.class, () -> Documents.saveChecked(file, "local edits", key, base));
            assertFalse(Files.exists(file));
        }
        try (var files = Files.list(directory)) {
            assertEquals(0, files.count());
        }
    }

    private static void assertEncrypted(Path path, String marker) throws IOException {
        String bytes = new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains(marker));
    }
}
