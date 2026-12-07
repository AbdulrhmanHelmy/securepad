package com.securepad;

import com.securepad.settings.Settings;
import java.util.UUID;
import java.util.prefs.Preferences;
import javafx.scene.input.KeyCombination;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @Test
    void choicesSurviveNewSettingsInstance() throws Exception {
        Preferences preferences = Preferences.userRoot().node("com/securepad/test-" + UUID.randomUUID());
        try {
            Settings settings = new Settings(preferences);
            settings.save("Dark", 22, false, 15, true, false, true, false);
            settings.shortcuts("Ctrl+P", "Ctrl+Shift+F", "Ctrl+K");
            Settings restored = new Settings(Preferences.userRoot().node(preferences.absolutePath()));
            assertEquals("Dark", restored.theme());
            assertEquals(22, restored.font());
            assertFalse(restored.wrap());
            assertEquals(15, restored.idle());
            assertTrue(restored.minimize());
            assertFalse(restored.autosave());
            assertTrue(restored.clipboard());
            assertFalse(restored.session());
            assertEquals(KeyCombination.valueOf("Ctrl+P"), restored.shortcut("Open", "Ctrl+O"));
        } finally {
            preferences.removeNode();
            preferences.flush();
        }
    }

    @Test
    void historyIsOptInAndCanBeCleared() throws Exception {
        Preferences preferences = Preferences.userRoot().node("com/securepad/test-" + UUID.randomUUID());
        try {
            Settings settings = new Settings(preferences);
            var first = java.nio.file.Path.of("first.spad");
            var second = java.nio.file.Path.of("second.spad");
            settings.remember(first);
            assertTrue(settings.recent().isEmpty());
            settings.history(true);
            settings.remember(first);
            settings.remember(second);
            settings.remember(first);
            assertEquals(java.util.List.of(first, second), settings.recent());
            settings.clearHistory();
            assertTrue(settings.recent().isEmpty());
            settings.remember(second);
            settings.history(false);
            settings.history(true);
            assertTrue(settings.recent().isEmpty());
        } finally {
            preferences.removeNode();
            preferences.flush();
        }
    }
}
