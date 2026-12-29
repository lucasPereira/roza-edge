package br.dev.lucas.roza.backend;

import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NO_CONTENT;
import static org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/refactorings")
final class RefactoringController {
    private final WorkspaceStore store;
    private final LoadingService loading;
    private final ObjectMapper mapper;

    RefactoringController(WorkspaceStore store, LoadingService loading, ObjectMapper mapper) {
        this.store = store;
        this.loading = loading;
        this.mapper = mapper;
    }

    record NameRequest(@NotBlank String name) {}

    record GitRequest(
            @NotNull URI repository,
            @Schema(nullable = true) String revision) {}

    @GetMapping
    List<Refactoring> list() throws IOException {
        return store.list();
    }

    @PostMapping
    @ResponseStatus(CREATED)
    Refactoring create(@Valid @RequestBody NameRequest request) throws IOException {
        return store.create(request.name());
    }

    @GetMapping("/{id}")
    Refactoring get(@PathVariable UUID id) throws IOException {
        return store.get(id);
    }

    @PatchMapping("/{id}")
    Refactoring rename(@PathVariable UUID id, @Valid @RequestBody NameRequest request) throws IOException {
        return store.rename(id, request.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    void delete(@PathVariable UUID id) throws IOException {
        loading.delete(id);
    }

    @GetMapping("/{id}/loading")
    LoadingStatus status(@PathVariable UUID id) throws IOException {
        return loading.status(id);
    }

    @PostMapping("/{id}/loading/git")
    @ResponseStatus(ACCEPTED)
    void git(
            @PathVariable UUID id,
            @RequestParam(required = false) Instant restartOf,
            @Valid @RequestBody GitRequest request)
            throws IOException {
        String revision = request.revision();
        loading.git(
                id,
                restartOf,
                request.repository(),
                revision == null || revision.isBlank() ? "HEAD" : revision.strip());
    }

    @PostMapping(value = "/{id}/loading/upload", consumes = MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(ACCEPTED)
    void upload(
            @PathVariable UUID id,
            @Parameter(in = ParameterIn.QUERY) @RequestParam(required = false) Instant restartOf,
            @RequestPart String directoryName,
            @RequestPart String paths,
            @RequestPart(required = false) List<MultipartFile> files)
            throws IOException {
        if (directoryName.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "A directory name is required.");
        }
        if (directoryName.equals(".git")) {
            throw new ResponseStatusException(BAD_REQUEST, "Select the project folder instead of its .git directory.");
        }
        String[] relativePaths;
        try {
            relativePaths = mapper.readValue(paths, String[].class);
        } catch (JacksonException exception) {
            throw new ResponseStatusException(BAD_REQUEST, "Expected a list of relative paths.");
        }
        if (relativePaths == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Missing file paths.");
        }
        loading.upload(id, restartOf, directoryName, Arrays.asList(relativePaths), files == null ? List.of() : files);
    }

    @GetMapping(value = "/{id}/files", produces = "text/plain;charset=UTF-8")
    String file(@PathVariable UUID id, @RequestParam String path, @RequestParam(required = false) Instant completedAt)
            throws IOException {
        return store.preview(id, path, completedAt);
    }
}
