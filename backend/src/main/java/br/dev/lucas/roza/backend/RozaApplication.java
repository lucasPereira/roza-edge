package br.dev.lucas.roza.backend;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@SpringBootApplication
@OpenAPIDefinition(servers = @Server(url = "/"))
@Controller
public class RozaApplication {
    public static void main(String[] args) {
        SpringApplication.run(RozaApplication.class, args);
    }

    @GetMapping("/refactorings/{id}")
    String workspace() {
        return "forward:/index.html";
    }
}
