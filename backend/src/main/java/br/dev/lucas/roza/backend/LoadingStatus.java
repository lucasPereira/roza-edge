package br.dev.lucas.roza.backend;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

record LoadingStatus(
        @Schema(requiredMode = REQUIRED) State status,
        @Schema(requiredMode = REQUIRED, nullable = true) String operation,
        @Schema(requiredMode = REQUIRED, nullable = true) Long completed,
        @Schema(requiredMode = REQUIRED, nullable = true) Long total,
        @Schema(requiredMode = REQUIRED, nullable = true) String error,
        @Schema(requiredMode = REQUIRED, nullable = true) String details,
        @Schema(requiredMode = REQUIRED, nullable = true) LoadingResult result) {
    enum State {
        PENDING,
        RUNNING,
        FAILED,
        COMPLETED
    }

    static LoadingStatus pending() {
        return new LoadingStatus(State.PENDING, null, null, null, null, null, null);
    }

    static LoadingStatus running(String operation, Long completed, Long total) {
        return new LoadingStatus(State.RUNNING, operation, completed, total, null, null, null);
    }

    static LoadingStatus failed(String error, String details, LoadingResult saved) {
        return new LoadingStatus(State.FAILED, null, null, null, error, details, saved);
    }

    static LoadingStatus completed(LoadingResult result) {
        return new LoadingStatus(State.COMPLETED, null, null, null, null, null, result);
    }
}
