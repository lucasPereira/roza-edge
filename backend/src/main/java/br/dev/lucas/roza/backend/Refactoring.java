package br.dev.lucas.roza.backend;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

record Refactoring(
        @Schema(requiredMode = REQUIRED) int version,
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) String name,
        @Schema(requiredMode = REQUIRED) Instant createdAt,
        @Schema(requiredMode = REQUIRED) Instant updatedAt,
        @Schema(requiredMode = REQUIRED, nullable = true) Stage lastCompletedStage) {
    enum Stage {
        LOADING
    }

    static Refactoring create(String name) {
        Instant now = Instant.now();
        return new Refactoring(1, UUID.randomUUID(), name.strip(), now, now, null);
    }

    Refactoring rename(String newName) {
        return new Refactoring(version, id, newName.strip(), createdAt, Instant.now(), lastCompletedStage);
    }

    Refactoring completeLoading() {
        return new Refactoring(version, id, name, createdAt, Instant.now(), Stage.LOADING);
    }
}
