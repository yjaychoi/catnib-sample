package com.catnib.poc.desktop;

import com.catnib.poc.common.ProfileNames;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test for gRPC communication in desktop mode.
 *
 * <p>Verifies that the in-process gRPC transport works correctly when editor-service and tm-service
 * components run in the same JVM.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.DESKTOP)
class DesktopGrpcIntegrationTest {

    @LocalServerPort private int port;

    private WebTestClient webTestClient;

    @TempDir
    @SuppressWarnings("NullAway.Init") // Initialized by JUnit before tests
    static Path tempDir;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "catnib.datasource.contexts.editor-service.url",
                () -> "jdbc:sqlite:" + tempDir.resolve("editor.db"));
        registry.add(
                "catnib.datasource.contexts.tm-service.url",
                () -> "jdbc:sqlite:" + tempDir.resolve("tm.db"));
        // Use create-drop instead of validate for tests to avoid Flyway dependency
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @BeforeEach
    void setUp() {
        this.webTestClient =
                WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void grpcHelloEndpointShouldWork() {
        webTestClient
                .get()
                .uri("/api/v1/grpc/hello?name=desktop-test")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.message")
                .isEqualTo("Hello from TM: desktop-test");
    }

    @Test
    void multipleGrpcCallsShouldSucceed() {
        for (int i = 0; i < 5; i++) {
            webTestClient
                    .get()
                    .uri("/api/v1/grpc/hello?name=call-" + i)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.message")
                    .isEqualTo("Hello from TM: call-" + i);
        }
    }

    @Test
    void grpcEndpointWithSpecialCharactersShouldWork() {
        webTestClient
                .get()
                .uri("/api/v1/grpc/hello?name=hello world")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.message")
                .isEqualTo("Hello from TM: hello world");
    }
}
