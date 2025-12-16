package com.catnib.poc.editor.usecase.relaygreeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class RelayGreetingTest {

  @SuppressWarnings("unchecked")
  private final Function<HelloRequest, HelloResponse> tmClient = mock(Function.class);

  private final RelayGreeting relayGreeting = new RelayGreeting(tmClient);

  @Test
  void execute_returnsLocalGreeting_whenNameIsLocal() {
    HelloRequest request = HelloRequest.newBuilder().setName("local").build();

    HelloResponse response = relayGreeting.execute(request);

    assertThat(response.getMessage()).isEqualTo("Hello from Editor (Local)");
    verify(tmClient, never()).apply(any());
  }

  @Test
  void execute_throwsException_whenNameIsError() {
    HelloRequest request = HelloRequest.newBuilder().setName("error").build();

    assertThatThrownBy(() -> relayGreeting.execute(request))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Simulated error");

    verify(tmClient, never()).apply(any());
  }

  @Test
  void execute_relaysAndEnhancesMessage_whenNormalName() {
    HelloRequest request = HelloRequest.newBuilder().setName("world").build();
    HelloResponse tmResponse =
        HelloResponse.newBuilder().setMessage("Hello from TM: world").build();

    when(tmClient.apply(request)).thenReturn(tmResponse);

    HelloResponse response = relayGreeting.execute(request);

    assertThat(response.getMessage()).isEqualTo("Hello from TM: world [Relayed via Editor]");
    verify(tmClient).apply(request);
  }
}
