package com.securepad.app;

import com.securepad.settings.Settings;
import com.securepad.storage.Documents;
import com.securepad.storage.Recovery;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.util.concurrent.atomic.AtomicReference;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.prefs.Preferences;
import javax.crypto.AEADBadTagException;
import javax.imageio.ImageIO;
import javafx.application.Platform;

import javafx.scene.Scene;
import javafx.scene.control.Button;


import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuBar;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.skin.TextAreaSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;

import javafx.stage.Stage;
import javafx.stage.Window;
import static org.junit.jupiter.api.Assertions.*;

public final class DesktopSmoke {
    private static final String ORIGINAL_PASSWORD = "example only test password";
    private static final String NEW_PASSWORD = "rotated example test password";
    private static final String SAMPLE = """
            Field notes

            A few things to keep close.

            • Keep one encrypted copy with the project archive.
            • Use a unique passphrase for every document.
            • Export a plain-text copy only when sharing is intentional.

            ملاحظات خاصة — تُحفظ محليًا

            SecurePad stores this document as authenticated ciphertext.
            """;

    private DesktopSmoke() {}

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args[0].equals("fixture")) {
            try (var key = com.securepad.crypto.EncryptedFormat.createKey(ORIGINAL_PASSWORD.toCharArray())) {
                Documents.save(Path.of(args[1]), SAMPLE, key);
            }
            return;
        }
        if (args[0].equals("activation-sender")) {
            Launcher.main(new String[] {
                System.getenv("SECUREPAD_TEST_SECOND_DOCUMENT"),
                System.getenv("SECUREPAD_TEST_ORIGINAL_DOCUMENT")
            });
            return;
        }
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path file = Path.of(args[1]).toAbsolutePath();
        String expectedMode = System.getProperty("securepad.desktop.expectedMode");
        String mode = args.length == 3 ? args[2] : "";
        if (!List.of("smoke", "reopen", "native").contains(mode) || !mode.equals(expectedMode)) {
            throw new IllegalArgumentException("Desktop test expected mode " + expectedMode
                    + " but received " + mode + " (" + args.length + " arguments)");
        }
        System.out.println("Active desktop test mode: " + mode);
        boolean reopen = mode.equals("reopen");

        var preferences = Preferences.userRoot().node("com/securepad/v1");
        var settings = new Settings(preferences);
        settings.save("Dark", 17, true, 0, false, false, false, false);
        Thread launcher = new Thread(() -> {
            if (reopen) {
                Launcher.main(new String[] {file.toString()});
            } else {
                Platform.startup(() -> new SecurePad((chooser, owner) -> file.toFile(),
                        (chooser, owner) -> List.of(file.toFile())).start(new Stage()));
            }
        }, "desktop-test-launcher");
        launcher.setDaemon(true);
        launcher.start();

        try {
            await(() -> {
                try {
                    return fx(() -> mainStage() != null);
                } catch (IllegalStateException starting) {
                    return false;
                } catch (Exception failure) {
                    throw new AssertionError("Could not launch SecurePad", failure);
                }
            }, "main application window");
            if (reopen) {
                await(DesktopSmoke::hasDialog, "startup file unlock prompt");
                enterPassword(NEW_PASSWORD);
                await(() -> safeFx(() -> editor() != null && editor().getText().endsWith("Revised and saved.")),
                        "opening the saved document after restarting SecurePad");
                if (System.getProperty("os.name").startsWith("Windows")) {
                    testForwardedActivation(file);
                }
                closeApplication(launcher);
                System.out.println("Restart smoke passed with the rotated password.");
                return;
            }
            capture(fx(() -> mainStage().getScene()), output.resolve("welcome-dark.png"));
            button("New encrypted document");
            await(DesktopSmoke::hasDialog, "new password dialog");
            capture(fx(() -> dialog().getScene()), output.resolve("password-dialog.png"));
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> safeFx(() -> editor() != null), "new text editor");
            if (mode.equals("native")) {
                testNativeNavigation();
            }
            testUnicodeEdits();
            fx(() -> { editor().setText(SAMPLE); return null; });

            menu("File", "Save");

            await(() -> Files.exists(file) && ready(), "first encrypted save");
            assertText(file, ORIGINAL_PASSWORD, SAMPLE);
            fx(() -> {
                fireMenu("File", "Save");
                assertFalse(editor().isDisabled());
                editor().appendText("Edit during save");
                return null;
            });
            await(DesktopSmoke::ready, "save of earlier revision completed");
            assertText(file, ORIGINAL_PASSWORD, SAMPLE);
            assertTrue(fx(() -> editor().getText().endsWith("Edit during save")));
            assertTrue(fx(() -> mainStage().getScene().lookup(".status-state").toString().contains("Unsaved edits")));
            fx(() -> { editor().setText(SAMPLE); return null; });
            menu("File", "Save");
            await(() -> safeFx(() -> mainStage().getScene().lookup(".status-state").toString().contains("Saved encrypted")), "save of current revision");
            await(() -> safeFx(() -> mainStage().getTitle().contains("Field notes")), "saved document title");
            capture(fx(() -> mainStage().getScene()), output.resolve("editor-dark.png"));

            menu("File", "Close tab");
            await(() -> tabs() == 0, "close saved document");
            menu("File", "Open…");

            await(DesktopSmoke::hasDialog, "unlock prompt");
            enterPassword("incorrect password");
            await(() -> safeFx(() -> dialog() != null && dialogButtons(dialog()).contains("Try again")),
                    "incorrect password feedback");
            dialogButton("Try again");
            await(() -> safeFx(() -> dialog() != null && dialogButtons(dialog()).contains("Unlock")), "retry prompt");
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> safeFx(() -> editor() != null && SAMPLE.equals(editor().getText())), "correct password");

            menu("Security", "Lock document");
            await(() -> safeFx(() -> editor() == null), "locked editor removed");
            assertFalse(fx(() -> ((TabPane) mainStage().getScene().lookup(".tab-pane"))
                    .getSelectionModel().getSelectedItem().getText().contains("•")), "Lock should keep a saved tab clean");
            button("Unlock document");
            await(DesktopSmoke::hasDialog, "locked tab password prompt");
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> safeFx(() -> editor() != null), "unlocked tab");

            String edited = SAMPLE + "\nRevised and saved.";
            fx(() -> { editor().appendText("\nRevised and saved."); return null; });
            menu("File", "Save");
            await(() -> ready() && safeFx(() -> mainStage().getScene().lookup(".status-state").toString()
                    .contains("Saved encrypted")), "second encrypted save");
            assertText(file, ORIGINAL_PASSWORD, edited);

            menu("Security", "Change password…");
            await(DesktopSmoke::hasDialog, "password change prompt");
            enterPassword(NEW_PASSWORD);
            await(DesktopSmoke::ready, "password rotated");
            assertThrows(AEADBadTagException.class, () -> Documents.open(file, ORIGINAL_PASSWORD.toCharArray()));
            assertText(file, NEW_PASSWORD, edited);

            menu("Tools", "Settings…");
            await(DesktopSmoke::hasDialog, "settings dialog");
            fx(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<String> theme = (ComboBox<String>) dialog().lookup(".combo-box");
                theme.setValue("Light");
                return null;
            });
            dialogButton("Apply settings");
            await(() -> safeFx(() -> mainStage().getScene().getRoot().getStyleClass().contains("light")), "light theme");
            capture(fx(() -> mainStage().getScene()), output.resolve("editor-light.png"));

            button("New");
            await(DesktopSmoke::hasDialog, "second tab password prompt");
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> tabs() == 2 && ready(), "multiple tabs");
            fx(() -> { editor().fireEvent(nextTabKey()); return null; });
            assertTrue(fx(() -> editor().getText().endsWith("Revised and saved.")));
            fx(() -> { editor().fireEvent(nextTabKey()); return null; });
            assertTrue(fx(() -> editor().getText().isEmpty()));
            testPeriodicRecovery(preferences);
            menu("Security", "Lock document");
            await(() -> safeFx(() -> editor() == null) && ready(), "unsaved document checkpoint and lock");
            button("Unlock document");
            await(DesktopSmoke::hasDialog, "checkpoint password prompt");
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> safeFx(() -> editor() != null && editor().getText().equals("Unsaved test text with a later edit")),
                    "unsaved text recovered after unlock");
            menu("File", "Close tab");
            await(DesktopSmoke::hasDialog, "unsaved close confirmation");
            dialogButton("Discard");
            await(() -> tabs() == 1, "discard unsaved tab");
            closeApplication(launcher);
            System.out.println("Desktop smoke passed and captured four application screenshots.");
        } finally {
            Platform.exit();
        }
    }

    private static void testPeriodicRecovery(Preferences preferences) throws Exception {
        String initial = "Unsaved test text";
        String suffix = " with a later edit";
        var editableDuringRecovery = new AtomicReference<Boolean>();
        Recovery recovery = new Recovery(Path.of(System.getenv("LOCALAPPDATA"), "SecurePad", "recovery"));
        fx(() -> {
            TextArea area = editor();
            area.setText(initial);
            var activity = mainStage().getScene().lookup(".progress-indicator").getParent();
            activity.visibleProperty().addListener((observable, before, showing) -> {
                if (showing && editableDuringRecovery.compareAndSet(null, !area.isDisabled())) {
                    area.appendText(suffix);
                }
            });
            preferences.putBoolean("autosave", true);
            return null;
        });
        await(() -> editableDuringRecovery.get() != null && ready(), "first periodic checkpoint", 24);
        assertEquals(Boolean.TRUE, editableDuringRecovery.get());
        Path checkpoint = recovery.list().getFirst();
        assertText(checkpoint, ORIGINAL_PASSWORD, initial);
        Documents.Version firstVersion = Documents.version(checkpoint);
        await(() -> {
            try {
                return ready() && !firstVersion.equals(Documents.version(checkpoint));
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        }, "checkpoint of the later edit", 24);
        assertText(checkpoint, ORIGINAL_PASSWORD, initial + suffix);
        fx(() -> { preferences.putBoolean("autosave", false); return null; });
    }

    private static void testUnicodeEdits() throws Exception {
        fx(() -> {
            TextArea area = editor();
            String emoji = "\uD83D\uDE42";
            area.setText("\u0646\u064e " + emoji);
            area.insertText(area.getLength(), "\uD83D");
            assertEquals("\u0646\u064e " + emoji, area.getText());
            area.deleteText(area.getLength() - 1, area.getLength());
            assertEquals("\u0646\u064e ", area.getText());
            area.undo();
            assertEquals("\u0646\u064e " + emoji, area.getText());
            return null;
        });
    }

    private interface ForegroundWindow extends StdCallLibrary {
        ForegroundWindow WINDOWS = Native.load("User32", ForegroundWindow.class);

        Pointer GetForegroundWindow();
        int GetWindowThreadProcessId(Pointer window, IntByReference process);
        Pointer GetKeyboardLayout(int thread);
        Pointer LoadKeyboardLayoutW(WString layout, int flags);
        Pointer ActivateKeyboardLayout(Pointer layout, int flags);
    }

    private static void testForwardedActivation(Path original) throws Exception {
        Path second = original.resolveSibling("ملاحظات test.spad");
        try {
            try (var key = com.securepad.crypto.EncryptedFormat.createKey(ORIGINAL_PASSWORD.toCharArray())) {
                Documents.save(second, SAMPLE, key);
            }
            var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                    "-cp", System.getProperty("java.class.path"), DesktopSmoke.class.getName(), "activation-sender")
                    .inheritIO();
            // java.exe can decode Windows command-line arguments with the active ANSI code page.
            // The Unicode environment preserves both paths when testing IPC on those systems.
            builder.environment().put("SECUREPAD_TEST_SECOND_DOCUMENT", second.toString());
            builder.environment().put("SECUREPAD_TEST_ORIGINAL_DOCUMENT", original.toString());
            Process sender = builder.start();
            try {
                await(DesktopSmoke::hasDialog, "forwarded password prompt in the primary process");
                enterPassword(ORIGINAL_PASSWORD);
                await(() -> tabs() == 2 && safeFx(() -> editor().getText().endsWith("Revised and saved.")),
                        "forwarded documents to open and select the original tab");
                fx(() -> {
                    var pane = (TabPane) mainStage().getScene().lookup(".tab-pane");
                    pane.getSelectionModel().select(1);
                    assertEquals(SAMPLE, editor().getText());
                    return null;
                });
                assertTrue(sender.waitFor(8, TimeUnit.SECONDS), "Activation sender must exit");
                assertEquals(0, sender.exitValue());
                System.out.println("Single-instance forwarding passed for Arabic filename and duplicate document.");
            } finally {
                if (sender.isAlive()) {
                    sender.destroy();
                }
            }
        } finally {
            Files.deleteIfExists(second);
        }
    }

    private static boolean ownsForegroundWindow() {
        var process = new IntByReference();
        Pointer foreground = ForegroundWindow.WINDOWS.GetForegroundWindow();
        return foreground != null && ForegroundWindow.WINDOWS.GetWindowThreadProcessId(foreground, process) != 0
                && Integer.toUnsignedLong(process.getValue()) == ProcessHandle.current().pid();
    }

    private static void testNativeNavigation() throws Exception {
        fx(() -> {
            mainStage().toFront();
            mainStage().requestFocus();
            return null;
        });
        System.out.println("Waiting for the SecurePad test window to own the Windows foreground.");
        await(DesktopSmoke::ownsForegroundWindow, "SecurePad to own the Windows foreground", 60);
        fx(() -> {
            if (!editor().isFocused()) {
                var point = editor().localToScreen(20, 20);
                assertNotNull(point, "The editor must be visible for native focus acquisition");
                Robot robot = new Robot();
                robot.mouseMove(point);
                robot.mouseClick(MouseButton.PRIMARY);
            }
            return null;
        });
        await(() -> safeFx(() -> mainStage().isFocused() && editor().isFocused()),
                "SecurePad main window and editor to own keyboard focus");
        var previous = fx(() -> ForegroundWindow.WINDOWS.GetKeyboardLayout(0));
        try {
            activateLayout("00000409");
            testEnglishNavigation();
            activateLayout("00000401");
            press(KeyCode.A);
            await(() -> safeFx(() -> editor().getText().equals("ش\ncx")), "native Arabic selection replacement");
            press(KeyCode.Z, KeyCode.CONTROL);
            await(() -> safeFx(() -> editor().getText().equals("ab\ncx")), "native Undo after Arabic input");
            press(KeyCode.HOME, KeyCode.CONTROL);
            press(KeyCode.RIGHT, KeyCode.SHIFT);
            await(() -> safeFx(() -> editor().getSelectedText().equals("a")), "selection after layout switch");
            press(KeyCode.DELETE);
            await(() -> safeFx(() -> editor().getText().equals("b\ncx") && editor().getCaretPosition() == 0),
                    "native Delete");
            press(KeyCode.END, KeyCode.CONTROL);
            press(KeyCode.BACK_SPACE);
            await(() -> safeFx(() -> editor().getText().equals("b\nc") && editor().getCaretPosition() == 3),
                    "native Backspace");
            System.out.println("Native Arabic input, English/Arabic layout switching, deletion and undo passed.");
        } finally {
            fx(() -> ForegroundWindow.WINDOWS.ActivateKeyboardLayout(previous, 0));
        }
    }

    private static void activateLayout(String identifier) throws Exception {
        fx(() -> {
            var windows = ForegroundWindow.WINDOWS;
            Pointer layout = windows.LoadKeyboardLayoutW(new WString(identifier), 1);
            assertNotNull(layout, "Could not load Windows keyboard layout " + identifier);
            assertEquals(layout, windows.GetKeyboardLayout(0), "Active editor keyboard layout");
            System.out.println("Active Windows keyboard layout: " + identifier);
            return null;
        });
    }

    private static void testEnglishNavigation() throws Exception {
        press(KeyCode.A);
        press(KeyCode.B);
        press(KeyCode.ENTER);
        press(KeyCode.C);
        press(KeyCode.D);
        try {
            await(() -> safeFx(() -> editor().getText().equals("ab\ncd")), "native typing");
        } catch (AssertionError timeout) {
            var actual = fx(() -> editor().getText().codePoints().boxed().toList());
            throw new AssertionError("Synthetic native typing produced code points " + actual, timeout);
        }
        press(KeyCode.LEFT);
        await(() -> safeFx(() -> editor().getCaretPosition() == 4), "Left arrow");
        press(KeyCode.UP);
        await(() -> safeFx(() -> editor().getCaretPosition() == 1), "Up arrow");
        press(KeyCode.RIGHT);
        await(() -> safeFx(() -> editor().getCaretPosition() == 2), "Right arrow");
        press(KeyCode.DOWN);
        await(() -> safeFx(() -> editor().getCaretPosition() == 5), "Down arrow");
        press(KeyCode.LEFT, KeyCode.SHIFT);
        await(() -> safeFx(() -> editor().getSelectedText().equals("d")), "native Shift+Left selection");
        press(KeyCode.X);
        await(() -> safeFx(() -> editor().getText().equals("ab\ncx")), "native selection replacement");
        press(KeyCode.Z, KeyCode.CONTROL);
        await(() -> safeFx(() -> editor().getText().equals("ab\ncd")), "native Undo");
        press(KeyCode.Y, KeyCode.CONTROL);
        await(() -> safeFx(() -> editor().getText().equals("ab\ncx")), "native Redo");
        press(KeyCode.HOME);
        await(() -> safeFx(() -> editor().getCaretPosition() == 3), "Home");
        press(KeyCode.END);
        await(() -> safeFx(() -> editor().getCaretPosition() == 5), "End");
        press(KeyCode.HOME, KeyCode.CONTROL);
        await(() -> safeFx(() -> editor().getCaretPosition() == 0), "Ctrl+Home");
        press(KeyCode.END, KeyCode.CONTROL);
        await(() -> safeFx(() -> editor().getCaretPosition() == 5), "Ctrl+End");

        fx(() -> {
            TextArea area = editor();
            var bounds = ((TextAreaSkin) area.getSkin()).getCharacterBounds(0);
            var point = area.localToScreen(bounds.getMinX() + bounds.getWidth() / 2,
                    bounds.getMinY() + bounds.getHeight() / 2);
            assertTrue(ownsForegroundWindow(), "SecurePad lost the Windows foreground before mouse input");
            Robot robot = new Robot();
            robot.mouseMove(point);
            robot.mouseClick(MouseButton.PRIMARY);
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        await(() -> safeFx(() -> editor().getSelectedText().equals("ab")), "native double-click word selection");
        System.out.println("Native typing, navigation, selection, undo/redo and mouse selection passed.");
    }

    private static void press(KeyCode key, KeyCode... modifiers) throws Exception {
        assertTrue(ownsForegroundWindow(), "SecurePad lost the Windows foreground before keyboard input");
        assertTrue(fx(() -> mainStage().isFocused() && editor().isFocused()), "Editor lost keyboard focus");
        var keyboard = new java.awt.Robot();
        keyboard.setAutoDelay(25);
        for (KeyCode modifier : modifiers) {
            keyboard.keyPress(modifier.getCode());
        }
        try {
            keyboard.keyPress(key.getCode());
            keyboard.keyRelease(key.getCode());
        } finally {
            for (KeyCode modifier : modifiers) {
                keyboard.keyRelease(modifier.getCode());
            }
        }
    }

    private static javafx.scene.input.KeyEvent nextTabKey() {
        return new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "\t", "\t",
                javafx.scene.input.KeyCode.TAB, false, true, false, false);
    }

    private static void closeApplication(Thread launcher) throws Exception {
        fx(() -> {
            Stage window = mainStage();
            window.fireEvent(new javafx.stage.WindowEvent(window, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
            return null;
        });
        launcher.join(8000);
        assertFalse(launcher.isAlive(), "SecurePad shut down");
    }

    private static void assertText(Path file, String password, String expected) throws Exception {
        var opened = Documents.open(file, password.toCharArray());
        try (var key = opened.key()) {
            assertEquals(expected, Documents.decode(opened.plaintext()));
        }
    }

    private static Stage mainStage() {
        return Window.getWindows().stream().filter(Window::isShowing).filter(Stage.class::isInstance)
                .map(Stage.class::cast).filter(stage -> stage.getScene().lookup(".status-band") != null)
                .findFirst().orElse(null);
    }

    private static DialogPane dialog() {
        return Window.getWindows().stream().filter(Window::isShowing).map(Window::getScene)
                .map(Scene::getRoot).filter(DialogPane.class::isInstance).map(DialogPane.class::cast)
                .findFirst().orElse(null);
    }

    private static List<String> dialogButtons(DialogPane dialog) {
        return dialog.getButtonTypes().stream().map(javafx.scene.control.ButtonType::getText).toList();
    }

    private static TextArea editor() {
        if (mainStage() == null) {
            return null;
        }
        TabPane pane = (TabPane) mainStage().getScene().lookup(".tab-pane");
        var selected = pane == null ? null : pane.getSelectionModel().getSelectedItem();
        return selected != null && selected.getContent() instanceof TextArea editor ? editor : null;
    }

    private static int tabs() {
        return safeFx(() -> mainStage() != null)
                ? uncheckedFx(() -> ((TabPane) mainStage().getScene().lookup(".tab-pane")).getTabs().size()) : 0;
    }

    private static boolean ready() {
        return safeFx(() -> mainStage() != null && !mainStage().getScene().lookup(".progress-indicator").getParent().isVisible());
    }

    private static boolean hasDialog() {
        return safeFx(() -> dialog() != null);
    }

    private static void menu(String name, String label) {
        Platform.runLater(() -> fireMenu(name, label));
    }

    private static void fireMenu(String name, String label) {
        var bar = (MenuBar) mainStage().getScene().lookup(".menu-bar");
        bar.getMenus().stream().filter(menu -> menu.getText().equals(name)).findFirst().orElseThrow()
                .getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().fire();
    }

    private static void button(String label) {
        Platform.runLater(() -> mainStage().getScene().getRoot().lookupAll(".button").stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.isVisible() && label.equals(button.getText()))
                .findFirst().orElseThrow().fire());
    }

    private static void dialogButton(String label) throws Exception {
        Button button = fx(() -> {
            DialogPane pane = dialog();
            return (Button) pane.lookupButton(pane.getButtonTypes().stream()
                    .filter(type -> type.getText().equals(label)).findFirst().orElseThrow());
        });
        Platform.runLater(button::fire);
    }

    private static void enterPassword(String password) throws Exception {
        String command = fx(() -> {
            DialogPane pane = dialog();
            var fields = pane.lookupAll(".password-field").stream().filter(PasswordField.class::isInstance)
                    .map(PasswordField.class::cast).filter(PasswordField::isVisible).toList();
            fields.forEach(field -> field.setText(password));
            return dialogButtons(pane).contains("Continue") ? "Continue" : "Unlock";
        });
        dialogButton(command);
    }

    private static void capture(Scene scene, Path path) throws Exception {
        Thread.sleep(450);
        var image = fx(() -> scene.snapshot(null));
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height,
                javafx.scene.image.PixelFormat.getIntArgbInstance(), pixels, 0, width);
        var output = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        output.setRGB(0, 0, width, height, pixels, 0, width);
        assertTrue(ImageIO.write(output, "png", path.toFile()));
    }

    private static <T> T fx(Callable<T> operation) throws Exception {
        var call = new FutureTask<>(operation);
        Platform.runLater(call);
        return call.get(3, TimeUnit.SECONDS);
    }

    private static boolean safeFx(Callable<Boolean> operation) {
        return uncheckedFx(operation);
    }

    private static <T> T uncheckedFx(Callable<T> operation) {
        try {
            return fx(operation);
        } catch (Exception failure) {
            throw new AssertionError("JavaFX desktop operation failed", failure);
        }
    }

    private static void await(BooleanSupplier condition, String action) throws InterruptedException {
        await(condition, action, 12);
    }

    private static void await(BooleanSupplier condition, String action, int seconds) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < until, "Timed out waiting for " + action);
            Thread.sleep(80);
        }
    }
}
