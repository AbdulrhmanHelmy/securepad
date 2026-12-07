package com.securepad.settings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javafx.scene.input.KeyCombination;

public final class Settings {
    private final Preferences preferences;

    public Settings(Preferences preferences) {
        this.preferences = preferences;
    }

    public String theme() { return preferences.get("theme", "System"); }
    public int font() { return Math.clamp(preferences.getInt("font", 17), 10, 44); }
    public boolean wrap() { return preferences.getBoolean("wrap", true); }
    public int idle() { return Math.clamp(preferences.getInt("idle", 10), 0, 120); }
    public boolean minimize() { return preferences.getBoolean("minimize", false); }
    public boolean autosave() { return preferences.getBoolean("autosave", true); }
    public boolean clipboard() { return preferences.getBoolean("clipboard", false); }
    public boolean history() { return preferences.getBoolean("history", false); }
    public boolean session() { return preferences.getBoolean("session", true); }

    public void save(String theme, int font, boolean wrap, int idle, boolean minimize,
                     boolean autosave, boolean clipboard, boolean session) throws BackingStoreException {
        preferences.put("theme", theme);
        preferences.putInt("font", font);
        preferences.putBoolean("wrap", wrap);
        preferences.putInt("idle", idle);
        preferences.putBoolean("minimize", minimize);
        preferences.putBoolean("autosave", autosave);
        preferences.putBoolean("clipboard", clipboard);
        preferences.putBoolean("session", session);
        preferences.flush();
    }

    public void history(boolean enabled) throws BackingStoreException {
        preferences.putBoolean("history", enabled);
        if (!enabled) {
            clearHistory();
        } else {
            preferences.flush();
        }
    }

    public List<Path> recent() {
        List<Path> paths = new ArrayList<>();
        if (history()) {
            for (int index = 0; index < 8; index++) {
                String value = preferences.get("recent-" + index, null);
                if (value != null) {
                    paths.add(Path.of(value));
                }
            }
        }
        return paths;
    }

    public void remember(Path path) throws BackingStoreException {
        if (!history() || path.toString().length() > Preferences.MAX_VALUE_LENGTH) {
            return;
        }
        List<Path> paths = recent();
        paths.remove(path);
        paths.addFirst(path);
        for (int index = 0; index < Math.min(8, paths.size()); index++) {
            preferences.put("recent-" + index, paths.get(index).toString());
        }
        preferences.flush();
    }

    public void clearHistory() throws BackingStoreException {
        for (int index = 0; index < 8; index++) {
            preferences.remove("recent-" + index);
        }
        preferences.flush();
    }

    public KeyCombination shortcut(String action, String fallback) {
        return KeyCombination.valueOf(preferences.get("key-" + action, fallback));
    }

    public void shortcuts(String open, String find, String save) throws BackingStoreException {
        preferences.put("key-Open", open);
        preferences.put("key-Find", find);
        preferences.put("key-Save", save);
        preferences.flush();
    }
}
