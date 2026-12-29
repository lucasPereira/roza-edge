package br.dev.lucas.roza.internal.git;

import br.dev.lucas.roza.GitProjectLoaderWatcher;
import br.dev.lucas.roza.LoadedProject;
import br.dev.lucas.roza.internal.loading.ProjectIndexer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.stream.Stream;

public final class GitCheckout {
    private final Path root;
    private final GitProjectLoaderWatcher watcher;
    private final Transfer transfer;

    public GitCheckout(Path root, GitProjectLoaderWatcher watcher) {
        this(root, watcher, Git::remote);
    }

    GitCheckout(Path root, GitProjectLoaderWatcher watcher, Transfer transfer) {
        this.root = root;
        this.watcher = watcher;
        this.transfer = transfer;
    }

    @FunctionalInterface
    interface Transfer {
        void run(Git git, GitRemote remote, String... arguments);
    }

    public LoadedProject checkout(URI repository, String revision) {
        if (revision.isBlank() || revision.startsWith("-") || revision.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid Git revision.");
        }
        GitRemote remote = GitRemote.resolve(repository);
        prepareDirectory();
        Git git = new Git(root);

        watcher.onCloningStarted(repository);
        transfer.run(
                git,
                remote,
                "clone",
                "--quiet",
                "--no-checkout",
                "--no-recurse-submodules",
                "--template=",
                "--",
                repository.toASCIIString(),
                ".");
        watcher.onCloningCompleted(root);

        watcher.onCheckoutStarted(revision);
        String commit = resolveCommit(git, revision);
        git.local("checkout", "--quiet", "--detach", commit, "--");
        watcher.onCheckoutCompleted(commit);

        watcher.onSubmoduleInitializationStarted();
        int total = initializeSubmodules(git);
        watcher.onSubmoduleInitializationCompleted(total);
        return ProjectIndexer.fromCheckout(root, watcher);
    }

    private void prepareDirectory() {
        try {
            Files.createDirectories(root);
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("The checkout destination must be a directory.");
            }
            try (Stream<Path> entries = Files.list(root)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalArgumentException("The checkout directory must be empty.");
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not prepare the checkout directory.", exception);
        }
    }

    private static String resolveCommit(Git git, String revision) {
        try {
            return git.local("rev-parse", "--verify", "--end-of-options", "%s^{commit}".formatted(revision))
                    .strip();
        } catch (UncheckedIOException unresolved) {
            // Clone creates local branches only for the default branch.
            String branch = revision.startsWith("refs/heads/") ? revision.substring("refs/heads/".length()) : revision;
            try {
                return git.local(
                                "rev-parse",
                                "--verify",
                                "--end-of-options",
                                "refs/remotes/origin/%s^{commit}".formatted(branch))
                        .strip();
            } catch (UncheckedIOException missing) {
                throw new IllegalArgumentException("Could not find the requested Git revision.", missing);
            }
        }
    }

    private int initializeSubmodules(Git git) {
        // Let Git resolve relative URLs against the parent remote before any network access.
        git.local("submodule", "init");
        String config = git.local("config", "--local", "--null", "--list");
        int total = 0;
        for (String entry : config.split("\0")) {
            int separator = entry.indexOf('\n');
            if (separator < 0) {
                continue;
            }
            String key = entry.substring(0, separator);
            if (key.startsWith("submodule.") && key.endsWith(".url")) {
                total += initializeSubmodule(git, key, entry.substring(separator + 1));
            }
        }
        return total;
    }

    private int initializeSubmodule(Git parent, String key, String url) {
        Path path = submodulePath(parent, key);
        Path directory = parent.directory().resolve(path);
        Path relative = root.relativize(directory);
        try {
            GitRemote remote = GitRemote.resolve(GitRemote.submoduleUri(url));
            String override = "%s=%s".formatted(key, remote.uri().toASCIIString());
            transfer.run(parent, remote, "-c", override, "submodule", "update", "--checkout", "--", path.toString());
        } catch (IllegalArgumentException | UncheckedIOException exception) {
            throw new IllegalStateException(
                    "Failed to initialize submodule %s: %s".formatted(relative, exception.getMessage()), exception);
        }
        watcher.onSubmoduleInitialized(relative);
        return 1 + initializeSubmodules(new Git(directory));
    }

    private static Path submodulePath(Git parent, String key) {
        if (key.contains("=")) {
            throw new IllegalArgumentException("Unsupported Git submodule name.");
        }
        String pathKey = "%s.path".formatted(key.substring(0, key.length() - ".url".length()));
        String rawPath = parent.local("config", "--null", "--blob", "HEAD:.gitmodules", "--get", pathKey);
        Path path = Path.of(rawPath.substring(0, rawPath.length() - 1));
        Path directory = parent.directory().resolve(path);
        if (path.isAbsolute()
                || path.startsWith("..")
                || !path.equals(path.normalize())
                || path.toString().isEmpty()) {
            throw new IllegalArgumentException("Invalid Git submodule path.");
        }
        for (Path current = directory; !current.equals(parent.directory()); current = current.getParent()) {
            if (Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("Git submodule path must not contain symbolic links.");
            }
        }
        return path;
    }
}
