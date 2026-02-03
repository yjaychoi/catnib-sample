package com.catnib.poc.realtime.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.security.DefaultPrincipalContext;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("NullAway.Init") // Mockito initializes @Mock fields
class CheckResourceAccessTest {

  @Mock private Function<ResourceAccessRequest, AccessResponse> authorizationCheck;

  @Mock private CacheStore<Boolean> cacheStore;

  private CheckResourceAccess checkResourceAccess;

  private static final String TENANT_ID = UUID.randomUUID().toString();
  private static final String USER_ID = UUID.randomUUID().toString();
  private static final String RESOURCE_ID = "resource-789";

  @BeforeEach
  void setUp() {
    checkResourceAccess =
        new CheckResourceAccess(authorizationCheck, cacheStore, new DefaultPrincipalContext());
  }

  @Test
  void shouldReturnAllowWhenAuthorizationServiceAllows() {
    // Given
    AccessResponse response = AccessResponse.newBuilder().setAllowed(true).build();
    when(authorizationCheck.apply(any())).thenReturn(response);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
    assertThat(result.reason()).isEmpty();
  }

  @Test
  void shouldReturnDenyWhenAuthorizationServiceDenies() {
    // Given
    AccessResponse response =
        AccessResponse.newBuilder().setAllowed(false).setReason("User not owner").build();
    when(authorizationCheck.apply(any())).thenReturn(response);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.DENIED);
    assertThat(result.reason()).isEqualTo("User not owner");
  }

  @Test
  void shouldReturnErrorWhenGrpcServiceUnavailable() {
    // Given
    StatusRuntimeException exception =
        new StatusRuntimeException(Status.UNAVAILABLE.withDescription("Service down"));
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Authorization service unavailable");
  }

  @Test
  void shouldReturnErrorWhenGrpcDeadlineExceeded() {
    // Given
    StatusRuntimeException exception =
        new StatusRuntimeException(Status.DEADLINE_EXCEEDED.withDescription("Timeout"));
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Authorization check timed out");
  }

  @Test
  void shouldReturnErrorWhenGrpcReturnsNotFound() {
    // Given
    StatusRuntimeException exception =
        new StatusRuntimeException(Status.NOT_FOUND.withDescription("Resource not found"));
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Resource not found");
  }

  @Test
  void shouldReturnErrorWhenGrpcReturnsPermissionDenied() {
    // Given
    StatusRuntimeException exception =
        new StatusRuntimeException(Status.PERMISSION_DENIED.withDescription("Forbidden"));
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Permission denied by authorization service");
  }

  @Test
  void shouldReturnErrorWhenGrpcReturnsInvalidArgument() {
    // Given
    StatusRuntimeException exception =
        new StatusRuntimeException(Status.INVALID_ARGUMENT.withDescription("Bad request"));
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Invalid authorization request");
  }

  @Test
  void shouldReturnErrorOnUnexpectedException() {
    // Given
    when(authorizationCheck.apply(any())).thenThrow(new RuntimeException("Unexpected error"));
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).contains("Authorization service error");
  }

  @Test
  void shouldCacheAllowedResults() {
    // Given
    AccessResponse response = AccessResponse.newBuilder().setAllowed(true).build();
    when(authorizationCheck.apply(any())).thenReturn(response);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    checkResourceAccess.canAccessResource(
        TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<Boolean> valueCaptor = ArgumentCaptor.forClass(Boolean.class);
    ArgumentCaptor<CacheWriteOptions> optionsCaptor =
        ArgumentCaptor.forClass(CacheWriteOptions.class);

    verify(cacheStore).put(keyCaptor.capture(), valueCaptor.capture(), optionsCaptor.capture());
    assertThat(keyCaptor.getValue()).contains("authz:");
    assertThat(valueCaptor.getValue()).isTrue();
  }

  @Test
  void shouldCacheDeniedResults() {
    // Given
    AccessResponse response =
        AccessResponse.newBuilder().setAllowed(false).setReason("Denied").build();
    when(authorizationCheck.apply(any())).thenReturn(response);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    checkResourceAccess.canAccessResource(
        TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    ArgumentCaptor<Boolean> valueCaptor = ArgumentCaptor.forClass(Boolean.class);
    verify(cacheStore).put(any(), valueCaptor.capture(), any());
    assertThat(valueCaptor.getValue()).isFalse();
  }

  @Test
  void shouldNotCacheErrorResults() {
    // Given
    StatusRuntimeException exception = new StatusRuntimeException(Status.UNAVAILABLE);
    when(authorizationCheck.apply(any())).thenThrow(exception);
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.empty());

    // When
    checkResourceAccess.canAccessResource(
        TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    verify(cacheStore, never()).put(any(), any(), any());
  }

  @Test
  void shouldReturnCachedAllowedResult() {
    // Given
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.of(true));

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
    verify(authorizationCheck, never()).apply(any());
  }

  @Test
  void shouldReturnCachedDeniedResult() {
    // Given
    when(cacheStore.getIfPresent(any())).thenReturn(Optional.of(false));

    // When
    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.DENIED);
    assertThat(result.reason()).isEqualTo("Cached denial");
    verify(authorizationCheck, never()).apply(any());
  }

  @SuppressWarnings("NullAway") // Intentionally passing null to test optional cache
  @Test
  void shouldWorkWithoutCacheStore() {
    // Given
    CheckResourceAccess noCacheInstance =
        new CheckResourceAccess(authorizationCheck, null, new DefaultPrincipalContext());
    AccessResponse response = AccessResponse.newBuilder().setAllowed(true).build();
    when(authorizationCheck.apply(any())).thenReturn(response);

    // When
    AuthzResult result =
        noCacheInstance.canAccessResource(
            TENANT_ID, USER_ID, ResourceTypes.TRANSLATION_MEMORY, RESOURCE_ID);

    // Then
    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
  }
}
