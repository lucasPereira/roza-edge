package br.dev.lucas.roza.backend;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import br.dev.lucas.roza.LoadedProject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
final class WorkspaceStore {
    private static final Logger LOG = LoggerFactory.getLogger(WorkspaceStore.class);
    private final Path root;
    private final ObjectMapper mapper;

    WorkspaceStore(@Value("${roza.workspaces}") Path root, ObjectMapper mapper) throws IOException {
        this.root = Files.createDirectories(root.toAbsolutePath().normalize());
        this.mapper = mapper;
        // No loading jobs survive a backend restart. Recover saved projects before
        // removing any abandoned uploads or checkouts.
        for (Refactoring refactoring : list()) {
            discardInput(refactoring.id());
        }
    }

    synchronized List<Refactoring> list() throws IOException {
        List<Refactoring> refactorings = new ArrayList<>();
        try (Stream<Path> entries = Files.list(root)) {
            for (Path entry : entries.toList()) {
                if (!Files.isDirectory(entry, NOFOLLOW_LINKS)) {
                    continue;
                }
                try {
                    UUID id = UUID.fromString(entry.getFileName().toString());
                    if (workspace(id).equals(entry)) {
                        refactorings.add(get(id));
                    }
                } catch (IllegalArgumentException | IOException | ResponseStatusException exception) {
                    LOG.warn("Skipping unreadable workspace {}", entry.getFileName());
                }
            }
        }
        refactorings.sort(Comparator.comparing(Refactoring::updatedAt).reversed());
        return refactorings;
    }

    synchronized Refactoring create(String name) throws IOException {
        Refactoring refactoring = Refactoring.create(name);
        Path directory = Files.createDirectory(workspace(refactoring.id()));
        Files.createDirectory(directory.resolve("stages"));
        return save(refactoring);
    }

    synchronized Refactoring get(UUID id) throws IOException {
        Path directory = workspace(id);
        Path metadata = directory.resolve("refactoring.json");
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS) || !Files.isRegularFile(metadata, NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(NOT_FOUND, "Refactoring not found.");
        }
        restoreInterruptedReplacement(id);
        Refactoring refactoring = read(metadata, Refactoring.class);
        if (refactoring == null
                || !id.equals(refactoring.id())
                || refactoring.version() != 1
                || refactoring.name() == null
                || refactoring.name().isBlank()
                || refactoring.createdAt() == null
                || refactoring.updatedAt() == null) {
            throw new IOException("Invalid workspace metadata.");
        }
        return refactoring;
    }

    synchronized Refactoring rename(UUID id, String name) throws IOException {
        return save(get(id).rename(name));
    }

    synchronized void delete(UUID id) throws IOException {
        get(id);
        FileSystemUtils.deleteRecursively(workspace(id));
    }

    Path project(UUID id) {
        return workspace(id).resolve("project");
    }

    private Path incoming(UUID id) {
        return workspace(id).resolve(".loading");
    }

    private Path source(UUID id) {
        return workspace(id).resolve(".source");
    }

    Path resetInput(UUID id, boolean restarting) throws IOException {
        Path stages = workspace(id).resolve("stages");
        if (!Files.isDirectory(stages, NOFOLLOW_LINKS)) {
            Files.createDirectory(stages);
        }
        Path project = restarting ? incoming(id) : project(id);
        FileSystemUtils.deleteRecursively(project);
        Files.createDirectory(project);
        FileSystemUtils.deleteRecursively(source(id));
        return Files.createDirectory(source(id));
    }

    LoadedProject retainIndexedFiles(UUID id, LoadedProject loaded, boolean restarting) throws IOException {
        Path destination = restarting ? incoming(id) : project(id);
        for (Path relative : loaded.files()) {
            Path target = destination.resolve(relative);
            Files.createDirectories(target.getParent());
            Files.move(loaded.root().resolve(relative), target);
        }
        FileSystemUtils.deleteRecursively(source(id));
        return new LoadedProject(destination, loaded.files());
    }

    void discardInput(UUID id) {
        try {
            FileSystemUtils.deleteRecursively(source(id));
            FileSystemUtils.deleteRecursively(incoming(id));
        } catch (IOException exception) {
            LOG.warn("Could not remove the temporary project for {}", id, exception);
        }
    }

    void complete(UUID id, LoadingResult result, boolean restarting) throws IOException {
        if (restarting) {
            replace(id, result);
            discardInput(id);
        } else {
            write(loadingPath(id), result);
            synchronized (this) {
                save(get(id).completeLoading());
            }
        }
    }

    private synchronized void replace(UUID id, LoadingResult result) throws IOException {
        Refactoring current = get(id);
        Path manifest = loadingPath(id);
        Path backup = Files.createDirectory(workspace(id).resolve(".previous"));
        try {
            Files.move(manifest, backup.resolve("loading.json"), ATOMIC_MOVE);
            Files.move(project(id), backup.resolve("project"), ATOMIC_MOVE);
            Files.move(incoming(id), project(id), ATOMIC_MOVE);
            write(manifest, result);
            write(backup.resolve("refactoring.json"), current);
            save(current.completeLoading());
            // The backup marks an uncommitted replacement until this rename succeeds.
            Files.move(backup, incoming(id), ATOMIC_MOVE);
        } catch (IOException | RuntimeException exception) {
            restoreInterruptedReplacement(id);
            throw exception;
        }
    }

    private void restoreInterruptedReplacement(UUID id) throws IOException {
        Path backup = workspace(id).resolve(".previous");
        if (!Files.isDirectory(backup, NOFOLLOW_LINKS)) {
            return;
        }
        Path original = backup.resolve("project");
        if (Files.exists(original, NOFOLLOW_LINKS)) {
            if (Files.exists(project(id), NOFOLLOW_LINKS)) {
                Files.move(project(id), incoming(id), ATOMIC_MOVE);
            }
            Files.move(original, project(id), ATOMIC_MOVE);
        }
        Path manifest = backup.resolve("loading.json");
        if (Files.exists(manifest, NOFOLLOW_LINKS)) {
            Files.move(manifest, loadingPath(id), ATOMIC_MOVE, REPLACE_EXISTING);
        }
        Path metadata = backup.resolve("refactoring.json");
        if (Files.isRegularFile(metadata, NOFOLLOW_LINKS)) {
            Files.move(metadata, workspace(id).resolve("refactoring.json"), ATOMIC_MOVE, REPLACE_EXISTING);
        }
        FileSystemUtils.deleteRecursively(backup);
        discardInput(id);
    }

    synchronized String preview(UUID id, String path, Instant completedAt) throws IOException {
        LoadingResult saved = result(id);
        if (completedAt != null && !completedAt.equals(saved.completedAt())) {
            throw new ResponseStatusException(CONFLICT, "The project has changed. Reopen the file to view it.");
        }
        return ProjectFiles.preview(saved.restore(project(id)), path);
    }

    synchronized LoadingResult result(UUID id) throws IOException {
        if (get(id).lastCompletedStage() == null) {
            throw new ResponseStatusException(NOT_FOUND, "No loaded project is available.");
        }
        LoadingResult result = read(loadingPath(id), LoadingResult.class);
        if (result == null || result.version() != 1) {
            throw new IOException("Unsupported loading result version.");
        }
        return result;
    }

    private Path workspace(UUID id) {
        return root.resolve(id.toString());
    }

    private Path loadingPath(UUID id) throws IOException {
        Path stages = workspace(id).resolve("stages");
        if (!Files.isDirectory(stages, NOFOLLOW_LINKS)) {
            throw new IOException("The stage directory is missing or invalid.");
        }
        return stages.resolve("loading.json");
    }

    private Refactoring save(Refactoring refactoring) throws IOException {
        write(workspace(refactoring.id()).resolve("refactoring.json"), refactoring);
        return refactoring;
    }

    private <T> T read(Path path, Class<T> type) throws IOException {
        try (InputStream input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            return mapper.readValue(input, type);
        } catch (JacksonException exception) {
            throw new IOException("Invalid workspace file.", exception);
        }
    }

    private void write(Path path, Object value) throws IOException {
        Path temporary = Files.createTempFile(path.getParent(), ".save-", ".tmp");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), value);
            Files.move(temporary, path, REPLACE_EXISTING, ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
