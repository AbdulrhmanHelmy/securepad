package com.securepad.app;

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
        var paths = Arrays.stream(args).map(Path::of).map(Path::toAbsolutePath).map(Path::normalize).toList();
        try (var inbox = new ActivationInbox(SecurePad.dataDirectory())) {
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
}
