package br.dev.lucas.roza.backend;

import static br.dev.lucas.roza.backend.LoadingStatus.State.COMPLETED;
import static br.dev.lucas.roza.backend.LoadingStatus.State.FAILED;
import static br.dev.lucas.roza.backend.LoadingStatus.State.PENDING;
import static br.dev.lucas.roza.backend.LoadingStatus.State.RUNNING;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpStatus.CONFLICT;

import br.dev.lucas.roza.LoadedProject;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

class LoadingServiceTest {
    private final Queue<Runnable> jobs = new ArrayDeque<>();
    private WorkspaceStore store;
    private LoadingService service;
    private UUID id;

    @TempDir
    Path root;

    @BeforeEach
    void createWorkspace() throws IOException {
        store = new WorkspaceStore(root, JsonMapper.shared());
        service = new LoadingService(store, jobs::add);
        id = store.create("First").id();
    }

    @Test
    void persistsOnlyAfterSuccessfulIndexingAndRestoresFromDisk() throws IOException {
        assertEquals(PENDING, service.status(id).status());
        byte[] binary = {0, 1, -1};
        List<String> paths = List.of("src/ação/Example.java", ".git/HEAD", "assets/data.bin", "empty");
        service.upload(
                id,
                null,
                "Local project",
                paths,
                List.of(file("abc"), file("ref: refs/heads/main"), new MockMultipartFile("files", binary), file("")));
        assertEquals(RUNNING, service.status(id).status());
        assertNull(store.get(id).lastCompletedStage());
        assertThrows(ResponseStatusException.class, () -> service.delete(id));
        assertThrows(ResponseStatusException.class, () -> service.upload(id, null, "Conflict", List.of(), List.of()));
        store.rename(id, "Renamed");
        jobs.remove().run();

        WorkspaceStore reopened = new WorkspaceStore(root, JsonMapper.shared());
        LoadingStatus status = new LoadingService(reopened, jobs::add).status(id);
        assertEquals(COMPLETED, status.status());
        assertEquals("Renamed", reopened.get(id).name());
        assertEquals(Refactoring.Stage.LOADING, reopened.get(id).lastCompletedStage());
        assertEquals("Local project", status.result().source().directoryName());
        assertEquals(ProjectSource.Type.FILE_SYSTEM, status.result().source().type());
        assertTrue(Files.exists(root.resolve(id.toString()).resolve("stages/loading.json")));
        assertArrayEquals(binary, Files.readAllBytes(store.project(id).resolve("assets/data.bin")));
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                status.result().files().getLast().hash());
        LoadedProject project = status.result().restore(reopened.project(id));
        assertEquals(Set.of(Path.of(paths.getFirst()), Path.of("assets/data.bin"), Path.of("empty")), project.files());
        assertFalse(Files.exists(project.root().resolve(".git")));
        assertEquals("abc", ProjectFiles.preview(project, paths.getFirst()));
        assertEquals("", ProjectFiles.preview(project, "empty"));
        assertThrows(ResponseStatusException.class, () -> ProjectFiles.preview(project, "assets/data.bin"));
        assertThrows(ResponseStatusException.class, () -> service.upload(id, null, "Replace", List.of(), List.of()));
        assertTrue(jobs.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void keepsOnlyIndexedFilesFromUnfilteredUploads(boolean restart) throws IOException {
        Instant restartOf = null;
        if (restart) {
            service.upload(id, null, "Old", List.of("previous"), List.of(file("old")));
            jobs.remove().run();
            restartOf = store.result(id).completedAt();
        }

        service.upload(
                id,
                restartOf,
                "Project",
                List.of(
                        "build/output",
                        "module/.git",
                        "module/drop.tmp",
                        "module/keep.tmp",
                        "module/.gitignore",
                        ".gitignore"),
                List.of(
                        file("generated"),
                        file("gitdir: ../.git/modules/module"),
                        file("discard"),
                        file("kept"),
                        file("!keep.tmp\n"),
                        file("build/\n*.tmp\n")));
        jobs.remove().run();

        assertEquals(COMPLETED, service.status(id).status());
        LoadingResult result = store.result(id);
        LoadedProject project = result.restore(store.project(id));
        assertEquals(
                Set.of(Path.of(".gitignore"), Path.of("module/.gitignore"), Path.of("module/keep.tmp")),
                project.files());
        assertEquals("kept", store.preview(id, "module/keep.tmp", result.completedAt()));
        assertThrows(ResponseStatusException.class, () -> store.preview(id, "module/drop.tmp", result.completedAt()));
        assertDiscarded("build/output", "module/.git", "module/drop.tmp");
    }

    @Test
    void keepsServingTheSavedProjectUntilRestartCompletesAndReopensTheReplacement() throws IOException {
        service.upload(id, null, "Old", List.of("common", "old"), List.of(file("before"), file("removed")));
        jobs.remove().run();
        Refactoring original = store.get(id);
        LoadingResult saved = store.result(id);
        Instant restartOf = saved.completedAt();

        service.upload(id, restartOf, "New", List.of("common", "new"), List.of(file("after"), file("added")));
        assertEquals(RUNNING, service.status(id).status());
        assertEquals(saved, store.result(id));
        assertEquals("before", store.preview(id, "common", restartOf));
        assertEquals("removed", store.preview(id, "old", restartOf));
        assertThrows(ResponseStatusException.class, () -> store.preview(id, "new", restartOf));
        assertEquals(
                CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.delete(id))
                        .getStatusCode());
        assertEquals(
                CONFLICT,
                assertThrows(
                                ResponseStatusException.class,
                                () -> service.upload(id, restartOf, "Concurrent", List.of(), List.of()))
                        .getStatusCode());
        store.rename(id, "Renamed");
        jobs.remove().run();

        LoadingStatus completed = service.status(id);
        assertEquals(COMPLETED, completed.status());
        assertEquals("New", completed.result().source().directoryName());
        assertNotEquals(restartOf, completed.result().completedAt());
        WorkspaceStore reopened = new WorkspaceStore(root, JsonMapper.shared());
        assertEquals(completed, new LoadingService(reopened, jobs::add).status(id));
        assertEquals(original.createdAt(), reopened.get(id).createdAt());
        assertEquals("Renamed", reopened.get(id).name());
        Instant replacement = completed.result().completedAt();
        assertEquals(
                CONFLICT,
                assertThrows(ResponseStatusException.class, () -> reopened.preview(id, "common", restartOf))
                        .getStatusCode());
        assertEquals("after", reopened.preview(id, "common", replacement));
        assertEquals("added", reopened.preview(id, "new", replacement));
        assertFalse(Files.exists(reopened.project(id).resolve("old")));
        assertThrows(ResponseStatusException.class, () -> reopened.preview(id, "old", replacement));
        assertFalse(Files.exists(root.resolve(id.toString()).resolve(".previous")));
        assertFalse(Files.exists(root.resolve(id.toString()).resolve(".loading")));
        assertTrue(jobs.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void discardsInterruptedUploadsWhenReopeningWorkspaces(boolean restart) throws IOException {
        Instant previous = null;
        if (restart) {
            service.upload(id, null, "Old", List.of("source"), List.of(file("original")));
            jobs.remove().run();
            previous = store.result(id).completedAt();
        }
        service.upload(id, previous, "New", List.of(".env", ".gitignore"), List.of(file("private"), file(".env\n")));

        // Simulate a process exit after the request completed but before indexing.
        WorkspaceStore reopened = new WorkspaceStore(root, JsonMapper.shared());
        LoadingStatus status = new LoadingService(reopened, jobs::add).status(id);

        assertDiscarded(".env");
        assertEquals(restart ? COMPLETED : FAILED, status.status());
        if (restart) {
            assertEquals("original", reopened.preview(id, "source", previous));
        }
    }

    @Test
    void discardsAPartialReplacementUploadAndKeepsTheSavedResult() throws IOException {
        service.upload(id, null, "Old", List.of("source"), List.of(file("saved")));
        jobs.remove().run();
        Refactoring original = store.get(id);
        LoadingResult saved = store.result(id);

        assertThrows(
                ResponseStatusException.class,
                () -> service.upload(
                        id,
                        saved.completedAt(),
                        "New",
                        List.of("source", "module/.git", "../refactoring.json"),
                        List.of(file("new"), file("gitdir: ../.git/modules/module"), file("bad"))));
        LoadingStatus failed = service.status(id);
        assertEquals(FAILED, failed.status());
        assertNotNull(failed.error());
        assertNotNull(failed.details());
        assertEquals(saved, failed.result());
        assertEquals(original, store.get(id));
        assertDiscarded("module/.git");
        assertFalse(Files.exists(root.resolve(id.toString()).resolve(".loading")));
        WorkspaceStore reopened = new WorkspaceStore(root, JsonMapper.shared());
        assertEquals(LoadingStatus.completed(saved), new LoadingService(reopened, jobs::add).status(id));
        assertEquals("saved", reopened.preview(id, "source", saved.completedAt()));
    }

    @Test
    void rollsBackTheProjectAndManifestIfTheReplacementCannotBePublished() throws IOException {
        service.upload(id, null, "Old", List.of("source"), List.of(file("saved")));
        jobs.remove().run();
        LoadingResult saved = store.result(id);

        // No incoming directory remains when publication attempts to install it.
        assertThrows(IOException.class, () -> store.complete(id, saved, true));
        assertEquals(saved, store.result(id));
        assertEquals("saved", store.preview(id, "source", saved.completedAt()));
    }

    @Test
    void reopensTheSavedProjectAfterAnInterruptedReplacement() throws IOException {
        service.upload(id, null, "Old", List.of("source"), List.of(file("saved")));
        jobs.remove().run();
        LoadingResult saved = store.result(id);
        Refactoring original = store.get(id);
        Path workspace = root.resolve(id.toString());
        Path backup = Files.createDirectory(workspace.resolve(".previous"));
        Path manifest = workspace.resolve("stages/loading.json");
        Files.move(manifest, backup.resolve("loading.json"));
        Files.move(store.project(id), backup.resolve("project"));
        Files.writeString(Files.createDirectory(store.project(id)).resolve("source"), "uncommitted");
        Files.writeString(manifest, "{}");
        Path metadata = workspace.resolve("refactoring.json");
        Files.copy(metadata, backup.resolve("refactoring.json"));
        Files.writeString(metadata, JsonMapper.shared().writeValueAsString(original.completeLoading()));

        WorkspaceStore reopened = new WorkspaceStore(root, JsonMapper.shared());
        assertEquals(original, reopened.get(id));
        assertEquals(saved, reopened.result(id));
        assertEquals("saved", reopened.preview(id, "source", saved.completedAt()));
        assertFalse(Files.exists(workspace.resolve(".loading")));
    }

    @Test
    void rejectsDuplicatePathsAndDoesNotMixAttempts() throws IOException {
        assertThrows(
                ResponseStatusException.class,
                () -> service.upload(id, null, "First", List.of("same", "same"), List.of(file("one"), file("two"))));
        assertEquals(FAILED, service.status(id).status());
        assertThrows(
                ResponseStatusException.class, () -> service.upload(id, null, "Missing", List.of("one"), List.of()));
        assertNull(store.get(id).lastCompletedStage());
        service.upload(id, null, "Second", List.of("changed"), List.of(file("final")));
        jobs.remove().run();
        assertEquals(COMPLETED, service.status(id).status());
        assertFalse(Files.exists(store.project(id).resolve("same")));
        assertEquals("final", Files.readString(store.project(id).resolve("changed")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "../refactoring.json",
                "src/../../refactoring.json",
                "/absolute",
                "src/./file",
                "src//file",
                "a/../b",
                ".",
                "",
                "C:/windows",
                "..\\refactoring.json"
            })
    void rejectsUnsafeAndAmbiguousPaths(String name) throws IOException {
        assertThrows(
                ResponseStatusException.class,
                () -> service.upload(id, null, "Test", List.of(name), List.of(file("bad"))));
        assertEquals("First", store.get(id).name());
        assertEquals(FAILED, service.status(id).status());
    }

    @Test
    void doesNotFollowLinksOrExposeFilesOutsideTheManifest() throws IOException {
        service.upload(id, null, "Demo", List.of("src/file", "other/file"), List.of(file("one"), file("two")));
        jobs.remove().run();
        LoadedProject project = store.result(id).restore(store.project(id));
        Files.writeString(project.root().resolve("unlisted"), "hidden");
        assertThrows(ResponseStatusException.class, () -> ProjectFiles.preview(project, "unlisted"));
        assertThrows(ResponseStatusException.class, () -> ProjectFiles.preview(project, "../refactoring.json"));
        Files.move(project.root().resolve("src"), project.root().resolve("moved"));
        Files.createSymbolicLink(project.root().resolve("src"), Path.of("other"));
        assertThrows(ResponseStatusException.class, () -> ProjectFiles.preview(project, "src/file"));
    }

    @Test
    void failureToPersistCannotAdvanceTheStage() throws IOException {
        service.upload(id, null, "Test", List.of(), List.of());
        Files.delete(root.resolve(id.toString()).resolve("stages"));
        jobs.remove().run();
        assertEquals(FAILED, service.status(id).status());
        assertNull(store.get(id).lastCompletedStage());
        service.upload(id, null, "Test", List.of(), List.of());
        jobs.remove().run();
        assertEquals(COMPLETED, service.status(id).status());
    }

    @Test
    void damagedMetadataDoesNotPreventOpeningOtherWorkspaces() throws IOException {
        UUID damaged = store.create("Damaged").id();
        UUID copy = store.create("Copy").id();
        Files.writeString(root.resolve(damaged.toString()).resolve("refactoring.json"), "{");
        Files.writeString(
                root.resolve(copy.toString()).resolve("refactoring.json"),
                Files.readString(root.resolve(id.toString()).resolve("refactoring.json")));
        assertEquals(List.of(store.get(id)), store.list());
        assertThrows(IOException.class, () -> store.get(damaged));
        assertThrows(IOException.class, () -> store.get(copy));
    }

    @Test
    void refusesToResumeAnIncompleteManifestAndPreservesTheInput() throws IOException {
        service.upload(id, null, "Test", List.of("source"), List.of(file("preserved")));
        jobs.remove().run();
        Files.writeString(root.resolve(id.toString()).resolve("stages/loading.json"), "{\"version\":1}");
        assertThrows(IOException.class, () -> service.status(id));
        assertEquals("preserved", Files.readString(store.project(id).resolve("source")));
    }

    @Test
    void recoversAnInterruptedUploadAndRejectsPrivateGitRemotes() throws IOException {
        service.upload(id, null, "Test", List.of(), List.of());
        LoadingService restarted = new LoadingService(store, Runnable::run);
        assertEquals(FAILED, restarted.status(id).status());
        restarted.git(id, null, URI.create("https://127.0.0.1/example.git"), "HEAD");
        assertEquals(FAILED, restarted.status(id).status());
        assertNotNull(restarted.status(id).details());
        assertNull(store.get(id).lastCompletedStage());
        restarted.upload(id, null, "Empty", List.of(), List.of());
        assertEquals(COMPLETED, restarted.status(id).status());
    }

    private void assertDiscarded(String... excluded) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                for (String name : excluded) {
                    assertFalse(path.endsWith(name), path::toString);
                }
            }
        }
    }

    private static MockMultipartFile file(String text) {
        return new MockMultipartFile("files", text.getBytes(UTF_8));
    }
}
