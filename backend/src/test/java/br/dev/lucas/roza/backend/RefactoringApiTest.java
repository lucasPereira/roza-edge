package br.dev.lucas.roza.backend;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class RefactoringApiTest {
    private static final String API = "/api/refactorings";

    @TempDir
    static Path directory;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("roza.workspaces", directory::toString);
    }

    @Test
    void namesAreRequiredButMayRepeatAndChange() throws Exception {
        mvc.perform(post(API).contentType(APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isString());
        UUID first = create();
        UUID second = create();
        assertNotEquals(first, second);
        mvc.perform(patch(API + "/{id}", first).contentType(APPLICATION_JSON).content("{\"name\":\"New title\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New title"));
        mvc.perform(get(API))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(first.toString()));
        mvc.perform(delete(API + "/{id}", first)).andExpect(status().isNoContent());
        mvc.perform(get(API + "/{id}", first)).andExpect(status().isNotFound());
        mvc.perform(get(API + "/{id}", second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Sample"));
    }

    @Test
    void servesOnlyLoadedFilesAndPreservesTheirBytes() throws Exception {
        UUID id = create();
        String url = API + "/{id}/loading";
        String name = "src/Róża Test.java";
        String source = "class Test { /* Róża */ }\n";
        String paths = mapper.writeValueAsString(new String[] {name, "data", ".env", ".gitignore"});
        mvc.perform(get(url, id)).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(multipart(url + "/upload", id)
                        .part(new MockPart("directoryName", "Róża".getBytes(UTF_8)))
                        .part(new MockPart("paths", paths.getBytes(UTF_8)))
                        .file("files", source.getBytes(UTF_8))
                        .file("files", new byte[] {0, 42})
                        .file("files", "ignored".getBytes(UTF_8))
                        .file("files", ".env\n".getBytes(UTF_8)))
                .andExpect(status().isAccepted());

        LoadingStatus loaded = awaitLoading(id);
        assertEquals(LoadingStatus.State.COMPLETED, loaded.status(), loaded.details());
        assertEquals("Róża", loaded.result().source().directoryName());
        assertEquals(3, loaded.result().files().size());
        mvc.perform(get(API + "/{id}/files", id).param("path", ".env")).andExpect(status().isNotFound());
        mvc.perform(get(API + "/{id}/files", id).param("path", name))
                .andExpect(status().isOk())
                .andExpect(content().bytes(source.getBytes(UTF_8)));
        mvc.perform(get(API + "/{id}/files", id).param("path", "data"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").isString());
        mvc.perform(get(API + "/{id}/files", id).param("path", "../refactoring.json"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url + "/git", id)
                        .contentType(APPLICATION_JSON)
                        .content("{\"repository\":\"https://127.0.0.1/test.git\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsGitMetadataSelectedAsTheUploadRoot() throws Exception {
        UUID id = create();
        mvc.perform(multipart(API + "/{id}/loading/upload", id)
                        .part(new MockPart("directoryName", ".git".getBytes(UTF_8)))
                        .part(new MockPart("paths", "[\"HEAD\"]".getBytes(UTF_8)))
                        .file("files", "ref: refs/heads/main".getBytes(UTF_8)))
                .andExpect(status().isBadRequest());
        assertEquals(LoadingStatus.State.PENDING, awaitLoading(id).status());
    }

    @Test
    void restartsOnlyTheCurrentResultAndAllowsRetryAfterGitFails() throws Exception {
        UUID id = create();
        String loading = API + "/{id}/loading";
        String file = API + "/{id}/files";
        String git = "{\"repository\":\"https://127.0.0.1/test.git\"}";
        mvc.perform(post(loading + "/git", id)
                        .queryParam("restartOf", "2026-01-01T00:00:00Z")
                        .contentType(APPLICATION_JSON)
                        .content(git))
                .andExpect(status().isConflict());
        mvc.perform(multipart(loading + "/upload", id)
                        .part(new MockPart("directoryName", "Original".getBytes(UTF_8)))
                        .part(new MockPart("paths", "[\"old\"]".getBytes(UTF_8)))
                        .file("files", "before".getBytes(UTF_8)))
                .andExpect(status().isAccepted());
        LoadingResult saved = awaitLoading(id).result();
        String restartOf = saved.completedAt().toString();
        mvc.perform(post(loading + "/git", id)
                        .queryParam("restartOf", restartOf)
                        .contentType(APPLICATION_JSON)
                        .content(git))
                .andExpect(status().isAccepted());
        LoadingStatus failed = awaitLoading(id);
        assertEquals(LoadingStatus.State.FAILED, failed.status());
        assertNotNull(failed.error());
        assertNotNull(failed.details());
        assertEquals(saved, failed.result());
        mvc.perform(get(file, id).param("path", "old"))
                .andExpect(status().isOk())
                .andExpect(content().string("before"));
        mvc.perform(multipart(loading + "/upload", id)
                        .part(new MockPart("directoryName", "Replacement".getBytes(UTF_8)))
                        .part(new MockPart("paths", "[\"new\"]".getBytes(UTF_8)))
                        .file("files", "after".getBytes(UTF_8))
                        .queryParam("restartOf", restartOf))
                .andExpect(status().isAccepted());
        LoadingStatus completed = awaitLoading(id);
        assertEquals(LoadingStatus.State.COMPLETED, completed.status(), completed.details());
        assertEquals("Replacement", completed.result().source().directoryName());
        mvc.perform(get(file, id).param("path", "new").queryParam("completedAt", restartOf))
                .andExpect(status().isConflict());
        mvc.perform(get(file, id).param("path", "new"))
                .andExpect(status().isOk())
                .andExpect(content().string("after"));
        mvc.perform(get(file, id).param("path", "old")).andExpect(status().isNotFound());
        mvc.perform(multipart(loading + "/upload", id)
                        .part(new MockPart("directoryName", "Stale".getBytes(UTF_8)))
                        .part(new MockPart("paths", "[]".getBytes(UTF_8)))
                        .queryParam("restartOf", restartOf))
                .andExpect(status().isConflict());
        assertEquals(completed, awaitLoading(id));
    }

    @Test
    void gitErrorsLeaveTheWorkspaceAvailable() throws Exception {
        UUID id = create();
        mvc.perform(post(API + "/{id}/loading/git", id)
                        .contentType(APPLICATION_JSON)
                        .content("{\"repository\":\"https://127.0.0.1/test.git\"}"))
                .andExpect(status().isAccepted());
        assertEquals(LoadingStatus.State.FAILED, awaitLoading(id).status());
        mvc.perform(get(API + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastCompletedStage").isEmpty());
    }

    private UUID create() throws Exception {
        byte[] response = mvc.perform(post(API).contentType(APPLICATION_JSON).content("{\"name\":\"Sample\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        return mapper.readValue(response, Refactoring.class).id();
    }

    private LoadingStatus awaitLoading(UUID id) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            byte[] response = mvc.perform(get(API + "/{id}/loading", id))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsByteArray();
            LoadingStatus status = mapper.readValue(response, LoadingStatus.class);
            if (status.status() != LoadingStatus.State.RUNNING) {
                return status;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Loading never finished.");
    }
}
