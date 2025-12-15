package com.catnib.poc.editor.api.rest.hello;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.editor.dto.hello.HelloData;
import com.catnib.poc.editor.usecase.hello.RelayHello;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@HelloRestController
public class RelayHelloController {

  private final RelayHello relayHello;

  RelayHelloController(RelayHello relayHello) {
    this.relayHello = relayHello;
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
                schema = @Schema(implementation = HelloData.class))),
    @ApiResponse(
        responseCode = "503",
        description = "TM service unavailable via gRPC",
        content = @Content)
  })
  @GetMapping("/hello")
  HelloData hello(
      @Parameter(description = "Name to include in the greeting", example = "world")
          @RequestParam(defaultValue = "world")
          String name) {
    HelloRequest request = HelloRequest.newBuilder().setName(name).build();
    HelloResponse response = relayHello.execute(request);
    return new HelloData(response.getMessage());
  }
}
