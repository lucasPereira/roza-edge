package br.dev.lucas.roza.internal.loading;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import br.dev.lucas.roza.FileSystemProjectLoaderWatcher;
import br.dev.lucas.roza.LoadedProject;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.jgit.ignore.IgnoreNode;

public final class ProjectIndexer extends SimpleFileVisitor<Path> {
    private final Path root;
    private final FileSystemProjectLoaderWatcher watcher;
    private final boolean applyIgnoreRules;
    private final Deque<IgnoreFile> rules = new ArrayDeque<>();
    private final Set<Path> files = new HashSet<>();

    private ProjectIndexer(Path root, FileSystemProjectLoaderWatcher watcher, boolean applyIgnoreRules) {
        this.root = root;
        this.watcher = watcher;
        this.applyIgnoreRules = applyIgnoreRules;
    }

    public static LoadedProject fromDirectory(Path root, FileSystemProjectLoaderWatcher watcher) {
        return new ProjectIndexer(root, watcher, true).index();
    }

    public static LoadedProject fromCheckout(Path root, FileSystemProjectLoaderWatcher watcher) {
        // A fresh checkout can contain tracked files that match ignore patterns.
        return new ProjectIndexer(root, watcher, false).index();
    }

    private LoadedProject index() {
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("The project root must be a directory.");
        }
        watcher.onIndexingStarted(root);
        try {
            Files.walkFileTree(root, this);
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Could not index the project: %s".formatted(exception.getMessage()), exception);
        }
        LoadedProject project = new LoadedProject(root, files);
        watcher.onIndexingCompleted(files.size());
        return project;
    }

    @Override
    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
        if (excluded(directory, true)) {
            return SKIP_SUBTREE;
        }
        Path ignoreFile = directory.resolve(".gitignore");
        if (applyIgnoreRules && Files.isRegularFile(ignoreFile, NOFOLLOW_LINKS)) {
            IgnoreNode node = new IgnoreNode();
            try (BufferedInputStream input =
                    new BufferedInputStream(Files.newInputStream(ignoreFile, NOFOLLOW_LINKS))) {
                // Git skips a leading UTF-8 byte order mark before matching the first rule.
                input.mark(3);
                if (input.read() != 0xef || input.read() != 0xbb || input.read() != 0xbf) {
                    input.reset();
                }
                node.parse(input);
            }
            rules.push(new IgnoreFile(directory, node));
        }
        return CONTINUE;
    }

    @Override
    public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
        if (!rules.isEmpty() && rules.peek().directory().equals(directory)) {
            rules.pop();
        }
        return super.postVisitDirectory(directory, failure);
    }

    @Override
    public FileVisitResult visitFileFailed(Path path, IOException failure) throws IOException {
        // The tree walker tries to open a directory before calling preVisitDirectory.
        if (excluded(path, Files.isDirectory(path, NOFOLLOW_LINKS))) {
            return CONTINUE;
        }
        throw failure;
    }

    @Override
    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
        if (excluded(file, false)) {
            return CONTINUE;
        }
        Path relative = root.relativize(file);
        if (!attributes.isRegularFile() && !attributes.isSymbolicLink()) {
            throw new IOException("Unsupported file type: %s".formatted(relative));
        }
        files.add(relative);
        watcher.onFileIndexed(relative, files.size());
        return CONTINUE;
    }

    private boolean excluded(Path path, boolean directory) {
        if (path.endsWith(".git")) {
            return true;
        }
        // The nearest matching rule wins, including an explicit negation.
        for (IgnoreFile file : rules) {
            String relative = file.directory().relativize(path).toString();
            String portable = relative.replace(path.getFileSystem().getSeparator(), "/");
            Boolean ignored = file.node().checkIgnored(portable, directory);
            if (ignored != null) {
                return ignored;
            }
        }
        return false;
    }

    private record IgnoreFile(Path directory, IgnoreNode node) {}
}
