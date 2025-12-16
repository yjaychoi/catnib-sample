package com.catnib.poc.editor.api.rest.relaygreeting;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.editor.dto.relaygreeting.GreetingInfo;
import com.catnib.poc.editor.usecase.relaygreeting.RelayGreeting;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller that relays greeting requests to the TM service via gRPC. */
@RelayGreetingRestController
public class RelayGreetingController {

  private final RelayGreeting relayGreeting;

  RelayGreetingController(RelayGreeting relayGreeting) {
    this.relayGreeting = relayGreeting;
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
                schema = @Schema(implementation = GreetingInfo.class))),
    @ApiResponse(
        responseCode = "503",
        description = "TM service unavailable via gRPC",
        content = @Content)
  })
  @GetMapping("/hello")
  GreetingInfo hello(
      @Parameter(description = "Name to include in the greeting", example = "world")
          @RequestParam(defaultValue = "world")
          String name) {
    HelloRequest request = HelloRequest.newBuilder().setName(name).build();
    HelloResponse response = relayGreeting.execute(request);
    return new GreetingInfo(response.getMessage());
  }
}
