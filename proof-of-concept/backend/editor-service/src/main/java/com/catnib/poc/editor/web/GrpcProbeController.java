package com.catnib.poc.editor.web;

import com.catnib.poc.editor.grpc.TmGrpcClient;
import io.swagger.v3.oas.annotations.Operation;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/grpc")
public class GrpcProbeController {

    private final TmGrpcClient client;

    GrpcProbeController(TmGrpcClient client) {
        this.client = client;
    }

    @Operation(operationId = "getApiV1GrpcHello")
    @GetMapping("/hello")
    Map<String, String> hello(@RequestParam(defaultValue = "world") String name) {
        String message = client.sayHello(name);
        return Map.of("message", message);
    }
}
