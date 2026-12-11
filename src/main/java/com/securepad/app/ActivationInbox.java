package com.securepad.app;

import com.securepad.storage.PrivateFiles;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

final class ActivationInbox implements AutoCloseable {
    private final Path directory;
    private final FileChannel channel;
    private FileLock ownership;
    private boolean queued;

    ActivationInbox(Path data) throws IOException {
        Files.createDirectories(data);
        directory = data.resolve("activation");
        try {
            Files.createDirectory(directory, PrivateFiles.permissions(true));
            PrivateFiles.setPrivateWindowsOwner(directory);
        } catch (FileAlreadyExistsException existing) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw existing;
            }
        }
        PrivateFiles.requirePrivateWindowsAcl(directory);
        channel = FileChannel.open(directory.resolve("instance.lock"),
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS),
                PrivateFiles.permissions(false));
    }

    boolean claimOrForward(List<Path> paths) throws IOException, InterruptedException {
        ownership = channel.tryLock();
        if (ownership != null || paths.isEmpty()) {
            return ownership != null;
        }
        Path request = publish(paths);
        queued = true;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (Files.exists(request) && System.nanoTime() < deadline) {
            Thread.sleep(100);
            ownership = channel.tryLock();
            if (ownership != null) {
                return true;
            }
        }
        return false;
    }

    boolean queued() {
        return queued;
    }

    private Path publish(List<Path> paths) throws IOException {
        Path draft = Files.createTempFile(directory, "activation-", ".tmp", PrivateFiles.permissions(false));
        try {
            Files.write(draft, paths.stream().map(Path::toString).toList());
            Path request = draft.resolveSibling(draft.getFileName() + ".ready");
            return Files.move(draft, request, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(draft);
        }
    }

    List<Path> receive() throws IOException {
        List<Path> paths = new ArrayList<>();
        try (var requests = Files.newDirectoryStream(directory, "*.ready")) {
            for (Path request : requests) {
                if (Files.isRegularFile(request, LinkOption.NOFOLLOW_LINKS) && Files.size(request) <= 1024 * 1024) {
                    var batch = Files.readAllLines(request).stream().filter(line -> !line.isEmpty())
                            .map(Path::of).filter(Path::isAbsolute).toList();
                    paths.addAll(batch);
                }
                Files.deleteIfExists(request);
            }
        }
        return paths;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
