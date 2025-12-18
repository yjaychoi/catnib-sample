package com.catnib.poc.editor.usecase.relaygreeting;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.editor.dto.relaygreeting.GreetingInfo;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * Use case for relaying greetings to the TM service.
 *
 * <p>This use case demonstrates the "relay pattern" where one service receives a request, performs
 * some pre/post-processing, and delegates to another service via gRPC.
 */
@Service
public class RelayGreeting {

  private final Function<HelloRequest, HelloResponse> tmClient;

  public RelayGreeting(Function<HelloRequest, HelloResponse> tmClient) {
    this.tmClient = tmClient;
  }

  public GreetingInfo execute(String name) {
    if ("error".equalsIgnoreCase(name)) {
      throw new IllegalArgumentException("Simulated error in RelayGreeting");
    }

    if ("local".equalsIgnoreCase(name)) {
      return new GreetingInfo("Hello from Editor (Local)");
    }

    HelloRequest request = HelloRequest.newBuilder().setName(name).build();
    HelloResponse response = tmClient.apply(request);

    // Post-processing logic
    String enhancedMessage = response.getMessage() + " [Relayed via Editor]";
    return new GreetingInfo(enhancedMessage);
  }
}
