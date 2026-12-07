package com.securepad.app;

import com.securepad.settings.Settings;
import com.securepad.ui.Dialogs;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

final class SettingsDialog {
    record Values(String theme, int font, boolean wrap, int idle, boolean minimize, boolean autosave,
                  boolean clipboard, boolean session, boolean history, String open, String find, String save) {}

    private SettingsDialog() {}

    static Optional<Values> show(Window owner, Settings settings, boolean sessionSupported) {
        Dialog<Values> dialog = Dialogs.create(owner, "SecurePad Settings", "Customize your workspace");
        dialog.getDialogPane().setPrefWidth(660);
        ComboBox<String> theme = new ComboBox<>();
        theme.getItems().setAll("System", "Light", "Dark");
        theme.setValue(settings.theme());
        Spinner<Integer> font = new Spinner<>(10, 44, settings.font());
        CheckBox wrap = check("Wrap long lines", settings.wrap());
        Spinner<Integer> idle = new Spinner<>(0, 120, settings.idle());
        CheckBox minimized = check("Lock documents when minimized", settings.minimize());
        CheckBox clipboard = check("Clear the Windows clipboard when a document locks", settings.clipboard());
        CheckBox session = check("Lock documents when Windows locks", settings.session());
        session.setDisable(!sessionSupported);
        CheckBox autosave = check("Save encrypted recovery snapshots periodically", settings.autosave());
        CheckBox history = check("Keep recent encrypted document paths", settings.history());
        TextField open = new TextField(settings.shortcut("Open", "Ctrl+O").getName());
        TextField find = new TextField(settings.shortcut("Find", "Ctrl+F").getName());
        TextField save = new TextField(settings.shortcut("Save", "Ctrl+S").getName());
        Label validation = note("");
        Node shortcuts = panel("Keyboard shortcuts", row("Open", open), row("Find", find), row("Save", save),
                note("Use combinations such as Ctrl+O or Ctrl+Shift+F."), validation);
        List<Node> pages = List.of(
                panel("Appearance", row("Color theme", theme)),
                panel("Editor", row("Default font size", font), wrap),
                panel("Security", row("Inactivity lock (minutes)", idle), note("Set to 0 to disable inactivity locking."),
                        minimized, session, clipboard),
                panel("Files", autosave, history, note("Use File → Encrypted recovery to open or remove snapshots. Locking with unsaved edits always attempts a checkpoint.")),
                shortcuts,
                panel("About SecurePad", note("SecurePad 1.0.0"), note("Local encrypted editing with AES-256-GCM and PBKDF2-HMAC-SHA256."),
                        note("JavaFX · Java 21 · MIT license")));
        ListView<String> navigation = new ListView<>();
        navigation.getItems().setAll("Appearance", "Editor", "Security", "Files", "Keyboard shortcuts", "About");
        navigation.setPrefWidth(164);
        VBox content = new VBox(pages.getFirst());
        content.setMinHeight(255);
        HBox.setHgrow(content, Priority.ALWAYS);
        navigation.getSelectionModel().selectedIndexProperty().addListener((observable, before, after) -> {
            if (after.intValue() >= 0) {
                content.getChildren().setAll(pages.get(after.intValue()));
            }
        });
        navigation.getSelectionModel().selectFirst();
        dialog.getDialogPane().setContent(new HBox(14, navigation, content));
        ButtonType apply = new ButtonType("Apply settings", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(apply, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(apply).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (!valid(open.getText(), find.getText(), save.getText())) {
                validation.setText("Use distinct Ctrl combinations that do not conflict with built-in editing shortcuts.");
                navigation.getSelectionModel().select(4);
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == apply ? new Values(theme.getValue(), font.getValue(), wrap.isSelected(),
                idle.getValue(), minimized.isSelected(), autosave.isSelected(), clipboard.isSelected(), session.isSelected(), history.isSelected(),
                open.getText().strip(), find.getText().strip(), save.getText().strip()) : null);
        return dialog.showAndWait();
    }

    private static boolean valid(String... inputs) {
        var reserved = new HashSet<KeyCombination>();
        for (String shortcut : List.of("Ctrl+A", "Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+N", "Ctrl+Shift+S",
                "Ctrl+W", "Ctrl+H", "Ctrl+Z", "Ctrl+Y", "Ctrl+L", "Ctrl+Shift+L", "Ctrl+Equals",
                "Ctrl+Minus", "Ctrl+0", "Ctrl+Tab", "Ctrl+Comma", "Ctrl+Home", "Ctrl+End",
                "Ctrl+Left", "Ctrl+Right", "Ctrl+Backspace", "Ctrl+Delete")) {
            reserved.add(KeyCombination.valueOf(shortcut));
        }
        try {
            for (String input : inputs) {
                KeyCombination shortcut = KeyCombination.valueOf(input.strip());
                if (!(shortcut instanceof javafx.scene.input.KeyCodeCombination key)
                        || !key.getCode().isLetterKey()
                        || shortcut.getControl() != KeyCombination.ModifierValue.DOWN
                        || !reserved.add(shortcut)) {
                    return false;
                }
            }
            return true;
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private static VBox panel(String heading, Node... fields) {
        Label title = new Label(heading);
        title.getStyleClass().add("settings-heading");
        VBox box = new VBox(13, title);
        box.setPadding(new Insets(7, 8, 8, 8));
        box.getChildren().addAll(fields);
        return box;
    }

    private static VBox row(String name, Control control) {
        Label label = new Label(name);
        label.setLabelFor(control);
        control.setAccessibleText(name);
        return new VBox(5, label, control);
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        label.setWrapText(true);
        return label;
    }

    private static CheckBox check(String name, boolean value) {
        CheckBox check = new CheckBox(name);
        check.setSelected(value);
        return check;
    }
}
