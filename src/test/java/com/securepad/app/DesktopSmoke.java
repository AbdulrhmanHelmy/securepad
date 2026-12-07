package com.securepad.app;

import com.securepad.settings.Settings;
import com.securepad.storage.Documents;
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
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path file = Path.of(args[1]).toAbsolutePath();
        boolean reopen = args.length == 3;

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
            fx(() -> { editor().setText(SAMPLE); return null; });

            menu("File", "Save");

            await(() -> Files.exists(file) && ready(), "first encrypted save");
            assertText(file, ORIGINAL_PASSWORD, SAMPLE);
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
            fx(() -> { editor().setText("Unsaved test text"); return null; });
            menu("Security", "Lock document");
            await(() -> safeFx(() -> editor() == null) && ready(), "unsaved document checkpoint and lock");
            button("Unlock document");
            await(DesktopSmoke::hasDialog, "checkpoint password prompt");
            enterPassword(ORIGINAL_PASSWORD);
            await(() -> safeFx(() -> editor() != null && editor().getText().equals("Unsaved test text")),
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
        return safeFx(() -> mainStage() != null && !mainStage().getScene().lookup(".toolbar-band").isDisabled());
    }

    private static boolean hasDialog() {
        return safeFx(() -> dialog() != null);
    }

    private static void menu(String name, String label) {
        Platform.runLater(() -> {
            var bar = (MenuBar) mainStage().getScene().lookup(".menu-bar");
            bar.getMenus().stream().filter(menu -> menu.getText().equals(name)).findFirst().orElseThrow()
                    .getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().fire();
        });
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
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < until, "Timed out waiting for " + action);
            Thread.sleep(80);
        }
    }
}
