package com.catnib.poc.tm.api.grpc.authz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.contracts.authz.ResourceAction;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.grpc.GrpcAuthorizationStatusDescriptions;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class AuthorizationGrpcHandlerTest {

  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final PrincipalContext principalContext = mock(PrincipalContext.class);
  private final AuthorizationGrpcHandler handler =
      new AuthorizationGrpcHandler(checkResourceAccess, principalContext);

  @Test
  void returnsAccessResponseWhenAuthorizationSucceeds() {
    when(principalContext.tenantId()).thenReturn(TenantIds.DEFAULT_TENANT);
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    when(checkResourceAccess.execute(org.mockito.ArgumentMatchers.any()))
        .thenReturn(ResourceAccessInfo.allowed());
    TestStreamObserver<AccessResponse> observer = new TestStreamObserver<>();

    handler.canAccessResource(
        validRequest(ResourceAction.READ, ResourceType.TRANSLATION_MEMORY), observer);

    assertThat(observer.response.get()).isNotNull();
    assertThat(observer.response.get().getAllowed()).isTrue();
    assertThat(observer.error.get()).isNull();
  }

  @Test
  void sanitizesInternalAuthorizationFailures() {
    when(principalContext.tenantId()).thenReturn(TenantIds.DEFAULT_TENANT);
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    when(checkResourceAccess.execute(org.mockito.ArgumentMatchers.any()))
        .thenThrow(new IllegalStateException("database exploded"));
    TestStreamObserver<AccessResponse> observer = new TestStreamObserver<>();

    handler.canAccessResource(
        validRequest(ResourceAction.READ, ResourceType.TRANSLATION_MEMORY), observer);

    StatusRuntimeException error = observer.error.get();
    assertThat(error).isNotNull();
    assertThat(error.getStatus().getCode()).isEqualTo(Status.INTERNAL.getCode());
    assertThat(error.getStatus().getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.INTERNAL_AUTHORIZATION_FAILURE)
        .doesNotContain("database exploded");
  }

  @Test
  void returnsStableMissingActionDescription() {
    when(principalContext.tenantId()).thenReturn(TenantIds.DEFAULT_TENANT);
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    TestStreamObserver<AccessResponse> observer = new TestStreamObserver<>();

    handler.canAccessResource(
        validRequest(ResourceAction.RESOURCE_ACTION_UNSPECIFIED, ResourceType.TRANSLATION_MEMORY),
        observer);

    StatusRuntimeException error = observer.error.get();
    assertThat(error).isNotNull();
    assertThat(error.getStatus().getCode()).isEqualTo(Status.INVALID_ARGUMENT.getCode());
    assertThat(error.getStatus().getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.RESOURCE_ACTION_REQUIRED);
  }

  @Test
  void returnsStableMissingResourceTypeDescription() {
    when(principalContext.tenantId()).thenReturn(TenantIds.DEFAULT_TENANT);
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    TestStreamObserver<AccessResponse> observer = new TestStreamObserver<>();

    handler.canAccessResource(validRequest(ResourceAction.READ, null), observer);

    StatusRuntimeException error = observer.error.get();
    assertThat(error).isNotNull();
    assertThat(error.getStatus().getCode()).isEqualTo(Status.INVALID_ARGUMENT.getCode());
    assertThat(error.getStatus().getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.RESOURCE_TYPE_REQUIRED);
  }

  private ResourceAccessRequest validRequest(
      ResourceAction action, @org.jspecify.annotations.Nullable ResourceType resourceType) {
    ResourceAccessRequest.Builder builder =
        ResourceAccessRequest.newBuilder()
            .setTenantId(TenantIds.DEFAULT_TENANT.toString())
            .setUserId(UserIds.DEFAULT_USER.toString())
            .setResourceId("11111111-1111-1111-1111-111111111111")
            .setAction(action);
    if (resourceType != null) {
      builder.setResourceTypeEnum(resourceType.toProto());
    }
    return builder.build();
  }

  private static final class TestStreamObserver<T> implements StreamObserver<T> {
    private final AtomicReference<T> response = new AtomicReference<>();
    private final AtomicReference<StatusRuntimeException> error = new AtomicReference<>();

    @Override
    public void onNext(T value) {
      response.set(value);
    }

    @Override
    public void onError(Throwable throwable) {
      error.set((StatusRuntimeException) throwable);
    }

    @Override
    public void onCompleted() {}
  }
}
