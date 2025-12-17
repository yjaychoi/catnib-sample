package com.catnib.poc.editor.api.rest.event;

import com.catnib.poc.editor.dto.event.LastEventInfo;
import com.catnib.poc.editor.usecase.event.GetLastEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.web.bind.annotation.GetMapping;

@EventRestController
public class GetLastEventController {

  private final GetLastEvent getLastEvent;

  GetLastEventController(GetLastEvent getLastEvent) {
    this.getLastEvent = getLastEvent;
  }

  @Operation(
      operationId = "getApiV1LastEvent",
      summary = "Get the last event",
      description =
          "Retrieves the last event received on the event bus. Returns null values "
              + "if no event has been received yet. This is useful for verifying "
              + "that the event bus is functioning correctly.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Last event retrieved (may have null fields if no event received)")
  })
  @GetMapping("/last")
  LastEventInfo last() {
    return getLastEvent.execute();
  }
}
