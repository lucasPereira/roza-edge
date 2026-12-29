package br.dev.lucas.roza;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileSystemProjectLoaderTest {
    @TempDir
    Path root;

    @Test
    void reportsOnlyIncludedFilesAndCountsThemInOrder() throws IOException {
        Set<Path> paths = Set.of(
                Path.of(".gitignore"),
                Path.of(".hidden"),
                Path.of("src/test/SomeTest.java"),
                Path.of(".gitmodules"),
                Path.of("src/main/resources/árvore 1.jpg"));
        for (Path file : paths) {
            Files.createDirectories(root.resolve(file).getParent());
            Files.write(root.resolve(file), new byte[] {0, -1, 12});
        }
        Files.writeString(root.resolve(".gitignore"), "build/\n!.git\n");
        createFiles(".git/HEAD", "src/.git", "build/classes/SomeTest.class", "src/build/out");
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
    void resolvesNestedRulesRelativeToTheirDirectoryWithoutAffectingSiblings() throws IOException {
        createFiles(
                "root.txt",
                "module/root.txt",
                "module/out",
                "module/nested/out",
                "other/out",
                "module/keep.log",
                "module/skip.log",
                "other/keep.log",
                "module/nested/skip.tmp",
                "ignored/.gitignore",
                "ignored/keep.log");
        Files.writeString(
                root.resolve(".gitignore"), "/root.txt\n*.log\n**/nested/*.tmp\nignored/\n!ignored/keep.log\n");
        Files.writeString(root.resolve("module/.gitignore"), "/out\n!*.log\nskip.log\n");
        Files.writeString(root.resolve("ignored/.gitignore"), "!keep.log\n");

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(
                Set.of(
                        Path.of(".gitignore"),
                        Path.of("module/.gitignore"),
                        Path.of("module/root.txt"),
                        Path.of("module/nested/out"),
                        Path.of("module/keep.log"),
                        Path.of("other/out")),
                project.files());
        assertEquals("!keep.log\n", Files.readString(root.resolve("ignored/.gitignore")));
    }

    @Test
    void usesExcludedIgnoreFilesAndMatchesPatternsCaseSensitively() throws IOException {
        createFiles("module/expected.log", "module/actual.log", "module/case.LOG");
        Files.writeString(root.resolve(".gitignore"), "\uFEFF*.log\r\nmodule/.gitignore\r\n");
        Files.writeString(root.resolve("module/.gitignore"), "!expected.log\n");

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(
                Set.of(Path.of(".gitignore"), Path.of("module/expected.log"), Path.of("module/case.LOG")),
                project.files());
    }

    @Test
    void matchesIgnorePatternsSeparatedByCarriageReturns() throws IOException {
        createFiles(".env", "server.key", "public");
        Files.writeString(root.resolve(".gitignore"), ".env\r*.key\r");

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(Set.of(Path.of(".gitignore"), Path.of("public")), project.files());
    }

    @Test
    void restoresADirectoryWithoutLosingInheritedRulesForItsChildren() throws IOException {
        createFiles("module/out/keep", "module/out/skip.tmp", "other/out/skip");
        Files.writeString(root.resolve(".gitignore"), "out/\n*.tmp\n");
        Files.writeString(root.resolve("module/.gitignore"), "!out/\n");

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(
                Set.of(Path.of(".gitignore"), Path.of("module/.gitignore"), Path.of("module/out/keep")),
                project.files());
    }

    @Test
    void appliesPatternsWithoutUsingTheGitIndexOrOtherExclusionSources() throws IOException {
        createFiles(
                ".git/index",
                ".git/info/exclude",
                "lib/tracked.jar",
                "src/build",
                "build/file",
                "keep",
                "#file",
                "!file");
        Files.writeString(root.resolve(".git/info/exclude"), "keep\n");
        Files.writeString(root.resolve(".gitignore"), "# comment\r\n*.jar\r\nbuild/\r\n\\#file\r\n\\!file\r\n");

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(Set.of(Path.of(".gitignore"), Path.of("src/build"), Path.of("keep")), project.files());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void skipsAnIgnoredDirectoryEvenWhenItCannotBeOpened() throws IOException {
        Files.writeString(root.resolve(".gitignore"), "build/\n");
        Path ignored = Files.createDirectory(root.resolve("build"));
        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(ignored);
        try {
            Files.setPosixFilePermissions(ignored, Set.of());
            assertEquals(
                    Set.of(Path.of(".gitignore")),
                    new FileSystemProjectLoader(root).load().files());
        } finally {
            Files.setPosixFilePermissions(ignored, permissions);
        }
    }

    @Test
    void skipsGitMetadataEvenWhenSelectedAsTheRoot() throws IOException {
        createFiles(".git/HEAD");
        assertEquals(
                Set.of(),
                new FileSystemProjectLoader(root.resolve(".git")).load().files());
    }

    @Test
    void ignoresAByteOrderMarkOnTheFirstRuleWithoutChangingTheFile() throws IOException {
        createFiles(".env", ".env.example");
        String rules = "\uFEFF.env\r\n";
        Path ignoreFile = Files.writeString(root.resolve(".gitignore"), rules);

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(Set.of(Path.of(".gitignore"), Path.of(".env.example")), project.files());
        assertEquals(rules, Files.readString(ignoreFile));
    }

    @Test
    void doesNotReadIgnoreRulesThroughSymbolicLinks() throws IOException {
        Files.writeString(root.resolve("rules"), "*\n");
        Files.createSymbolicLink(root.resolve(".gitignore"), Path.of("rules"));

        LoadedProject project = new FileSystemProjectLoader(root).load();

        assertEquals(Set.of(Path.of(".gitignore"), Path.of("rules")), project.files());
    }

    private void createFiles(String... names) throws IOException {
        for (String name : names) {
            Path file = root.resolve(name);
            Files.createDirectories(file.getParent());
            Files.createFile(file);
        }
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
