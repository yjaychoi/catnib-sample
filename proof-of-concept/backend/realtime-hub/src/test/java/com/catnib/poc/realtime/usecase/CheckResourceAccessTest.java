package com.catnib.poc.realtime.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.cache.CacheLookup;
import com.catnib.poc.platform.cache.CacheRegion;
import com.catnib.poc.platform.cache.CacheValue;
import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.List;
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
  @Mock private CacheRegion<CachedAuthzDecision> cacheRegion;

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
            cacheRegion,
            new DefaultPrincipalContext());
  }

  @Test
  void shouldUseTmClientForTranslationMemoryResources() {
    when(tmAuthorizationCheck.apply(any()))
        .thenReturn(AccessResponse.newBuilder().setAllowed(true).build());
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());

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
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());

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
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());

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
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());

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
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());

    checkResourceAccess.canAccessResource(
        TENANT_ID,
        USER_ID,
        ResourceType.TRANSLATION_MEMORY,
        RESOURCE_ID,
        ResourceAction.SUBSCRIBE,
        List.of(Authorities.SCOPE_READ));

    verify(cacheRegion, never()).put(any(), any(), any());
  }

  @Test
  void shouldReturnCachedAllowedResult() {
    when(cacheRegion.getIfPresent(any()))
        .thenReturn(CacheLookup.hit(new CachedAuthzDecision(true, "")));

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
    when(cacheRegion.getIfPresent(any()))
        .thenReturn(CacheLookup.hit(new CachedAuthzDecision(false, "Owner access required")));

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
    when(cacheRegion.getIfPresent(any())).thenReturn(CacheLookup.miss());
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
    ArgumentCaptor<ResourceAccessRequest> requestCaptor =
        ArgumentCaptor.forClass(ResourceAccessRequest.class);
    ArgumentCaptor<CacheValue<CachedAuthzDecision>> valueCaptor = cacheValueCaptor();
    ArgumentCaptor<CacheWriteRequest> cacheWriteRequestCaptor =
        ArgumentCaptor.forClass(CacheWriteRequest.class);

    verify(tmAuthorizationCheck).apply(requestCaptor.capture());
    verify(cacheRegion)
        .put(keyCaptor.capture(), valueCaptor.capture(), cacheWriteRequestCaptor.capture());
    assertThat(requestCaptor.getValue().getTenantId()).isEqualTo(TENANT_ID);
    assertThat(requestCaptor.getValue().getUserId()).isEqualTo(USER_ID);
    assertThat(requestCaptor.getValue().getResourceId()).isEqualTo(RESOURCE_ID);
    assertThat(requestCaptor.getValue().getAction())
        .isEqualTo(com.catnib.poc.contracts.authz.ResourceAction.SUBSCRIBE);
    assertThat(requestCaptor.getValue().getResourceTypeEnum())
        .isEqualTo(com.catnib.poc.contracts.types.ResourceType.TRANSLATION_MEMORY);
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
    assertThat(valueCaptor.getValue())
        .isEqualTo(CacheValue.present(new CachedAuthzDecision(true, "")));
    assertThat(cacheWriteRequestCaptor.getValue().ttl()).isNull();
    assertThat(cacheWriteRequestCaptor.getValue().tags())
        .containsExactly(
            CacheTag.of(
                TENANT_ID + ":" + ResourceType.TRANSLATION_MEMORY.wireValue() + ":" + RESOURCE_ID),
            CacheTag.of(
                TENANT_ID
                    + ":"
                    + ResourceType.TRANSLATION_MEMORY.wireValue()
                    + ":"
                    + RESOURCE_ID
                    + ":"
                    + USER_ID));
  }

  @Test
  void invalidateAuthzCache_shouldInvalidateAllActionVariantsForSpecificUser() {
    checkResourceAccess.invalidateAuthzCache(
        TENANT_ID, USER_ID, ResourceType.TRANSLATION_MEMORY, RESOURCE_ID);

    verify(cacheRegion)
        .invalidateTag(
            CacheTag.of(
                TENANT_ID
                    + ":"
                    + ResourceType.TRANSLATION_MEMORY.wireValue()
                    + ":"
                    + RESOURCE_ID
                    + ":"
                    + USER_ID));
  }

  @Test
  void invalidateAuthzCacheForTenantResource_shouldUseResourceTagInvalidation() {
    checkResourceAccess.invalidateAuthzCacheForTenantResource(
        TENANT_ID, ResourceType.TRANSLATION_MEMORY, RESOURCE_ID);

    verify(cacheRegion)
        .invalidateTag(
            CacheTag.of(
                TENANT_ID + ":" + ResourceType.TRANSLATION_MEMORY.wireValue() + ":" + RESOURCE_ID));
  }

  @SuppressWarnings("NullAway")
  @Test
  void shouldWorkWithoutCacheRegion() {
    CheckResourceAccess noCache =
        new CheckResourceAccess(
            tmAuthorizationCheck, editorAuthorizationCheck, null, new DefaultPrincipalContext());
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

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static ArgumentCaptor<CacheValue<CachedAuthzDecision>> cacheValueCaptor() {
    return ArgumentCaptor.forClass((Class) CacheValue.class);
  }
}
