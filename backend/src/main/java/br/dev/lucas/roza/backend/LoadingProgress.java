package br.dev.lucas.roza.backend;

import br.dev.lucas.roza.GitProjectLoaderWatcher;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;

final class LoadingProgress implements GitProjectLoaderWatcher {
    private final Instant restartOf;
    private volatile LoadingStatus status;
    private String resolvedCommit;
    private long submodules;

    LoadingProgress(String operation, Instant restartOf) {
        this.restartOf = restartOf;
        update(operation, null, null);
    }

    boolean restarting() {
        return restartOf != null;
    }

    Instant completionTime() {
        Instant now = Instant.now();
        return restarting() && !now.isAfter(restartOf) ? restartOf.plusNanos(1) : now;
    }

    LoadingStatus status() {
        return status;
    }

    String resolvedCommit() {
        return resolvedCommit;
    }

    void update(String operation, Long completed, Long total) {
        status = LoadingStatus.running(operation, completed, total);
    }

    void fail(String reason, String details) {
        status = LoadingStatus.failed(reason, details, null);
    }

    @Override
    public void onCloningStarted(URI repository) {
        update("Cloning repository", null, null);
    }

    @Override
    public void onCheckoutStarted(String revision) {
        update("Checking out %s".formatted(revision), null, null);
    }

    @Override
    public void onCheckoutCompleted(String commit) {
        resolvedCommit = commit;
    }

    @Override
    public void onSubmoduleInitializationStarted() {
        update("Initializing submodules", 0L, null);
    }

    @Override
    public void onSubmoduleInitialized(Path path) {
        update("Initializing submodules", ++submodules, null);
    }

    @Override
    public void onIndexingStarted(Path root) {
        update("Indexing files", 0L, null);
    }

    @Override
    public void onFileIndexed(Path file, long indexedFiles) {
        update("Indexing files", indexedFiles, null);
    }
}
