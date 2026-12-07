package com.securepad.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public final class Recovery {
    private final Path directory;

    public Recovery(Path directory) {
        this.directory = directory;
    }

    public Path allocate() throws IOException {
        Files.createDirectories(directory);
        return directory.resolve(UUID.randomUUID() + ".spad");
    }

    public List<Path> list() throws IOException {
        Files.createDirectories(directory);
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString()
                            .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.spad"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        }
    }
}
