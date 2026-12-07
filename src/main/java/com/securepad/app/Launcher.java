package com.securepad.app;

import javafx.application.Application;

public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) {
        Application.launch(SecurePad.class, args);
    }
}
