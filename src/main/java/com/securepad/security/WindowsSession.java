package com.securepad.security;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

public final class WindowsSession {
    private interface Wts extends Library, StdCallLibrary {
        boolean WTSQuerySessionInformationW(Pointer server, int sessionId, int informationClass,
                                            PointerByReference buffer, IntByReference length);
        void WTSFreeMemory(Pointer buffer);
    }

    private final Wts wts = Platform.isWindows() ? Native.load("Wtsapi32", Wts.class, W32APIOptions.DEFAULT_OPTIONS) : null;

    public boolean supported() {
        return wts != null;
    }

    public boolean locked() {
        if (!supported()) {
            return false;
        }
        var buffer = new PointerByReference();
        var length = new IntByReference();
        if (!wts.WTSQuerySessionInformationW(null, -1, 25, buffer, length)) {
            return false;
        }
        Pointer data = buffer.getValue();
        try {
            return length.getValue() >= 20 && data.getInt(0) == 1 && data.getInt(16) == 0;
        } finally {
            wts.WTSFreeMemory(data);
        }
    }
}
