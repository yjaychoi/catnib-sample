package com.catnib.poc.editor.api.rest.event;

import com.catnib.poc.editor.dto.event.PublishEventCommand;
import com.catnib.poc.editor.usecase.event.PublishEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@EventRestController
public class PublishEventController {

  private final PublishEvent publishEvent;

  PublishEventController(PublishEvent publishEvent) {
    this.publishEvent = publishEvent;
  }

  @Operation(
      operationId = "publishApiV1Event",
      summary = "Publish an event",
      description =
          "Publishes an event to the event bus. In desktop mode, uses an in-memory "
              + "event bus. In SaaS mode, publishes to Kafka. The event is echoed back "
              + "and can be retrieved via the GET /last endpoint.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "202",
        description = "Event accepted for publishing",
        content = @Content)
  })
  @PostMapping("/publish")
  ResponseEntity<Void> publish(@RequestBody PublishEventCommand command) {
    publishEvent.execute(command);
    return ResponseEntity.accepted().build();
  }
}
