package com.securepad.document;

import com.securepad.crypto.EncryptedFormat;
import com.securepad.storage.Documents;
import java.nio.file.Path;
import javafx.scene.control.Tab;
import javafx.scene.control.TextArea;

public final class DocumentSession {
    public final Tab tab = new Tab();
    public final Path recovery;
    public Path path;
    public Documents.Version savedVersion;
    public String name;
    public EncryptedFormat.Key key;
    public TextArea editor;
    public boolean dirty;
    public boolean checkpoint;
    public boolean rightToLeft;
    public long revision;
    public long recoveredRevision = -1;

    public DocumentSession(String name, Path path, Path recovery, EncryptedFormat.Key key) {
        this.name = name;
        this.path = path;
        this.recovery = recovery;
        this.key = key;
    }

    public boolean locked() {
        return key == null;
    }

    public void release() {
        if (key != null) {
            key.close();
            key = null;
        }
        if (editor != null) {
            TextArea released = editor;
            editor = null;
            released.clear();
        }
    }

    public void updateTitle() {
        tab.setText(name + (dirty ? "  •" : "") + (locked() ? "  [Locked]" : ""));
    }
}
