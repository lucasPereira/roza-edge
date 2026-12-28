package br.dev.lucas.roza.backend;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.dev.lucas.roza.LoadedProject;
import io.swagger.v3.oas.annotations.media.Schema;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

record LoadingResult(
        @Schema(requiredMode = REQUIRED) int version,
        @Schema(requiredMode = REQUIRED) Instant completedAt,
        @Schema(requiredMode = REQUIRED) ProjectSource source,
        @Schema(requiredMode = REQUIRED) List<IndexedFile> files) {

    LoadingResult {
        Objects.requireNonNull(completedAt);
        Objects.requireNonNull(source.type());
        files = List.copyOf(files);
    }

    record IndexedFile(
            @Schema(requiredMode = REQUIRED) String path,
            @Schema(requiredMode = REQUIRED) String hash) {
        IndexedFile {
            Objects.requireNonNull(path);
            Objects.requireNonNull(hash);
        }
    }

    LoadedProject restore(Path root) {
        Set<Path> paths = files.stream().map(file -> Path.of(file.path())).collect(Collectors.toUnmodifiableSet());
        return new LoadedProject(root, paths);
    }
}
