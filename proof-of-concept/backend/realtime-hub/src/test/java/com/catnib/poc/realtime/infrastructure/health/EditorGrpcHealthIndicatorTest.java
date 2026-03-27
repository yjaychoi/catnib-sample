package com.catnib.poc.realtime.infrastructure.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.contracts.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.security.core.context.SecurityContextHolder;

class EditorGrpcHealthIndicatorTest {

  @SuppressWarnings("unchecked")
  private static Function<ResourceAccessRequest, AccessResponse> mockAuthzCheck() {
    return (Function<ResourceAccessRequest, AccessResponse>) mock(Function.class);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void healthUpWhenServiceReachable() {
    Function<ResourceAccessRequest, AccessResponse> authzCheck = mockAuthzCheck();
    when(authzCheck.apply(any())).thenReturn(AccessResponse.newBuilder().setAllowed(true).build());

    EditorGrpcHealthIndicator indicator =
        new EditorGrpcHealthIndicator(authzCheck, new DefaultPrincipalContext());
    Health health = indicator.health();

    ArgumentCaptor<ResourceAccessRequest> requestCaptor =
        ArgumentCaptor.forClass(ResourceAccessRequest.class);
    verify(authzCheck).apply(requestCaptor.capture());
    assertThat(requestCaptor.getValue().getResourceTypeEnum())
        .isEqualTo(ResourceType.PROJECT.toProto());
    assertThat(requestCaptor.getValue().getAction()).isEqualTo(ResourceAction.SUBSCRIBE);
    assertThat(health.getStatus()).isEqualTo(org.springframework.boot.health.contributor.Status.UP);
    assertThat(health.getDetails()).containsEntry("grpc", "Editor service reachable");
  }

  @Test
  void healthDownWhenServiceUnreachable() {
    Function<ResourceAccessRequest, AccessResponse> authzCheck = mockAuthzCheck();
    when(authzCheck.apply(any())).thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

    EditorGrpcHealthIndicator indicator =
        new EditorGrpcHealthIndicator(authzCheck, new DefaultPrincipalContext());
    Health health = indicator.health();

    assertThat(health.getStatus())
        .isEqualTo(org.springframework.boot.health.contributor.Status.DOWN);
    assertThat(health.getDetails()).containsEntry("grpc", "Editor service unreachable");
    assertThat(health.getDetails()).containsEntry("grpc_status", "UNAVAILABLE");
  }
}
