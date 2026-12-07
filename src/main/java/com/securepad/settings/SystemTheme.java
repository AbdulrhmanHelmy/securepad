package com.securepad.settings;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

public final class SystemTheme {
    private interface Registry extends StdCallLibrary {
        int RegGetValueW(Pointer key, WString subKey, WString value, int flags, Pointer type,
                         IntByReference data, IntByReference size);
    }

    private final Registry registry = Platform.isWindows() ? Native.load("Advapi32", Registry.class) : null;

    public boolean light() {
        if (registry == null) {
            return false;
        }
        var value = new IntByReference();
        int result = registry.RegGetValueW(Pointer.createConstant((long) (int) 0x80000001),
                new WString("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize"),
                new WString("AppsUseLightTheme"), 0x10, null, value, new IntByReference(4));
        return result == 0 && value.getValue() != 0;
    }
}
