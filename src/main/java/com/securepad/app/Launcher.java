package com.securepad.app;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import javafx.application.Application;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.JOptionPane;

public final class Launcher {
    private Launcher() {}

    static ActivationInbox activation;

    public static void main(String[] args) {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            Application.launch(SecurePad.class, args);
            return;
        }
        try (var inbox = new ActivationInbox(SecurePad.dataDirectory())) {
            args = windowsLauncherArguments(args);
            var paths = Arrays.stream(args).map(Path::of).map(Path::toAbsolutePath).map(Path::normalize).toList();
            if (inbox.claimOrForward(paths)) {
                activation = inbox;
                Application.launch(SecurePad.class, inbox.queued() ? new String[0] : args);
            }
        } catch (IOException failure) {
            failure.printStackTrace(System.err);
            JOptionPane.showMessageDialog(null, failure.getMessage(), "SecurePad could not start", JOptionPane.ERROR_MESSAGE);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            activation = null;
        }
    }

    private static String[] windowsLauncherArguments(String[] javaArguments) throws IOException {
        var kernel = WindowsCommandLine.KERNEL;
        var count = new IntByReference();
        Pointer argv = ShellCommandLine.SHELL.CommandLineToArgvW(kernel.GetCommandLineW(), count);
        if (argv == null || count.getValue() < 1) {
            throw new IOException("Windows could not read the SecurePad launcher command line.");
        }
        try {
            Path executable = Path.of(argv.getPointer(0).getWideString(0)).getFileName();
            if (!executable.toString().equalsIgnoreCase("SecurePad.exe")) {
                return javaArguments;
            }
            // jpackage can narrow arguments to the active ANSI code page before launching Java.
            // Read the original UTF-16 arguments from Windows for the packaged executable.
            String[] arguments = new String[count.getValue() - 1];
            for (int i = 0; i < arguments.length; i++) {
                arguments[i] = argv.getPointer((i + 1L) * Native.POINTER_SIZE).getWideString(0);
            }
            return arguments;
        } finally {
            kernel.LocalFree(argv);
        }
    }

    private interface WindowsCommandLine extends StdCallLibrary {
        WindowsCommandLine KERNEL = Native.load("Kernel32", WindowsCommandLine.class);
        Pointer GetCommandLineW();
        Pointer LocalFree(Pointer memory);
    }

    private interface ShellCommandLine extends StdCallLibrary {
        ShellCommandLine SHELL = Native.load("Shell32", ShellCommandLine.class);
        Pointer CommandLineToArgvW(Pointer commandLine, IntByReference count);
    }
}
