package br.dev.lucas.roza;

import java.nio.file.Path;

public interface FileSystemProjectLoaderWatcher {
    default void onIndexingStarted(Path root) {}

    default void onFileIndexed(Path file, long indexedFiles) {}

    default void onIndexingCompleted(long totalFiles) {}
}
