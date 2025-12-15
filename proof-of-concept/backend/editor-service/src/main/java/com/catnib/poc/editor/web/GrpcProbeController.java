package com.catnib.poc.editor.web;

import com.catnib.poc.editor.grpc.TmGrpcClient;
import com.catnib.poc.editor.web.dto.GrpcHelloResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for probing gRPC connectivity.
 *
 * <p>Provides an endpoint to verify gRPC communication with the TM service. In desktop mode, uses
 * in-process gRPC. In SaaS mode, connects to the TM service over the network.
 */
@RestController
@RequestMapping("/api/v1/grpc")
@Tag(name = "gRPC Probe", description = "Endpoints for testing gRPC connectivity to TM service")
public class GrpcProbeController {

  private final TmGrpcClient client;

  GrpcProbeController(TmGrpcClient client) {
    this.client = client;
  }

  @Operation(
      operationId = "getApiV1GrpcHello",
      summary = "Test gRPC connectivity",
      description =
          "Sends a hello request to the TM service via gRPC and returns the greeting. "
              + "This is useful for verifying that gRPC communication is working "
              + "correctly between the Editor and TM services.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully received greeting from TM service",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = GrpcHelloResponse.class))),
    @ApiResponse(
        responseCode = "503",
        description = "TM service unavailable via gRPC",
        content = @Content)
  })
  @GetMapping("/hello")
  GrpcHelloResponse hello(
      @Parameter(description = "Name to include in the greeting", example = "world")
          @RequestParam(defaultValue = "world")
          String name) {
    String message = client.sayHello(name);
    return new GrpcHelloResponse(message);
  }
}
