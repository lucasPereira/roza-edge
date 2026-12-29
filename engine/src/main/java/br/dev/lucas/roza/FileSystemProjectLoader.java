package br.dev.lucas.roza;

import br.dev.lucas.roza.internal.loading.ProjectIndexer;
import java.nio.file.Path;
import java.util.Objects;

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
        return ProjectIndexer.fromDirectory(root, watcher);
    }
}
