package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.realtime.security.AuthorizationChannelInterceptor;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import com.catnib.poc.realtime.usecase.AuthzResult;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for realtime-hub WebSocket components.
 *
 * <p>These are simple unit tests that don't require Spring context. The full integration testing is
 * done in desktop-bundle where the complete application context is available.
 */
class StompWebSocketConfigTest {

  @Test
  void webSocketHandshakeInterceptorInstantiates() {
    WebSocketHandshakeInterceptor interceptor = new WebSocketHandshakeInterceptor();
    assertThat(interceptor).isNotNull();
  }

  @Test
  void authorizationChannelInterceptorInstantiates() {
    CheckResourceAccess mockUseCase = mock(CheckResourceAccess.class);
    AuthorizationChannelInterceptor interceptor = new AuthorizationChannelInterceptor(mockUseCase);
    assertThat(interceptor).isNotNull();
  }

  @Test
  void checkResourceAccessMockableForTests() {
    CheckResourceAccess mockUseCase = mock(CheckResourceAccess.class);
    when(mockUseCase.canAccessResource("tenant", "user", "TM", "tm-id"))
        .thenReturn(AuthzResult.allow());
    AuthzResult result = mockUseCase.canAccessResource("tenant", "user", "TM", "tm-id");
    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
  }
}
