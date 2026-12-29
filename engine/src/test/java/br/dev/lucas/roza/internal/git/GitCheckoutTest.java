package br.dev.lucas.roza.internal.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.dev.lucas.roza.FileSystemProjectLoader;
import br.dev.lucas.roza.GitProjectLoader;
import br.dev.lucas.roza.GitProjectLoaderWatcher;
import br.dev.lucas.roza.LoadedProject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitCheckoutTest {
    private static final URI REPOSITORY = URI.create("https://1.1.1.1/org/main.git");

    @TempDir
    Path root;

    @Test
    void checksOutTheRequestedRemoteBranchBeforeInitializingNestedModules() throws IOException {
        List<String> events = new ArrayList<>();
        List<URI> remotes = new ArrayList<>();
        GitProjectLoaderWatcher watcher = new GitProjectLoaderWatcher() {
            @Override
            public void onCloningStarted(URI repository) {
                events.add("cloning %s".formatted(repository));
            }

            @Override
            public void onCloningCompleted(Path directory) {
                assertEquals(root, directory);
                events.add("cloned");
            }

            @Override
            public void onCheckoutStarted(String revision) {
                events.add("checkout %s".formatted(revision));
            }

            @Override
            public void onCheckoutCompleted(String resolvedCommit) {
                assertEquals(new Git(root).local("rev-parse", "HEAD").strip(), resolvedCommit);
                events.add("checked out");
            }

            @Override
            public void onSubmoduleInitializationStarted() {
                events.add("initializing");
            }

            @Override
            public void onSubmoduleInitialized(Path path) {
                events.add("initialized %s".formatted(path));
            }

            @Override
            public void onSubmoduleInitializationCompleted(int totalSubmodules) {
                events.add("complete %d".formatted(totalSubmodules));
            }
        };

        // Replace only the network transfers. Git still resolves the branch and relative URLs.
        GitCheckout checkout = new GitCheckout(root, watcher, (git, remote, arguments) -> {
            remotes.add(remote.uri());
            switch (remote.uri().getPath()) {
                case "/org/main.git" -> {
                    createRepository(root, remote.uri());
                    addModule(git, "child module", "../child.git");
                    git.local("update-ref", "refs/remotes/origin/topic", "HEAD");
                    git.local("checkout", "--detach", "HEAD~1");
                }
                case "/org/child.git" -> {
                    Path directory = git.directory().resolve("child module");
                    createRepository(directory, remote.uri());
                    addModule(new Git(directory), "nested", "../nested.git");
                }
                case "/org/nested.git" -> createRepository(git.directory().resolve("nested"), remote.uri());
                default -> throw new AssertionError(remote);
            }
        });
        LoadedProject loaded = checkout.checkout(REPOSITORY, "topic");

        assertEquals(
                Set.of(
                        Path.of(".gitignore"),
                        Path.of("tracked.jar"),
                        Path.of(".gitmodules"),
                        Path.of("child module/.gitignore"),
                        Path.of("child module/tracked.jar"),
                        Path.of("child module/.gitmodules"),
                        Path.of("child module/nested/.gitignore"),
                        Path.of("child module/nested/tracked.jar")),
                loaded.files());
        assertEquals(
                Set.of(
                        Path.of(".gitignore"),
                        Path.of(".gitmodules"),
                        Path.of("child module/.gitignore"),
                        Path.of("child module/.gitmodules"),
                        Path.of("child module/nested/.gitignore")),
                new FileSystemProjectLoader(root).load().files());
        assertEquals(List.of(REPOSITORY, REPOSITORY.resolve("child.git"), REPOSITORY.resolve("nested.git")), remotes);
        assertEquals(
                List.of(
                        "cloning https://1.1.1.1/org/main.git",
                        "cloned",
                        "checkout topic",
                        "checked out",
                        "initializing",
                        "initialized child module",
                        "initialized child module/nested",
                        "complete 2"),
                events);
        assertTrue(Files.readString(root.resolve(".gitmodules")).contains("../child.git"));
    }

    @Test
    void validatesEverySubmoduleBeforeFetchingIt() {
        List<URI> remotes = new ArrayList<>();
        GitCheckout checkout = new GitCheckout(root, new GitProjectLoaderWatcher() {}, (git, remote, arguments) -> {
            remotes.add(remote.uri());
            createRepository(root, remote.uri());
            addModule(git, "blocked", "https://127.0.0.1/child.git");
        });

        IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> checkout.checkout(REPOSITORY, "HEAD"));

        assertTrue(failure.getMessage().contains("blocked"));
        assertEquals(List.of(REPOSITORY), remotes);
    }

    @Test
    void doesNotOverwriteAnExistingCheckout() throws IOException {
        Path existing = Files.writeString(root.resolve("unrelated"), "preserve");
        assertThrows(IllegalArgumentException.class, new GitProjectLoader(REPOSITORY, root)::load);
        assertEquals("preserve", Files.readString(existing));
    }

    @Test
    void rejectsInvalidRevisionBeforeCloning() {
        assertThrows(IllegalArgumentException.class, new GitProjectLoader(REPOSITORY, root, "--help")::load);
    }

    @Test
    void reportsAnUnknownRevisionWithoutInitializingSubmodules() {
        GitCheckout checkout = new GitCheckout(
                root,
                new GitProjectLoaderWatcher() {},
                (git, remote, arguments) -> createRepository(root, remote.uri()));

        IllegalArgumentException missing =
                assertThrows(IllegalArgumentException.class, () -> checkout.checkout(REPOSITORY, "missing"));

        assertTrue(missing.getMessage().contains("revision"));
    }

    private static void createRepository(Path directory, URI remote) {
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(".gitignore"), "*.jar\n");
            Files.writeString(directory.resolve("tracked.jar"), "fixture");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        Git git = new Git(directory);
        git.local("init", "--initial-branch=main");
        git.local("config", "user.name", "Test");
        git.local("config", "user.email", "test@example.org");
        git.local("remote", "add", "origin", remote.toString());
        git.local("add", "--force", ".gitignore", "tracked.jar");
        git.local("commit", "-m", "Initial");
    }

    private static void addModule(Git git, String path, String url) {
        git.local("config", "--file", ".gitmodules", "submodule.test.path", path);
        git.local("config", "--file", ".gitmodules", "submodule.test.url", url);
        git.local("add", ".gitmodules");
        String target = git.local("rev-parse", "HEAD").strip();
        git.local("update-index", "--add", "--cacheinfo", "160000", target, path);
        git.local("commit", "-m", "Add module");
    }
}
