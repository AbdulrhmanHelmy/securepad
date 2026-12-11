package com.securepad.app;

import com.securepad.crypto.EncryptedFormat;
import com.securepad.document.DocumentSession;
import com.securepad.security.WindowsSession;
import com.securepad.settings.Settings;
import com.securepad.settings.SystemTheme;
import com.securepad.storage.Documents;
import com.securepad.storage.Recovery;
import com.securepad.ui.Brand;
import com.securepad.ui.Dialogs;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import javax.crypto.AEADBadTagException;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.NodeOrientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

public final class SecurePad extends Application {
    private final BiFunction<FileChooser, Stage, File> savePicker;
    private final BiFunction<FileChooser, Stage, List<File>> openPicker;
    private final Settings settings = new Settings(Preferences.userRoot().node("com/securepad/v1"));
    private final Recovery recovery = new Recovery(dataDirectory().resolve("recovery"));
    private final SystemTheme systemTheme = new SystemTheme();
    private final WindowsSession windows = new WindowsSession();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "securepad-storage");
        thread.setDaemon(false);
        return thread;
    });
    private final Map<Tab, DocumentSession> sessions = new LinkedHashMap<>();
    private final ArrayDeque<Path> pendingOpen = new ArrayDeque<>();
    private final BorderPane root = new BorderPane();
    private final StackPane workspace = new StackPane();
    private final TabPane tabs = new TabPane();
    private final Label status = styled("Ready", "status-state");
    private final Label metrics = styled("", "muted");
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label operation = styled("", "muted");
    private final HBox activity = new HBox(8, progress, operation);
    private final TextField query = new TextField();
    private final TextField replacement = new TextField();
    private final Label match = styled("", "muted");
    private final HBox findBar = new HBox(8);
    private final HBox replaceBar = new HBox(8);
    private VBox findPanel;
    private Stage stage;
    private Timeline housekeeping;
    private Timeline activations;
    private Timeline metricRefresh;
    private Node welcome;
    private DocumentSession metricsSession;
    private DocumentMetrics documentMetrics;
    private long metricsRevision;
    private boolean busy;
    private boolean blocking;
    private boolean closing;
    private boolean pendingLock;
    private boolean opening;
    private long lastInput = System.nanoTime();
    private long nextRecovery = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    private int untitled;
    private int font;
    private boolean wrap;

    public SecurePad() {
        this(FileChooser::showSaveDialog, FileChooser::showOpenMultipleDialog);
    }

    SecurePad(BiFunction<FileChooser, Stage, File> savePicker,
              BiFunction<FileChooser, Stage, List<File>> openPicker) {
        this.savePicker = savePicker;
        this.openPicker = openPicker;
    }

    @Override
    public void start(Stage window) {
        stage = window;
        font = settings.font();
        wrap = settings.wrap();
        welcome = welcome();
        workspace.getChildren().addAll(welcome, tabs);
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            hideFind();
            updateChrome();
            focusEditor(selected());
        });
        root.setTop(new VBox(titleBar(), menus(), toolbar(), findPanel()));
        root.setCenter(workspace);
        root.setBottom(statusBar());
        Scene scene = new Scene(root, 1160, 750);
        scene.getStylesheets().add(getClass().getResource("/securepad.css").toExternalForm());
        scene.addEventFilter(InputEvent.ANY, event -> lastInput = System.nanoTime());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::editorShortcut);
        scene.setOnDragOver(event -> {
            if (!closing && event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            event.consume();
        });
        scene.setOnDragDropped(event -> {
            boolean files = !closing && event.getDragboard().hasFiles();
            if (files) {
                event.getDragboard().getFiles().stream().map(java.io.File::toPath).forEach(pendingOpen::add);
                processOpenQueue();
            }
            event.setDropCompleted(files);
            event.consume();
        });
        window.setScene(scene);
        window.setTitle("SecurePad");
        var icon = getClass().getResource("/app.png");
        if (icon != null) {
            window.getIcons().add(new javafx.scene.image.Image(icon.toExternalForm()));
        }
        window.setMinWidth(690);
        window.setMinHeight(490);
        window.setOnCloseRequest(event -> {
            event.consume();
            if (!busy && !closing) {
                closing = true;
                closeNext(new ArrayDeque<>(sessions.values()));
            }
        });
        window.iconifiedProperty().addListener((observable, before, minimized) -> {
            if (minimized && settings.minimize()) {
                requestAutomaticLock();
            }
        });
        applyTheme();
        updateChrome();
        metricRefresh = new Timeline(new KeyFrame(Duration.millis(180), event -> updateMetrics()));
        housekeeping = new Timeline(new KeyFrame(Duration.seconds(2), event -> maintainSecurity()));
        housekeeping.setCycleCount(Timeline.INDEFINITE);
        housekeeping.play();
        window.show();
        if (Launcher.activation != null) {
            activations = new Timeline(new KeyFrame(Duration.millis(350),
                    event -> Platform.runLater(this::receiveActivations)));
            activations.setCycleCount(Timeline.INDEFINITE);
            activations.play();
            stage.showingProperty().addListener((observable, before, showing) -> {
                if (!showing) {
                    activations.stop();
                }
            });
        }
        if (getParameters() != null) {
            getParameters().getUnnamed().stream().map(Path::of).forEach(pendingOpen::add);
        }
        Platform.runLater(this::processOpenQueue);
    }

    static Path dataDirectory() {
        String local = System.getenv("LOCALAPPDATA");
        return local == null ? Path.of(System.getProperty("user.home"), ".securepad")
                : Path.of(local, "SecurePad");
    }

    private HBox titleBar() {
        Label name = styled("SecurePad", "wordmark");
        Label local = styled("LOCAL WORKSPACE", "local-label");
        HBox bar = new HBox(10, Brand.mark(false), name, spacer(), local);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("title-band");
        return bar;
    }

    private MenuBar menus() {
        Menu file = new Menu("File", null,
                item("New encrypted document", "Ctrl+N", () -> newDocument("")),
                item("Open…", settings.shortcut("Open", "Ctrl+O"), this::chooseOpen),
                item("Import text…", (String) null, this::chooseImport),
                recentMenu(),
                item("Encrypted recovery…", (String) null, this::chooseRecovery),
                new SeparatorMenuItem(),
                item("Save", settings.shortcut("Save", "Ctrl+S"), () -> saveSelected(false)),
                item("Save As…", "Ctrl+Shift+S", () -> saveSelected(true)),
                item("Rename…", (String) null, this::rename),
                item("Export plaintext…", (String) null, this::export),
                new SeparatorMenuItem(),
                item("Close tab", "Ctrl+W", () -> withDocument(session -> close(session, () -> {}))));
        Menu edit = new Menu("Edit", null,
                item("Undo", "Ctrl+Z", () -> withEditor(TextArea::undo)),
                item("Redo", "Ctrl+Y", () -> withEditor(TextArea::redo)),
                item("Find", settings.shortcut("Find", "Ctrl+F"), () -> showFind(false)),
                item("Replace", "Ctrl+H", () -> showFind(true)));
        Menu view = new Menu("View", null,
                item("Toggle word wrap", (String) null, () -> { wrap = !wrap; refreshEditors(); }),
                item("Toggle right-to-left writing", (String) null, this::toggleDirection),
                new SeparatorMenuItem(),
                item("Increase font size", "Ctrl+Equals", () -> zoom(1)),
                item("Decrease font size", "Ctrl+Minus", () -> zoom(-1)),
                item("Reset font size", "Ctrl+0", () -> zoom(0)),
                item("Next tab", "Ctrl+Tab", this::nextTab),
                item("Toggle fullscreen", "F11", () -> stage.setFullScreen(!stage.isFullScreen())));
        Menu security = new Menu("Security", null,
                item("Lock document", "Ctrl+L", () -> withDocument(session -> lockAll(List.of(session), false))),
                item("Lock all documents", "Ctrl+Shift+L", () -> lockAll(sessions.values(), false)),
                item("Unlock document…", (String) null, () -> withDocument(this::unlock)),
                item("Change password…", (String) null, this::changePassword));
        Menu app = new Menu("Tools", null, item("Settings…", "Ctrl+Comma", this::showSettings));
        if (System.getProperty("os.name").startsWith("Windows")) {
            app.getItems().add(item("Windows Default Apps…", (String) null, this::openDefaultApps));
        }
        return new MenuBar(file, edit, view, security, app);
    }

    private void openDefaultApps() {
        try {
            new ProcessBuilder("explorer.exe", "ms-settings:defaultapps").start();
        } catch (IOException exception) {
            Dialogs.error(stage, "Could not open Windows Default Apps",
                    "Open Windows Settings, select Apps, then Default apps, and search for .spad.");
        }
    }

    private Menu recentMenu() {
        Menu recent = new Menu("Recent encrypted documents");
        recent.setDisable(!settings.history());
        recent.setOnShowing(event -> {
            recent.getItems().clear();
            for (Path path : settings.recent()) {
                recent.getItems().add(item(displayName(path), (String) null, () -> open(path, false)));
            }
            if (recent.getItems().isEmpty()) {
                MenuItem empty = new MenuItem("No recent documents");
                empty.setDisable(true);
                recent.getItems().add(empty);
            } else {
                recent.getItems().add(new SeparatorMenuItem());
                recent.getItems().add(item("Clear history", (String) null, () -> {
                    try {
                        settings.clearHistory();
                    } catch (java.util.prefs.BackingStoreException failure) {
                        reportHistoryFailure();
                    }
                }));
            }
        });
        return recent;
    }

    private void remember(Path path) {
        try {
            settings.remember(path);
        } catch (java.util.prefs.BackingStoreException failure) {
            reportHistoryFailure();
        }
    }

    private void reportHistoryFailure() {
        Dialogs.error(stage, "Recent files could not be updated", "Check access to your user preferences.");
    }

    private MenuItem item(String label, String shortcut, Runnable action) {
        return item(label, shortcut == null ? null : KeyCombination.valueOf(shortcut), action);
    }

    private MenuItem item(String label, KeyCombination shortcut, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.setAccelerator(shortcut);
        item.setOnAction(event -> { if (!busy && !closing) action.run(); });
        return item;
    }

    private HBox toolbar() {
        HBox bar = new HBox(8,
                action("New", "new", () -> newDocument("")),
                action("Open", "open", this::chooseOpen),
                action("Save", "save", () -> saveSelected(false)),
                spacer(),
                action("Find", "search", () -> showFind(false)),
                action("Lock", "lock", () -> withDocument(session -> lockAll(List.of(session), false))),
                action("Settings", "settings", this::showSettings));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("toolbar-band");
        return bar;
    }

    private Node welcome() {
        Label appName = styled("SecurePad", "welcome-title");
        Label description = styled("A private space for your writing.\nEach document is encrypted with its own password.", "welcome-description");
        description.setAlignment(Pos.CENTER);
        description.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        VBox actions = new VBox(8,
                welcomeAction("New encrypted document", "new", "Ctrl + N", () -> newDocument("")),
                welcomeAction("Open encrypted document", "open", settings.shortcut("Open", "Ctrl+O").getDisplayText(), this::chooseOpen),
                welcomeAction("Import plain text", "import", "", this::chooseImport));
        actions.setMaxWidth(370);
        HBox footer = new HBox(16, styled("AES-256-GCM", "welcome-footnote"),
                styled("•", "welcome-footnote"), styled("Works offline", "welcome-footnote"));
        footer.setAlignment(Pos.CENTER);
        VBox card = new VBox(16, Brand.mark(true), appName, description, actions, footer);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("welcome-card");
        VBox.setMargin(actions, new Insets(12, 0, 5, 0));
        return card;
    }

    private HBox welcomeAction(String label, String icon, String key, Runnable command) {
        Button button = action(label, icon, command);
        button.getStyleClass().add("welcome-action");
        button.setMaxWidth(Double.MAX_VALUE);
        Label hint = styled(key, "shortcut-hint");
        HBox wrapper = new HBox(button);
        HBox.setHgrow(button, Priority.ALWAYS);
        if (!key.isEmpty()) {
            StackPane overlay = new StackPane(button, hint);
            StackPane.setAlignment(hint, Pos.CENTER_RIGHT);
            StackPane.setMargin(hint, new Insets(0, 13, 0, 0));
            hint.setMouseTransparent(true);
            wrapper.getChildren().setAll(overlay);
            HBox.setHgrow(overlay, Priority.ALWAYS);
        }
        return wrapper;
    }

    private HBox statusBar() {
        progress.setPrefSize(16, 16);
        progress.setMaxSize(16, 16);
        activity.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(12, status, activity, spacer(), metrics);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("status-band");
        return bar;
    }

    private VBox findPanel() {
        query.setPromptText("Find text");
        query.setAccessibleText("Find text");
        query.setOnAction(event -> findNext());
        replacement.setPromptText("Replacement text");
        replacement.setAccessibleText("Replacement text");
        replacement.setOnAction(event -> replaceOne());
        HBox.setHgrow(query, Priority.ALWAYS);
        HBox.setHgrow(replacement, Priority.ALWAYS);
        findBar.getChildren().addAll(query, action("Next", null, this::findNext), match,
                action("Close", null, this::hideFind));
        replaceBar.getChildren().addAll(replacement, action("Replace", null, this::replaceOne),
                action("Replace all", null, this::replaceAll));
        findBar.setAlignment(Pos.CENTER_LEFT);
        replaceBar.setAlignment(Pos.CENTER_LEFT);
        findPanel = new VBox(8, findBar, replaceBar);
        findPanel.getStyleClass().add("find-panel");
        findPanel.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                hideFind();
                withEditor(TextArea::requestFocus);
                event.consume();
            }
        });
        hideFind();
        return findPanel;
    }

    private static Label styled(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static Region spacer() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    private Button action(String text, String icon, Runnable command) {
        Button button = new Button(text, icon == null ? null : Brand.icon(icon));
        button.setOnAction(event -> { if (!busy && !closing) command.run(); });
        return button;
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    private DocumentSession selected() {
        return sessions.get(tabs.getSelectionModel().getSelectedItem());
    }

    private void withDocument(Consumer<DocumentSession> action) {
        DocumentSession session = selected();
        if (session != null) {
            action.accept(session);
        }
    }

    private void withEditor(Consumer<TextArea> action) {
        withDocument(session -> {
            if (!session.locked()) {
                action.accept(session.editor);
            }
        });
    }

    private void updateChrome() {
        DocumentSession session = selected();
        visible(tabs, !sessions.isEmpty());
        visible(welcome, sessions.isEmpty());
        visible(activity, busy);
        if (session == null) {
            status.setText("Ready");
        } else if (session.locked()) {
            status.setText(session.checkpoint ? "Locked  •  Encrypted recovery kept" : "Locked");
        } else {
            status.setText(session.dirty ? "Unlocked  •  Unsaved edits" : "Unlocked  •  Saved encrypted");
        }
        stage.setTitle(session == null ? "SecurePad" : session.name + " — SecurePad");
        if (metricRefresh != null) {
            metricRefresh.playFromStart();
        }
    }

    private void updateMetrics() {
        DocumentSession session = selected();
        if (session == null || session.locked()) {
            metricsSession = null;
            documentMetrics = null;
            metrics.setText("");
            return;
        }
        // Bound indexing work on the application thread, including long unwrapped lines.
        if (session.editor.getLength() > 128 * 1024) {
            metricsSession = null;
            documentMetrics = null;
            metrics.setText("%,d UTF-16 units    |    UTF-8    |    %d px".formatted(session.editor.getLength(), font));
            return;
        }
        if (session != metricsSession || session.revision != metricsRevision) {
            metricsSession = session;
            metricsRevision = session.revision;
            documentMetrics = new DocumentMetrics(session.editor.getText());
        }
        var caret = documentMetrics.location(session.editor.getCaretPosition());
        metrics.setText("Ln %d, Col %d    |    %,d words    |    %,d chars    |    UTF-8    |    %d px".formatted(
                caret.line(), caret.column(), documentMetrics.words(), documentMetrics.characters(), font));
    }

    private void attach(DocumentSession session, String text) {
        TextArea editor = new TextArea(text);
        metricsSession = null;
        editor.setAccessibleText("Document text");
        editor.setTextFormatter(new TextFormatter<>(change -> {
            if (!change.isContentChange()) {
                return change;
            }
            int start = change.getRangeStart();
            int end = change.getRangeEnd();
            String inserted = change.getText();
            boolean splitsStart = splitsSurrogate(editor, start);
            boolean splitsEnd = splitsSurrogate(editor, end);
            if (inserted.isEmpty() && start < end && (splitsStart || splitsEnd)) {
                start -= splitsStart ? 1 : 0;
                end += splitsEnd ? 1 : 0;
                change.setRange(start, end);
                change.selectRange(start, start);
            } else if (splitsStart || splitsEnd || !wellFormed(inserted)) {
                status.setText("Edit would break a Unicode character");
                return null;
            }
            int length = editor.getLength() + inserted.length() - (end - start);
            if (length <= EncryptedFormat.MAX_TEXT_BYTES / 3) {
                return change;
            }
            if (length <= EncryptedFormat.MAX_TEXT_BYTES
                    && utf8Length(change.getControlNewText()) <= EncryptedFormat.MAX_TEXT_BYTES) {
                return change;
            }
            status.setText("Edit exceeds the 16 MiB document limit");
            return null;
        }));
        editor.getStyleClass().add("document-editor");
        applyEditorSettings(session, editor);
        editor.textProperty().addListener((observable, before, after) -> {
            if (session.editor != editor) {
                return;
            }
            session.revision++;
            if (!session.dirty) {
                session.dirty = true;
                session.updateTitle();
                if (selected() == session) {
                    updateChrome();
                }
            }
            if (selected() == session) {
                metricRefresh.playFromStart();
            }
        });
        editor.caretPositionProperty().addListener((observable, before, after) -> metricRefresh.playFromStart());
        session.editor = editor;
        session.tab.setContent(editor);
        session.updateTitle();
        focusEditor(session);
    }

    private void focusEditor(DocumentSession session) {
        if (session != null && session.editor != null) {
            TextArea editor = session.editor;
            Platform.runLater(() -> {
                if (selected() == session && session.editor == editor && !blocking) {
                    editor.requestFocus();
                }
            });
        }
    }

    private static boolean splitsSurrogate(TextArea editor, int offset) {
        return offset > 0 && offset < editor.getLength()
                && Character.isSurrogatePair(editor.getText(offset - 1, offset).charAt(0),
                        editor.getText(offset, offset + 1).charAt(0));
    }

    private static boolean wellFormed(String text) {
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (++index == text.length() || !Character.isLowSurrogate(text.charAt(index))) {
                    return false;
                }
            } else if (Character.isLowSurrogate(current)) {
                return false;
            }
        }
        return true;
    }

    private static int utf8Length(String text) {
        int length = 0;
        for (int index = 0; index < text.length();) {
            int codePoint = text.codePointAt(index);
            length += codePoint < 0x80 ? 1 : codePoint < 0x800 ? 2 : codePoint < 0x10000 ? 3 : 4;
            index += Character.charCount(codePoint);
        }
        return length;
    }

    private void add(DocumentSession session, String text) {
        sessions.put(session.tab, session);
        session.tab.setOnCloseRequest(event -> {
            event.consume();
            if (!busy && !closing) {
                close(session, () -> {});
            }
        });
        attach(session, text);
        tabs.getTabs().add(session.tab);
        tabs.getSelectionModel().select(session.tab);
        updateChrome();
    }

    private void newDocument(String text) {
        Dialogs.password(stage, "New encrypted document", "Set a password for this document", true).ifPresent(password ->
                run("Deriving document key", () -> {
                    try {
                        Path checkpoint = recovery.allocate();
                        return new DocumentSession("Untitled " + ++untitled, null, checkpoint,
                                EncryptedFormat.createKey(password));
                    } finally {
                        Dialogs.wipe(password);
                    }
                }, session -> {
                    session.dirty = true;
                    add(session, text);
                }, this::failure));
    }

    private void chooseOpen() {
        FileChooser chooser = chooser("Open encrypted document", "SecurePad documents (*.spad)", "*.spad");
        var files = openPicker.apply(chooser, stage);
        if (files != null) {
            files.stream().map(java.io.File::toPath).forEach(pendingOpen::add);
            processOpenQueue();
        }
    }

    private void chooseImport() {
        FileChooser chooser = chooser("Import UTF-8 text", "Text files (*.txt)", "*.txt");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
        var file = chooser.showOpenDialog(stage);
        if (file != null) {
            run("Reading UTF-8 text", () -> Documents.importText(file.toPath()), this::newDocument, this::failure);
        }
    }

    private void processOpenQueue() {
        if (busy || closing || opening) {
            return;
        }
        Path path = pendingOpen.poll();
        if (path == null) {
            return;
        }
        if (path.toString().toLowerCase(Locale.ROOT).endsWith(".spad")) {
            opening = true;
            try {
                open(path, false);
            } finally {
                opening = false;
            }
        } else {
            failure(new IOException("Choose a .spad document, or use Import text for a UTF-8 file."));
            Platform.runLater(this::processOpenQueue);
        }
    }

    private void receiveActivations() {
        if (closing || opening || javafx.stage.Window.getWindows().stream().anyMatch(window ->
                window instanceof Stage dialog && dialog.getOwner() == stage && dialog.isShowing())) {
            return;
        }
        try {
            List<Path> requests = Launcher.activation.receive();
            if (!requests.isEmpty()) {
                stage.setIconified(false);
                stage.toFront();
                pendingOpen.addAll(requests);
                processOpenQueue();
            }
        } catch (IOException failure) {
            activations.stop();
            failure(failure);
        }
    }

    private void chooseRecovery() {
        run("Looking for encrypted recovery", recovery::list, paths -> {
            List<Path> available = paths.stream().filter(path -> sessions.values().stream()
                    .noneMatch(session -> session.recovery.equals(path))).toList();
            if (available.isEmpty()) {
                Dialogs.error(stage, "Encrypted recovery", "There are no recovery copies available.");
                return;
            }
            Dialogs.recover(stage, available).ifPresent(path -> open(path, true));
        }, this::failure);
    }

    private void open(Path requested, boolean recovered) {
        Path path = requested.toAbsolutePath().normalize();
        for (DocumentSession session : sessions.values()) {
            if (path.equals(session.path) || path.equals(session.recovery)) {
                tabs.getSelectionModel().select(session.tab);
                unlock(session);
                Platform.runLater(this::processOpenQueue);
                return;
            }
        }
        promptOpen(path, recovered ? "Encrypted recovery copy" : displayName(path), opened -> {
            DocumentSession session = new DocumentSession(recovered ? "Recovered document" : displayName(path),
                    recovered ? null : path, opened.recovery(), opened.key());
            session.savedVersion = recovered ? null : opened.version();
            session.dirty = recovered;
            session.checkpoint = recovered;
            session.recoveredRevision = recovered ? 0 : -1;
            add(session, opened.text());
            if (!recovered) {
                remember(path);
            }
        }, recovered ? path : null, true);
    }

    private record Opened(EncryptedFormat.Key key, String text, Path recovery, Documents.Version version) {}

    private void promptOpen(Path path, String name, Consumer<Opened> accept, Path checkpoint, boolean queue) {
        var password = Dialogs.password(stage, "Unlock document", name, false);
        if (password.isEmpty()) {
            if (queue) {
                Platform.runLater(this::processOpenQueue);
            }
            return;
        }
        run("Authenticating document", () -> {
            try {
                Path recoveredPath = checkpoint == null ? recovery.allocate() : checkpoint;
                byte[] ciphertext = Documents.readEncrypted(path);
                var opened = EncryptedFormat.open(ciphertext, password.get());
                try {
                    return new Opened(opened.key(), Documents.decode(opened.plaintext()), recoveredPath, Documents.version(ciphertext));
                } catch (IOException | RuntimeException failure) {
                    opened.key().close();
                    throw failure;
                }
            } finally {
                Dialogs.wipe(password.get());
            }
        }, accept, error -> {
            if (error instanceof AEADBadTagException) {
                if (Dialogs.confirm(stage, "Could not unlock", name,
                        "The password is incorrect or the document was modified.", "Try again")) {
                    promptOpen(path, name, accept, checkpoint, queue);
                }
            } else {
                failure(error);
            }
        });
    }

    private void unlock(DocumentSession session) {
        if (!session.locked()) {
            return;
        }
        Path source = session.checkpoint ? session.recovery : session.path;
        promptOpen(source, session.name, opened -> {
            session.key = opened.key();
            if (!session.checkpoint) {
                session.savedVersion = opened.version();
            }
            attach(session, opened.text());
            updateChrome();
        }, session.recovery, false);
    }

    private void saveSelected(boolean saveAs) {
        withDocument(session -> save(session, saveAs, false, () -> {}, () -> {}));
    }

    private void save(DocumentSession session, boolean saveAs, boolean closeAfter, Runnable done, Runnable cancelled) {
        if (session.locked()) {
            unlock(session);
            cancelled.run();
            return;
        }
        Path target = saveAs || session.path == null ? chooseSave(session.name, true) : session.path;
        if (target == null || !available(target, session)) {
            cancelled.run();
            return;
        }
        saveTo(session, target, closeAfter, done, cancelled);
    }

    private void saveTo(DocumentSession session, Path target, boolean closeAfter, Runnable done, Runnable cancelled) {
        String text = session.editor.getText();
        long revision = session.revision;
        EncryptedFormat.Key key = session.key;
        boolean sameTarget = target.equals(session.path);
        Documents.Version savedVersion = session.savedVersion;
        run("Encrypting document", closeAfter, () -> {
            Documents.Version expected = sameTarget ? savedVersion : Documents.version(target);
            Documents.Version written = Documents.saveChecked(target, text, key, expected);
            return new SaveResult(written, removeRecovery(session));
        }, saved -> {
            session.path = target;
            session.savedVersion = saved.version();
            session.name = displayName(target);
            session.dirty = session.revision != revision;
            session.checkpoint = !saved.recoveryRemoved();
            session.recoveredRevision = -1;
            session.updateTitle();
            updateChrome();
            reportCleanup(saved.recoveryRemoved());
            remember(target);
            done.run();
        }, error -> { failure(error); cancelled.run(); });
    }

    private record SaveResult(Documents.Version version, boolean recoveryRemoved) {}

    private boolean removeRecovery(DocumentSession session) {
        try {
            Files.deleteIfExists(session.recovery);
            return true;
        } catch (IOException failure) {
            return false;
        }
    }

    private void reportCleanup(boolean removed) {
        if (!removed) {
            Dialogs.error(stage, "Encrypted copy retained",
                    "SecurePad could not remove the previous encrypted recovery copy. You can remove it through File → Encrypted recovery after closing this tab.");
        }
    }

    private void rename() {
        withDocument(session -> {
            if (session.locked()) {
                unlock(session);
                return;
            }
            Dialog<String> dialog = Dialogs.create(stage, "Rename document", "Enter a new document name");
            TextField name = new TextField(session.name);
            name.setAccessibleText("New document name");
            dialog.getDialogPane().setContent(name);
            ButtonType rename = new ButtonType("Rename", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().addAll(rename, ButtonType.CANCEL);
            dialog.setResultConverter(button -> button == rename ? name.getText().strip() : null);
            dialog.showAndWait().ifPresent(proposed -> renameTo(session, proposed));
        });
    }

    private void renameTo(DocumentSession session, String proposed) {
        String name = proposed.toLowerCase(Locale.ROOT).endsWith(".spad")
                ? proposed.substring(0, proposed.length() - 5).strip() : proposed;
        if (name.isBlank() || name.equals(".") || name.equals("..") || name.matches(".*[<>:\"/\\\\|?*].*")
                || name.codePoints().anyMatch(Character::isISOControl)) {
            failure(new IOException("Enter a valid Windows file name."));
            return;
        }
        if (session.path == null) {
            session.name = name;
            session.updateTitle();
            updateChrome();
            return;
        }
        Path target = session.path.resolveSibling(name + ".spad");
        if (target.toString().equals(session.path.toString()) || !available(target, session)) {
            return;
        }
        run("Renaming encrypted document", () -> {
            Documents.requireVersion(session.path, session.savedVersion);
            return Files.move(session.path, target);
        }, moved -> {
            session.path = moved;
            session.name = displayName(moved);
            session.updateTitle();
            updateChrome();
        }, this::failure);
    }

    private boolean available(Path target, DocumentSession owner) {
        boolean used = sessions.values().stream().anyMatch(session -> session != owner
                && (target.equals(session.path) || target.equals(session.recovery)));
        boolean recoveryTarget = target.startsWith(dataDirectory().resolve("recovery").toAbsolutePath().normalize());
        if (used || recoveryTarget) {
            failure(new IOException("Choose a location outside encrypted recovery and different from other open documents."));
            return false;
        }
        return true;
    }

    private void changePassword() {
        withDocument(session -> {
            if (session.locked()) {
                unlock(session);
                return;
            }
            Path target = session.path == null ? chooseSave(session.name, true) : session.path;
            if (target == null || !available(target, session)) {
                return;
            }
            Dialogs.password(stage, "Change password", "Set a new password and save this document", true)
                    .ifPresent(password -> {
                        String text = session.editor.getText();
                        run("Rotating encryption key", () -> {
                            EncryptedFormat.Key key = null;
                            try {
                                Documents.Version expected = target.equals(session.path)
                                        ? session.savedVersion : Documents.version(target);
                                key = EncryptedFormat.createKey(password);
                                Documents.Version written = Documents.saveChecked(target, text, key, expected);
                                return new Rotation(key, written, removeRecovery(session));
                            } catch (Exception failure) {
                                if (key != null) {
                                    key.close();
                                }
                                throw failure;
                            } finally {
                                Dialogs.wipe(password);
                            }
                        }, rotation -> {
                            session.key.close();
                            session.key = rotation.key();
                            session.savedVersion = rotation.version();
                            session.path = target;
                            session.name = displayName(target);
                            session.dirty = false;
                            session.checkpoint = !rotation.recoveryRemoved();
                            session.recoveredRevision = -1;
                            session.updateTitle();
                            updateChrome();
                            reportCleanup(rotation.recoveryRemoved());
                        }, this::failure);
                    });
        });
    }

    private record Rotation(EncryptedFormat.Key key, Documents.Version version, boolean recoveryRemoved) {}

    private void export() {
        withDocument(session -> {
            if (session.locked() || !Dialogs.confirm(stage, "Export plaintext", "This copy will be readable",
                    "Anyone with access to the exported file can read its contents.", "Export plaintext")) {
                return;
            }
            Path target = chooseSave(session.name, false);
            if (target != null) {
                String text = session.editor.getText();
                run("Exporting plaintext", () -> {
                    Documents.exportText(target, text);
                    return target;
                }, ignored -> {}, this::failure);
            }
        });
    }

    private Path chooseSave(String name, boolean encrypted) {
        String extension = encrypted ? ".spad" : ".txt";
        FileChooser chooser = chooser(encrypted ? "Save encrypted document" : "Export plaintext",
                encrypted ? "SecurePad documents (*.spad)" : "UTF-8 text (*.txt)", "*" + extension);
        chooser.setInitialFileName(name + extension);
        var file = savePicker.apply(chooser, stage);
        if (file == null) {
            return null;
        }
        Path path = file.toPath().toAbsolutePath().normalize();
        if (!path.toString().toLowerCase(Locale.ROOT).endsWith(extension)) {
            path = path.resolveSibling(path.getFileName() + extension);
            if (Files.exists(path) && !Dialogs.confirm(stage, "Replace existing file", displayName(path),
                    "The existing file will be replaced.", "Replace file")) {
                return null;
            }
        }
        return path;
    }

    private static FileChooser chooser(String title, String description, String pattern) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(description, pattern));
        return chooser;
    }

    private static String displayName(Path file) {
        return file.getFileName().toString().replaceFirst("(?i)\\.spad$", "");
    }

    private void closeNext(ArrayDeque<DocumentSession> remaining) {
        if (remaining.isEmpty()) {
            housekeeping.stop();
            worker.shutdown();
            stage.hide();
            Platform.exit();
            return;
        }
        close(remaining.remove(), () -> closeNext(remaining));
    }

    private void close(DocumentSession session, Runnable done) {
        if (!session.dirty) {
            finishClose(session, done);
            return;
        }
        if (session.locked()) {
            Dialogs.choice(stage, "Close " + session.name, "This document has unsaved edits",
                    "Keep the encrypted copy for recovery or discard the unsaved edits.", "Keep recovery", "Discard")
                    .ifPresentOrElse(choice -> {
                        if (choice.equals("Keep recovery")) {
                            remove(session);
                            done.run();
                        } else {
                            finishClose(session, done);
                        }
                    }, () -> closing = false);
            return;
        }
        Dialogs.choice(stage, "Close " + session.name, "This document has unsaved edits",
                "Save the encrypted document before closing?", "Save", "Discard")
                .ifPresentOrElse(choice -> {
                    if (choice.equals("Save")) {
                        save(session, false, true, () -> { remove(session); done.run(); }, () -> closing = false);
                    } else {
                        finishClose(session, done);
                    }
                }, () -> closing = false);
    }

    private void finishClose(DocumentSession session, Runnable done) {
        if (removeRecovery(session)) {
            remove(session);
            done.run();
        } else {
            reportCleanup(false);
            closing = false;
        }
    }

    private void remove(DocumentSession session) {
        sessions.remove(session.tab);
        tabs.getTabs().remove(session.tab);
        session.release();
        session.tab.setContent(null);
        updateChrome();
    }

    private void maintainSecurity() {
        if ("System".equals(settings.theme())) {
            applyTheme();
        }
        if (settings.session() && windows.locked()) {
            pendingLock = true;
        }
        if (settings.idle() > 0 && System.nanoTime() - lastInput >= TimeUnit.MINUTES.toNanos(settings.idle())) {
            pendingLock = true;
        }
        if (busy || closing || javafx.stage.Window.getWindows().stream().anyMatch(window ->
                window instanceof Stage && window != stage && window.isShowing())) {
            return;
        }
        if (pendingLock) {
            pendingLock = false;
            lockAll(sessions.values(), true);
        } else if (System.nanoTime() >= nextRecovery) {
            nextRecovery = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            if (settings.autosave()) {
                snapshot(sessions.values(), false, true);
            }
        }
    }

    private void requestAutomaticLock() {
        pendingLock = true;
        maintainSecurity();
    }

    private void lockAll(Iterable<DocumentSession> targets, boolean automatic) {
        snapshot(targets, true, automatic);
    }

    private record Snapshot(DocumentSession session, String text, long revision, EncryptedFormat.Key key) {}
    private record SnapshotResult(List<Snapshot> completed, int failures) {}

    private void snapshot(Iterable<DocumentSession> targets, boolean lock, boolean automatic) {
        List<Snapshot> copies = new ArrayList<>();
        for (DocumentSession session : targets) {
            if (session.locked()) {
                continue;
            }
            if (session.dirty && (lock || !session.checkpoint || session.recoveredRevision != session.revision)) {
                copies.add(new Snapshot(session, session.editor.getText(), session.revision, session.key));
            } else if (lock) {
                markLocked(session);
            }
        }
        updateChrome();
        if (copies.isEmpty()) {
            return;
        }
        run(lock ? "Protecting unsaved edits" : "Saving encrypted recovery", lock, () -> {
            List<Snapshot> completed = new ArrayList<>();
            int failures = 0;
            for (Snapshot copy : copies) {
                try {
                    Documents.save(copy.session().recovery, copy.text(), copy.key());
                    completed.add(copy);
                } catch (IOException | java.security.GeneralSecurityException failure) {
                    failures++;
                }
            }
            return new SnapshotResult(completed, failures);
        }, result -> {
            for (Snapshot copy : result.completed()) {
                DocumentSession session = copy.session();
                session.checkpoint = true;
                session.recoveredRevision = copy.revision();
                if (lock) {
                    markLocked(session);
                }
            }
            updateChrome();
            if (result.failures() > 0) {
                if (automatic) {
                    pendingLock = false;
                    lastInput = System.nanoTime();
                    status.setText(lock ? "Lock incomplete  •  Could not protect unsaved edits" : "Encrypted recovery could not be saved");
                } else {
                    Dialogs.error(stage, "Lock incomplete", "Some unsaved documents could not be protected and remain unlocked.");
                }
            }
        }, this::failure);
    }

    private void markLocked(DocumentSession session) {
        boolean clean = !session.dirty;
        if (clean) {
            session.checkpoint = false;
        }
        session.release();
        hideFind();
        if (settings.clipboard()) {
            Clipboard.getSystemClipboard().clear();
        }
        VBox card = new VBox(14, Brand.mark(true), styled("Document locked", "locked-title"),
                styled("Unlock with the document password to continue.", "muted"),
                action("Unlock document", "lock", () -> unlock(session)));
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("locked-card");
        session.tab.setContent(card);
        session.updateTitle();
    }

    private <T> void run(String label, Callable<T> callable, Consumer<T> success, Consumer<Throwable> onFailure) {
        run(label, true, callable, success, onFailure);
    }

    private <T> void run(String label, boolean blockEditing, Callable<T> callable,
                         Consumer<T> success, Consumer<Throwable> onFailure) {
        busy = true;
        blocking = blockEditing;
        operation.setText(label + "…");
        if (blockEditing) {
            root.getTop().setDisable(true);
            workspace.setDisable(true);
        }
        updateChrome();
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return callable.call();
            }
        };
        task.setOnSucceeded(event -> {
            finished();
            success.accept(task.getValue());
            Platform.runLater(this::resumeWork);
        });
        task.setOnFailed(event -> {
            finished();
            onFailure.accept(task.getException());
            Platform.runLater(this::resumeWork);
        });
        worker.execute(task);
    }

    private void finished() {
        busy = false;
        if (blocking) {
            blocking = false;
            root.getTop().setDisable(false);
            workspace.setDisable(false);
        }
        updateChrome();
    }

    private void resumeWork() {
        if (pendingLock) {
            maintainSecurity();
        }
        processOpenQueue();
    }

    private void failure(Throwable failure) {
        String detail = failure instanceof IOException && failure.getMessage() != null
                && failure.getClass() == IOException.class
                ? failure.getMessage() : "Check the file, permissions, and available disk space, then try again.";
        Dialogs.error(stage, "SecurePad could not complete that action", detail);
    }

    private void showFind(boolean replace) {
        DocumentSession session = selected();
        if (session == null || session.locked()) {
            return;
        }
        visible(findPanel, true);
        visible(replaceBar, replace);
        query.requestFocus();
        query.selectAll();
    }

    private void hideFind() {
        if (findPanel != null) {
            visible(findPanel, false);
        }
        query.clear();
        replacement.clear();
        match.setText("");
    }

    private void findNext() {
        withEditor(editor -> {
            String value = query.getText();
            if (value.isEmpty()) {
                match.setText("Enter text");
                return;
            }
            String text = editor.getText();
            int start = text.indexOf(value, editor.getSelection().getEnd());
            if (start < 0) {
                start = text.indexOf(value);
            }
            match.setText(start < 0 ? "No matches" : "");
            if (start >= 0) {
                editor.selectRange(start, start + value.length());
            }
        });
    }

    private void replaceOne() {
        withEditor(editor -> {
            if (!query.getText().isEmpty() && editor.getSelectedText().equals(query.getText())) {
                editor.replaceSelection(replacement.getText());
            }
            findNext();
        });
    }

    private void replaceAll() {
        withEditor(editor -> {
            String needle = query.getText();
            if (needle.isEmpty()) {
                return;
            }
            String text = editor.getText();
            String value = replacement.getText();
            int count = 0;
            for (int hit = text.indexOf(needle); hit >= 0; hit = text.indexOf(needle, hit + needle.length())) {
                count++;
            }
            long size = text.length() + (long) count * (value.length() - needle.length());
            if (size > EncryptedFormat.MAX_TEXT_BYTES) {
                match.setText("Result exceeds document limit");
                return;
            }
            if (count > 0) {
                editor.replaceText(0, text.length(), text.replace(needle, value));
            }
            match.setText(count == 0 ? "No matches" : count + " replaced");
        });
    }

    private void toggleDirection() {
        withDocument(session -> {
            session.rightToLeft = !session.rightToLeft;
            if (!session.locked()) {
                applyEditorSettings(session, session.editor);
            }
        });
    }

    private void editorShortcut(KeyEvent event) {
        if (blocking || closing || !event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
            return;
        }
        KeyCode key = event.getCode();
        if (key == KeyCode.TAB) {
            cycleTab(event.isShiftDown() ? -1 : 1);
            event.consume();
        } else if (key == KeyCode.PLUS || key == KeyCode.ADD
                || (event.isShiftDown() && key == KeyCode.EQUALS)) {
            zoom(1);
            event.consume();
        }
    }

    private void zoom(int direction) {
        font = direction == 0 ? 17 : Math.clamp(font + direction, 10, 44);
        refreshEditors();
    }

    private void refreshEditors() {
        sessions.values().stream().filter(session -> !session.locked())
                .forEach(session -> applyEditorSettings(session, session.editor));
        updateMetrics();
    }

    private void applyEditorSettings(DocumentSession session, TextArea editor) {
        editor.setWrapText(wrap);
        editor.setStyle("-fx-font-size: " + font + "px;");
        editor.setNodeOrientation(session.rightToLeft ? NodeOrientation.RIGHT_TO_LEFT : NodeOrientation.LEFT_TO_RIGHT);
    }

    private void nextTab() {
        cycleTab(1);
    }

    private void cycleTab(int step) {
        if (!tabs.getTabs().isEmpty()) {
            int next = Math.floorMod(tabs.getSelectionModel().getSelectedIndex() + step, tabs.getTabs().size());
            tabs.getSelectionModel().select(next);
        }
    }

    private void applyTheme() {
        boolean light = "Light".equals(settings.theme())
                || ("System".equals(settings.theme()) && systemTheme.light());
        String theme = light ? "light" : "dark";
        if (!root.getStyleClass().contains(theme)) {
            root.getStyleClass().setAll("root", "securepad", theme);
        }
    }

    private void showSettings() {
        SettingsDialog.show(stage, settings, windows.supported()).ifPresent(updated -> {
            try {
                settings.save(updated.theme(), updated.font(), updated.wrap(), updated.idle(), updated.minimize(),
                        updated.autosave(), updated.clipboard(), updated.session());
                settings.history(updated.history());
                settings.shortcuts(updated.open(), updated.find(), updated.save());
                font = settings.font();
                wrap = settings.wrap();
                ((VBox) root.getTop()).getChildren().set(1, menus());
                Node refreshed = welcome();
                workspace.getChildren().set(0, refreshed);
                welcome = refreshed;
                applyTheme();
                refreshEditors();
                updateChrome();
            } catch (java.util.prefs.BackingStoreException failure) {
                Dialogs.error(stage, "Settings could not be saved", "Check access to your user preferences.");
            }
        });
    }

    @Override
    public void stop() {
        sessions.values().forEach(DocumentSession::release);
        worker.shutdown();
    }
}
