package com.catnib.poc.editor.usecase.hello;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/** Use case for testing connectivity to the TM service. */
@Service
public class RelayHello {

  private final Function<HelloRequest, HelloResponse> tmClient;

  public RelayHello(Function<HelloRequest, HelloResponse> tmClient) {
    this.tmClient = tmClient;
  }

  public HelloResponse execute(HelloRequest request) {
    if ("error".equalsIgnoreCase(request.getName())) {
      throw new IllegalArgumentException("Simulated error in RelayHello");
    }

    if ("local".equalsIgnoreCase(request.getName())) {
      return HelloResponse.newBuilder().setMessage("Hello from Editor (Local)").build();
    }

    HelloResponse response = tmClient.apply(request);

    // Post-processing logic
    String enhancedMessage = response.getMessage() + " [Relayed via Editor]";
    return HelloResponse.newBuilder().setMessage(enhancedMessage).build();
  }
}
