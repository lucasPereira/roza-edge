package br.dev.lucas.roza.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiTest {
    @TempDir
    static Path root;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("roza.workspaces", root::toString);
    }

    @Test
    void exportsTheApiUsedByTheFrontend(@LocalServerPort int port) throws IOException, InterruptedException {
        URI endpoint = URI.create("http://127.0.0.1:%d/v3/api-docs".formatted(port));
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(endpoint).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode(), response.body());
            JsonNode contract = JsonMapper.shared().readTree(response.body());
            assertEquals("/", contract.at("/servers/0/url").asString());
            assertTrue(contract.path("paths").has("/api/refactorings/{id}/loading"));
            assertTrue(contract.path("components").path("schemas").has("LoadingResult"));
            String destination = System.getProperty("roza.contract");
            if (destination != null) {
                Files.writeString(Path.of(destination), response.body());
            }
        }
    }
}
