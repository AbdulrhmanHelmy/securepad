package com.securepad;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

public final class IsolatedPreferencesFactory implements PreferencesFactory {
    private final Preferences user = new MemoryPreferences(null, "");
    private final Preferences system = new MemoryPreferences(null, "");

    @Override
    public Preferences userRoot() { return user; }

    @Override
    public Preferences systemRoot() { return system; }

    private static final class MemoryPreferences extends AbstractPreferences {
        private final Map<String, String> entries = new LinkedHashMap<>();
        private final Map<String, MemoryPreferences> children = new LinkedHashMap<>();

        private MemoryPreferences(MemoryPreferences parent, String name) {
            super(parent, name);
        }

        @Override
        protected void putSpi(String key, String value) { entries.put(key, value); }

        @Override
        protected String getSpi(String key) { return entries.get(key); }

        @Override
        protected void removeSpi(String key) { entries.remove(key); }

        @Override
        protected void removeNodeSpi() {
            if (parent() instanceof MemoryPreferences parent) {
                parent.children.remove(name());
            }
        }

        @Override
        protected String[] keysSpi() { return entries.keySet().toArray(String[]::new); }

        @Override
        protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }

        @Override
        protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, child -> new MemoryPreferences(this, child));
        }

        @Override
        protected void syncSpi() {}

        @Override
        protected void flushSpi() {}
    }
}
