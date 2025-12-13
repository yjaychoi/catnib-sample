package com.catnib.poc.editor.web;

import com.catnib.poc.editor.grpc.TmGrpcClient;
import com.catnib.poc.editor.web.dto.GrpcHelloResponse;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for probing gRPC connectivity.
 * <p>
 * Provides an endpoint to verify gRPC communication with the TM service.
 */
@RestController
@RequestMapping("/api/v1/grpc")
public class GrpcProbeController {

    private final TmGrpcClient client;

    GrpcProbeController(TmGrpcClient client) {
        this.client = client;
    }

    @Operation(operationId = "getApiV1GrpcHello")
    @GetMapping("/hello")
    GrpcHelloResponse hello(@RequestParam(defaultValue = "world") String name) {
        String message = client.sayHello(name);
        return new GrpcHelloResponse(message);
    }
}
