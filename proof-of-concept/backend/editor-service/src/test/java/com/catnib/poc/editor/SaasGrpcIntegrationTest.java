package com.catnib.poc.editor;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test for gRPC communication in SaaS mode.
 *
 * <p>Uses H2 in-memory database and starts a mock gRPC server to simulate the TM service.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.SAAS)
class SaasGrpcIntegrationTest {

    private static final int GRPC_TEST_PORT = 19091;

    private static Server grpcServer;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        // H2 in-memory database (no Docker needed)
        registry.add(
                "spring.datasource.url",
                () ->
                        "jdbc:h2:mem:grpctest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;"
                                + "INIT=CREATE SCHEMA IF NOT EXISTS catnib_editor\\;SET SCHEMA catnib_editor");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.hikari.schema", () -> "CATNIB_EDITOR");
        // Use Hibernate DDL instead of Flyway
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.H2Dialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> "CATNIB_EDITOR");
        registry.add("spring.flyway.enabled", () -> false);
        // gRPC config
        registry.add("tm.grpc.host", () -> "localhost");
        registry.add("tm.grpc.port", () -> GRPC_TEST_PORT);
    }

    @BeforeAll
    static void startGrpcServer() throws Exception {
        grpcServer =
                ServerBuilder.forPort(GRPC_TEST_PORT)
                        .addService(
                                new TmHelloServiceGrpc.TmHelloServiceImplBase() {
                                    @Override
                                    public void sayHello(
                                            HelloRequest request,
                                            StreamObserver<HelloResponse> responseObserver) {
                                        responseObserver.onNext(
                                                HelloResponse.newBuilder()
                                                        .setMessage(
                                                                "Hello from TM: "
                                                                        + request.getName())
                                                        .build());
                                        responseObserver.onCompleted();
                                    }
                                })
                        .build()
                        .start();
    }

    @AfterAll
    static void stopGrpcServer() {
        if (grpcServer != null) {
            grpcServer.shutdown();
        }
    }

    @LocalServerPort private int port;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient =
                WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void grpcHelloEndpointShouldCallRemoteService() {
        webTestClient
                .get()
                .uri("/api/v1/grpc/hello?name=saas-test")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.message")
                .isEqualTo("Hello from TM: saas-test");
    }

    @Test
    void multipleGrpcCallsShouldSucceed() {
        for (int i = 0; i < 5; i++) {
            webTestClient
                    .get()
                    .uri("/api/v1/grpc/hello?name=saas-call-" + i)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody()
                    .jsonPath("$.message")
                    .isEqualTo("Hello from TM: saas-call-" + i);
        }
    }
}
