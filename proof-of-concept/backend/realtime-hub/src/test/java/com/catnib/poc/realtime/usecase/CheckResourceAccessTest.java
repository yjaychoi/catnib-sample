package com.catnib.poc.realtime.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.Authorities;
import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.common.security.DefaultPrincipalContext;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.List;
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
@SuppressWarnings("NullAway.Init")
class CheckResourceAccessTest {

  @Mock private Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck;
  @Mock private Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck;
  @Mock private CacheStore<Object> cacheStore;

  private CheckResourceAccess checkResourceAccess;

  private static final String TENANT_ID = UUID.randomUUID().toString();
  private static final String USER_ID = UUID.randomUUID().toString();
  private static final String RESOURCE_ID = UUID.randomUUID().toString();

  @BeforeEach
  void setUp() {
    checkResourceAccess =
        new CheckResourceAccess(
            tmAuthorizationCheck,
            editorAuthorizationCheck,
            cacheStore,
            new DefaultPrincipalContext(),
            300);
  }

  @Test
  void shouldUseTmClientForTranslationMemoryResources() {
    when(tmAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.TRANSLATION_MEMORY,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isTrue();
    verify(tmAuthorizationCheck).apply(any());
    verify(editorAuthorizationCheck, never()).apply(any());
  }

  @Test
  void shouldUseEditorClientForProjectResources() {
    when(editorAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.PROJECT,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isTrue();
    verify(editorAuthorizationCheck).apply(any());
    verify(tmAuthorizationCheck, never()).apply(any());
  }

  @Test
  void shouldUseEditorClientForDocumentResources() {
    when(editorAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.DOCUMENT,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isTrue();
    verify(tmAuthorizationCheck, never()).apply(any());
    verify(editorAuthorizationCheck).apply(any());
  }

  @Test
  void shouldReturnErrorWhenGrpcUnavailable() {
    when(tmAuthorizationCheck.apply(any()))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE.withDescription("Service down")));
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.TRANSLATION_MEMORY,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ERROR);
    assertThat(result.reason()).isEqualTo("Authorization service unavailable");
  }

  @Test
  void shouldNotCacheErrorResults() {
    when(tmAuthorizationCheck.apply(any()))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());

    checkResourceAccess.canAccessResource(
        TENANT_ID,
        USER_ID,
        ResourceType.TRANSLATION_MEMORY,
        RESOURCE_ID,
        ResourceAction.SUBSCRIBE,
        List.of(Authorities.SCOPE_READ));

    verify(cacheStore, never()).put(any(), any(), any());
  }

  @Test
  void shouldReturnCachedAllowedResult() {
    when(cacheStore.getIfPresent(any(), any(TypeReference.class)))
        .thenReturn(Optional.of(new CachedAuthzDecision(true, "")));

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.TRANSLATION_MEMORY,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
    verify(tmAuthorizationCheck, never()).apply(any());
  }

  @Test
  void shouldReturnCachedDeniedReason() {
    when(cacheStore.getIfPresent(any(), any(TypeReference.class)))
        .thenReturn(Optional.of(new CachedAuthzDecision(false, "Owner access required")));

    AuthzResult result =
        checkResourceAccess.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.TRANSLATION_MEMORY,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isFalse();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.DENIED);
    assertThat(result.reason()).isEqualTo("Owner access required");
    verify(tmAuthorizationCheck, never()).apply(any());
  }

  @Test
  void shouldUseVersionedActionAwareCacheKeyAndStructuredDecision() {
    when(cacheStore.getIfPresent(any(), any(TypeReference.class))).thenReturn(Optional.empty());
    when(tmAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());

    checkResourceAccess.canAccessResource(
        TENANT_ID,
        USER_ID,
        ResourceType.TRANSLATION_MEMORY,
        RESOURCE_ID,
        ResourceAction.SUBSCRIBE,
        List.of(Authorities.SCOPE_READ));

    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<Object> valueCaptor = ArgumentCaptor.forClass(Object.class);
    ArgumentCaptor<CacheWriteOptions> optionsCaptor =
        ArgumentCaptor.forClass(CacheWriteOptions.class);

    verify(cacheStore).put(keyCaptor.capture(), valueCaptor.capture(), optionsCaptor.capture());
    assertThat(keyCaptor.getValue())
        .isEqualTo(
            "authz:v2:"
                + TENANT_ID
                + ":"
                + ResourceType.TRANSLATION_MEMORY.wireValue()
                + ":"
                + RESOURCE_ID
                + ":"
                + ResourceAction.SUBSCRIBE.name()
                + ":"
                + USER_ID);
    assertThat(valueCaptor.getValue()).isEqualTo(new CachedAuthzDecision(true, ""));
    assertThat(optionsCaptor.getValue().ttl()).isNotNull();
  }

  @Test
  void shouldUseTypedCacheReadPath() {
    when(cacheStore.getIfPresent(any(), any(TypeReference.class)))
        .thenReturn(Optional.of(new CachedAuthzDecision(true, "")));

    checkResourceAccess.canAccessResource(
        TENANT_ID,
        USER_ID,
        ResourceType.TRANSLATION_MEMORY,
        RESOURCE_ID,
        ResourceAction.SUBSCRIBE,
        List.of(Authorities.SCOPE_READ));

    verify(cacheStore).getIfPresent(any(), any(TypeReference.class));
    verify(cacheStore, never()).getIfPresent(any());
  }

  @Test
  void invalidateAuthzCache_shouldInvalidateAllActionVariantsForSpecificUser() {
    checkResourceAccess.invalidateAuthzCache(
        TENANT_ID, USER_ID, ResourceType.TRANSLATION_MEMORY, RESOURCE_ID);

    for (ResourceAction action : ResourceAction.values()) {
      verify(cacheStore)
          .invalidate(
              "authz:v2:"
                  + TENANT_ID
                  + ":"
                  + ResourceType.TRANSLATION_MEMORY.wireValue()
                  + ":"
                  + RESOURCE_ID
                  + ":"
                  + action.name()
                  + ":"
                  + USER_ID);
    }
  }

  @Test
  void invalidateAuthzCacheForTenantResource_shouldUseVersionedTenantResourcePrefix() {
    checkResourceAccess.invalidateAuthzCacheForTenantResource(
        TENANT_ID, ResourceType.TRANSLATION_MEMORY, RESOURCE_ID);

    verify(cacheStore)
        .invalidateByPrefix(
            "authz:v2:"
                + TENANT_ID
                + ":"
                + ResourceType.TRANSLATION_MEMORY.wireValue()
                + ":"
                + RESOURCE_ID
                + ":");
  }

  @SuppressWarnings("NullAway")
  @Test
  void shouldWorkWithoutCacheStore() {
    CheckResourceAccess noCache =
        new CheckResourceAccess(
            tmAuthorizationCheck,
            editorAuthorizationCheck,
            null,
            new DefaultPrincipalContext(),
            300);
    when(tmAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());

    AuthzResult result =
        noCache.canAccessResource(
            TENANT_ID,
            USER_ID,
            ResourceType.TRANSLATION_MEMORY,
            RESOURCE_ID,
            ResourceAction.SUBSCRIBE,
            List.of(Authorities.SCOPE_READ));

    assertThat(result.allowed()).isTrue();
    assertThat(result.type()).isEqualTo(AuthzResult.ResultType.ALLOWED);
  }
}
