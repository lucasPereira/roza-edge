package br.dev.lucas.roza;

import java.nio.file.Path;
import java.util.Set;

public record LoadedProject(Path root, Set<Path> files) {
    public LoadedProject {
        root = root.toAbsolutePath().normalize();
        files = Set.copyOf(files);

        for (Path file : files) {
            if (file.isAbsolute()
                    || file.startsWith("..")
                    || !file.equals(file.normalize())
                    || file.toString().isEmpty()) {
                throw new IllegalArgumentException("Invalid project-relative file path: %s".formatted(file));
            }
        }
    }
}
