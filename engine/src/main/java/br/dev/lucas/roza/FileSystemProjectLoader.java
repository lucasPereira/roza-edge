package br.dev.lucas.roza;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class FileSystemProjectLoader implements ProjectLoader {
    private final Path root;
    private final FileSystemProjectLoaderWatcher watcher;

    public FileSystemProjectLoader(Path root) {
        this(root, new FileSystemProjectLoaderWatcher() {});
    }

    public FileSystemProjectLoader(Path root, FileSystemProjectLoaderWatcher watcher) {
        this.root = root.toAbsolutePath().normalize();
        this.watcher = Objects.requireNonNull(watcher);
    }

    @Override
    public LoadedProject load() {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("The project root must be a directory.");
        }
        watcher.onIndexingStarted(root);
        Set<Path> files = new HashSet<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Path relative = root.relativize(file);
                    if (!attributes.isRegularFile() && !attributes.isSymbolicLink()) {
                        throw new IOException("Unsupported file type: %s".formatted(relative));
                    }
                    files.add(relative);
                    watcher.onFileIndexed(relative, files.size());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not index the project: %s".formatted(exception.getMessage()), exception);
        }
        LoadedProject project = new LoadedProject(root, files);
        watcher.onIndexingCompleted(files.size());
        return project;
    }
}
