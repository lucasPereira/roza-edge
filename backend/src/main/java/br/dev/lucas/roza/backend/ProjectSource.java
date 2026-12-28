package br.dev.lucas.roza.backend;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;

record ProjectSource(
        @Schema(requiredMode = REQUIRED) Type type,
        @Schema(requiredMode = REQUIRED, nullable = true) String directoryName,
        @Schema(requiredMode = REQUIRED, nullable = true) URI repository,
        @Schema(requiredMode = REQUIRED, nullable = true) String revision,
        @Schema(requiredMode = REQUIRED, nullable = true) String resolvedCommit) {
    enum Type {
        FILE_SYSTEM,
        GIT
    }

    static ProjectSource upload(String directoryName) {
        return new ProjectSource(Type.FILE_SYSTEM, directoryName, null, null, null);
    }

    static ProjectSource git(URI repository, String revision, String resolvedCommit) {
        return new ProjectSource(Type.GIT, null, repository, revision, resolvedCommit);
    }
}
