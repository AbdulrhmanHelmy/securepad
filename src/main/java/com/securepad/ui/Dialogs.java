package com.securepad.ui;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

public final class Dialogs {
    private Dialogs() {}

    public static <T> Dialog<T> create(Window owner, String title, String subtitle) {
        Dialog<T> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(subtitle);
        dialog.getDialogPane().getStylesheets().add(Dialogs.class.getResource("/securepad.css").toExternalForm());
        dialog.getDialogPane().getStyleClass().addAll(owner.getScene().getRoot().getStyleClass());
        dialog.getDialogPane().setPrefWidth(460);
        return dialog;
    }

    public static Optional<char[]> password(Window owner, String title, String subtitle, boolean create) {
        Dialog<char[]> dialog = create(owner, title, subtitle);
        ButtonType action = new ButtonType(create ? "Continue" : "Unlock", ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(action, ButtonType.CANCEL);
        CheckBox reveal = new CheckBox("Show password");
        PasswordEntry password = new PasswordEntry("Password", reveal);
        PasswordEntry confirm = new PasswordEntry("Confirm password", reveal);
        Label feedback = new Label();
        feedback.getStyleClass().add("muted");
        feedback.setWrapText(true);
        ProgressBar strength = new ProgressBar(0);
        strength.setMaxWidth(Double.MAX_VALUE);
        VBox content = new VBox(10, password.label, password.node);
        if (create) {
            content.getChildren().addAll(confirm.label, confirm.node, strength, feedback);
        }
        content.getChildren().add(reveal);
        content.setPadding(new Insets(12, 0, 4, 0));
        dialog.getDialogPane().setContent(content);
        Node button = dialog.getDialogPane().lookupButton(action);

        Runnable validate = () -> {
            String value = password.masked.getText();
            int length = value.codePointCount(0, value.length());
            boolean matches = value.equals(confirm.masked.getText());
            button.setDisable(length == 0 || value.length() > 1024 || (create && (length < 12 || !matches)));
            if (create) {
                strength.setProgress(Math.min(length / 24.0, 1));
                feedback.setText(value.length() > 1024 ? "Password exceeds the 1,024-character limit."
                        : length < 12 ? "Use at least 12 characters. A long, unique passphrase works well."
                        : !matches ? "Enter the same password in both fields."
                        : length < 20 ? "Length accepted. A longer passphrase adds strength."
                        : "Good length. Use a unique passphrase.");
            }
        };
        password.masked.textProperty().addListener((observable, before, after) -> validate.run());
        confirm.masked.textProperty().addListener((observable, before, after) -> validate.run());
        validate.run();
        dialog.setOnShown(event -> Platform.runLater(password.masked::requestFocus));
        dialog.setResultConverter(result -> result == action ? password.masked.getText().toCharArray() : null);
        try {
            return dialog.showAndWait();
        } finally {
            password.clear();
            confirm.clear();
        }
    }

    public static void wipe(char[] password) {
        Arrays.fill(password, '\0');
    }

    public static boolean confirm(Window owner, String title, String subtitle, String explanation, String action) {
        return choice(owner, title, subtitle, explanation, action).filter(action::equals).isPresent();
    }

    public static Optional<String> choice(Window owner, String title, String subtitle, String explanation,
                                           String... actions) {
        Dialog<String> dialog = create(owner, title, subtitle);
        Label detail = new Label(explanation);
        detail.setWrapText(true);
        dialog.getDialogPane().setContent(detail);
        for (int index = 0; index < actions.length; index++) {
            dialog.getDialogPane().getButtonTypes().add(new ButtonType(actions[index],
                    index == 0 ? ButtonData.OK_DONE : ButtonData.OTHER));
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == ButtonType.CANCEL ? null : button.getText());
        return dialog.showAndWait();
    }

    public static void error(Window owner, String title, String explanation) {
        Dialog<Void> dialog = create(owner, title, "SecurePad");
        Label detail = new Label(explanation);
        detail.setWrapText(true);
        dialog.getDialogPane().setContent(detail);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
        dialog.showAndWait();
    }

    public static Optional<Path> recover(Window owner, java.util.List<Path> paths) {
        Dialog<Path> dialog = create(owner, "Encrypted recovery", "Choose a recovery copy");
        var list = new javafx.scene.control.ListView<Path>();
        list.getItems().setAll(paths);
        list.setPrefHeight(220);
        list.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(Path path, boolean empty) {
                super.updateItem(path, empty);
                if (empty || path == null) {
                    setText(null);
                    return;
                }
                try {
                    var time = java.nio.file.Files.getLastModifiedTime(path).toInstant();
                    var local = time.atZone(java.time.ZoneId.systemDefault());
                    setText(local.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy  HH:mm:ss"))
                            + "   ·   " + path.getFileName().toString().substring(0, 8));
                } catch (java.io.IOException failure) {
                    setText(path.getFileName().toString());
                }
            }
        });
        list.getSelectionModel().selectFirst();
        dialog.getDialogPane().setContent(list);
        ButtonType open = new ButtonType("Open copy", ButtonData.OK_DONE);
        ButtonType delete = new ButtonType("Delete copy", ButtonData.OTHER);
        dialog.getDialogPane().getButtonTypes().addAll(open, delete, ButtonType.CANCEL);
        for (ButtonType button : new ButtonType[] {open, delete}) {
            dialog.getDialogPane().lookupButton(button).disableProperty()
                    .bind(list.getSelectionModel().selectedItemProperty().isNull());
        }
        dialog.getDialogPane().lookupButton(delete).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            Path path = list.getSelectionModel().getSelectedItem();
            if (confirm(dialog.getDialogPane().getScene().getWindow(), "Delete recovery copy",
                    "Remove this encrypted snapshot?", "Any edits available only in this copy will be lost.", "Delete copy")) {
                try {
                    java.nio.file.Files.delete(path);
                    list.getItems().remove(path);
                } catch (java.io.IOException failure) {
                    error(dialog.getDialogPane().getScene().getWindow(), "Could not delete recovery copy",
                            "Check that the file is accessible and try again.");
                }
            }
        });
        dialog.setResultConverter(button -> button == open ? list.getSelectionModel().getSelectedItem() : null);
        return dialog.showAndWait();
    }

    private static final class PasswordEntry {
        private final PasswordField masked = new PasswordField();
        private final TextField visible = new TextField();
        private final Label label;
        private final StackPane node = new StackPane(masked, visible);

        private PasswordEntry(String name, CheckBox reveal) {
            label = new Label(name);
            label.labelForProperty().bind(Bindings.when(reveal.selectedProperty()).then(visible).otherwise(masked));
            masked.setAccessibleText(name);
            visible.setAccessibleText(name);
            visible.textProperty().bindBidirectional(masked.textProperty());
            masked.visibleProperty().bind(reveal.selectedProperty().not());
            visible.visibleProperty().bind(reveal.selectedProperty());
            masked.managedProperty().bind(masked.visibleProperty());
            visible.managedProperty().bind(visible.visibleProperty());
        }

        private void clear() {
            masked.clear();
            visible.clear();
        }
    }
}
