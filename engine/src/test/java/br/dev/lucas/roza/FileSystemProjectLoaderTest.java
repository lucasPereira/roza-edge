package br.dev.lucas.roza;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileSystemProjectLoaderTest {
    @TempDir
    Path root;

    @Test
    void indexesEveryFileAndReportsRelativePathsInOrder() throws IOException {
        Set<Path> paths = Set.of(
                Path.of(".git/HEAD"),
                Path.of(".hidden"),
                Path.of("src/test/SomeTest.java"),
                Path.of("build/classes/SomeTest.class"),
                Path.of("src/main/resources/árvore 1.jpg"));
        for (Path file : paths) {
            Files.createDirectories(root.resolve(file).getParent());
            Files.write(root.resolve(file), new byte[] {0, -1, 12});
        }
        List<Path> indexed = new ArrayList<>();
        List<String> events = new ArrayList<>();
        FileSystemProjectLoaderWatcher watcher = new FileSystemProjectLoaderWatcher() {
            @Override
            public void onIndexingStarted(Path directory) {
                assertEquals(root, directory);
                events.add("started");
            }

            @Override
            public void onFileIndexed(Path file, long count) {
                indexed.add(file);
                assertEquals(indexed.size(), count);
                events.add("file");
            }

            @Override
            public void onIndexingCompleted(long count) {
                assertEquals(paths.size(), count);
                events.add("completed");
            }
        };
        ProjectLoader loader = new FileSystemProjectLoader(root.resolve("./src/.."), watcher);
        LoadedProject project = loader.load();

        assertEquals(root, project.root());
        assertEquals(paths, project.files());
        assertEquals(paths, Set.copyOf(indexed));
        assertEquals(List.of("started", "file", "file", "file", "file", "file", "completed"), events);
    }

    @Test
    void indexesLinksWithoutTraversingThem() throws IOException {
        Path directory = Files.createDirectory(root.resolve("directory"));
        Files.writeString(directory.resolve("file"), "data");
        Files.createSymbolicLink(root.resolve("alias"), Path.of("directory"));
        Files.createSymbolicLink(root.resolve("broken"), Path.of("missing"));

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(Set.of(Path.of("directory/file"), Path.of("alias"), Path.of("broken")), project.files());
        assertThrows(IllegalArgumentException.class, new FileSystemProjectLoader(root.resolve("alias"))::load);
    }

    @Test
    void canLoadAnEmptyDirectoryAndRejectsMissingOrRegularFileRoots() throws IOException {
        assertEquals(Set.of(), new FileSystemProjectLoader(root).load().files());
        assertThrows(IllegalArgumentException.class, new FileSystemProjectLoader(root.resolve("missing"))::load);
        Path file = Files.createFile(root.resolve("file"));
        assertThrows(IllegalArgumentException.class, new FileSystemProjectLoader(file)::load);
    }

    @Test
    void restoredProjectOwnsAnImmutableCopyOfTheFileIndex() {
        Set<Path> files = new HashSet<>(Set.of(Path.of("a")));
        LoadedProject project = new LoadedProject(Path.of("."), files);
        files.clear();
        assertEquals(Path.of("").toAbsolutePath(), project.root());
        assertEquals(Set.of(Path.of("a")), project.files());
        assertThrows(UnsupportedOperationException.class, project.files()::clear);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/etc", "a/../b", "../outside", ".", ""})
    void rejectsNoncanonicalOrEscapingPaths(String path) {
        assertThrows(IllegalArgumentException.class, () -> new LoadedProject(root, Set.of(Path.of(path))));
    }
}
