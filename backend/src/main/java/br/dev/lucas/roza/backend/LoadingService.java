package br.dev.lucas.roza.backend;

import static org.springframework.http.HttpStatus.CONFLICT;

import br.dev.lucas.roza.FileSystemProjectLoader;
import br.dev.lucas.roza.GitProjectLoader;
import br.dev.lucas.roza.LoadedProject;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
final class LoadingService {
    private final WorkspaceStore store;
    private final TaskExecutor executor;
    private final Map<UUID, LoadingProgress> attempts = new HashMap<>();

    LoadingService(WorkspaceStore store, @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.store = store;
        this.executor = executor;
    }

    synchronized LoadingStatus status(UUID id) throws IOException {
        LoadingProgress attempt = attempts.get(id);
        if (attempt != null) {
            LoadingStatus status = attempt.status();
            if (attempt.restarting() && status.status() == LoadingStatus.State.FAILED) {
                return LoadingStatus.failed(status.error(), status.details(), store.result(id));
            }
            return status;
        }
        if (store.get(id).lastCompletedStage() != null) {
            return LoadingStatus.completed(store.result(id));
        }
        if (Files.exists(store.project(id))) {
            return LoadingStatus.failed(
                    "Loading was interrupted.", "No completed result was saved. Retry or change the source.", null);
        }
        return LoadingStatus.pending();
    }

    synchronized void delete(UUID id) throws IOException {
        ensureIdle(id);
        store.delete(id);
        attempts.remove(id);
    }

    void upload(UUID id, Instant restartOf, String directoryName, List<String> paths, List<MultipartFile> files)
            throws IOException {
        LoadingProgress progress = begin(id, restartOf, "Saving uploaded files");
        try {
            Path root = store.resetInput(id, progress.restarting());
            ProjectFiles.upload(root, paths, files, progress);
            executor.execute(() -> run(id, progress, () -> {
                LoadedProject loaded = new FileSystemProjectLoader(root, progress).load();
                return index(id, progress, loaded, ProjectSource.upload(directoryName));
            }));
        } catch (IOException | RuntimeException exception) {
            fail(id, progress, "Could not save the upload.", exception.getMessage());
            throw exception;
        }
    }

    void git(UUID id, Instant restartOf, URI repository, String revision) throws IOException {
        LoadingProgress progress = begin(id, restartOf, "Cloning repository");
        try {
            executor.execute(() -> run(id, progress, () -> {
                Path root = store.resetInput(id, progress.restarting());
                LoadedProject loaded = new GitProjectLoader(repository, root, revision, progress).load();
                ProjectSource source = ProjectSource.git(repository, revision, progress.resolvedCommit());
                return index(id, progress, loaded, source);
            }));
        } catch (RuntimeException exception) {
            fail(id, progress, "Could not start loading.", exception.getMessage());
            throw exception;
        }
    }

    private LoadingResult index(UUID id, LoadingProgress progress, LoadedProject loaded, ProjectSource source)
            throws IOException {
        LoadedProject retained = store.retainIndexedFiles(id, loaded, progress.restarting());
        return ProjectFiles.index(retained, source, progress);
    }

    private synchronized LoadingProgress begin(UUID id, Instant restartOf, String operation) throws IOException {
        ensureIdle(id);
        boolean loaded = store.get(id).lastCompletedStage() != null;
        if (loaded && restartOf == null) {
            throw new ResponseStatusException(
                    CONFLICT, "This project is already loaded. Restart Loading to change the input.");
        }
        if (restartOf != null && (!loaded || !store.result(id).completedAt().equals(restartOf))) {
            throw new ResponseStatusException(
                    CONFLICT, "The saved project has changed. Refresh the refactoring and try again.");
        }
        LoadingProgress progress = new LoadingProgress(operation, restartOf);
        attempts.put(id, progress);
        return progress;
    }

    private void ensureIdle(UUID id) {
        LoadingProgress attempt = attempts.get(id);
        if (attempt != null && attempt.status().status() == LoadingStatus.State.RUNNING) {
            throw new ResponseStatusException(CONFLICT, "This project is still loading.");
        }
    }

    private void run(UUID id, LoadingProgress progress, Load load) {
        try {
            LoadingResult result = load.execute();
            progress.update("Saving the loading result", null, null);
            store.complete(id, result, progress.restarting());
            synchronized (this) {
                attempts.remove(id);
            }
        } catch (IllegalArgumentException exception) {
            fail(
                    id,
                    progress,
                    exception.getMessage(),
                    "Operation: %s".formatted(progress.status().operation()));
        } catch (IOException | RuntimeException exception) {
            fail(id, progress, "%s failed.".formatted(progress.status().operation()), exception.getMessage());
        }
    }

    private void fail(UUID id, LoadingProgress progress, String reason, String details) {
        store.discardInput(id);
        progress.fail(reason, details);
    }

    @FunctionalInterface
    private interface Load {
        LoadingResult execute() throws IOException;
    }
}
