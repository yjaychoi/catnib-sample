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
import com.catnib.poc.editor.dto.relaygreeting.GreetingInfo;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class RelayGreetingTest {

  @SuppressWarnings("unchecked")
  private final Function<HelloRequest, HelloResponse> tmClient = mock(Function.class);

  private final RelayGreeting relayGreeting = new RelayGreeting(tmClient);

  @Test
  void execute_returnsLocalGreeting_whenNameIsLocal() {
    String name = "local";

    GreetingInfo response = relayGreeting.execute(name);

    assertThat(response.message()).isEqualTo("Hello from Editor (Local)");
    verify(tmClient, never()).apply(any());
  }

  @Test
  void execute_throwsException_whenNameIsError() {
    String name = "error";

    assertThatThrownBy(() -> relayGreeting.execute(name))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Simulated error");

    verify(tmClient, never()).apply(any());
  }

  @Test
  void execute_relaysAndEnhancesMessage_whenNormalName() {
    String name = "world";
    HelloRequest request = HelloRequest.newBuilder().setName(name).build();
    HelloResponse tmResponse =
        HelloResponse.newBuilder().setMessage("Hello from TM: world").build();

    when(tmClient.apply(request)).thenReturn(tmResponse);

    GreetingInfo response = relayGreeting.execute(name);

    assertThat(response.message()).isEqualTo("Hello from TM: world [Relayed via Editor]");
    verify(tmClient).apply(request);
  }
}
