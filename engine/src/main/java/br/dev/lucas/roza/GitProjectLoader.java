package br.dev.lucas.roza;

import br.dev.lucas.roza.internal.git.GitCheckout;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;

public final class GitProjectLoader implements ProjectLoader {
    private final URI repository;
    private final Path checkoutDirectory;
    private final String revision;
    private final GitProjectLoaderWatcher watcher;

    public GitProjectLoader(URI repository, Path checkoutDirectory) {
        this(repository, checkoutDirectory, "HEAD");
    }

    public GitProjectLoader(URI repository, Path checkoutDirectory, GitProjectLoaderWatcher watcher) {
        this(repository, checkoutDirectory, "HEAD", watcher);
    }

    public GitProjectLoader(URI repository, Path checkoutDirectory, String revision) {
        this(repository, checkoutDirectory, revision, new GitProjectLoaderWatcher() {});
    }

    public GitProjectLoader(URI repository, Path checkoutDirectory, String revision, GitProjectLoaderWatcher watcher) {
        this.repository = Objects.requireNonNull(repository);
        this.checkoutDirectory = checkoutDirectory.toAbsolutePath().normalize();
        this.revision = Objects.requireNonNull(revision);
        this.watcher = Objects.requireNonNull(watcher);
    }

    @Override
    public LoadedProject load() {
        new GitCheckout(checkoutDirectory, watcher).checkout(repository, revision);
        return new FileSystemProjectLoader(checkoutDirectory, watcher).load();
    }
}
