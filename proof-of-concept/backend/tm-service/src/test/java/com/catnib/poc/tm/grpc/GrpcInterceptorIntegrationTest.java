package com.catnib.poc.tm.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.contracts.authz.ResourceAction;
import com.catnib.poc.contracts.types.ResourceType;
import com.catnib.poc.platform.grpc.GrpcAuthorizationStatusDescriptions;
import com.catnib.poc.platform.grpc.GrpcInterceptors;
import com.catnib.poc.platform.grpc.TenantContextServerInterceptor;
import com.catnib.poc.platform.grpc.TenantPropagatingClientInterceptor;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import com.catnib.poc.platform.security.InternalPrincipalAuthentication;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.tm.infrastructure.grpc.AuthorizationRequestValidationInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class GrpcInterceptorIntegrationTest {

  private final PrincipalContext principalContext = new DefaultPrincipalContext();
  private final TenantContextServerInterceptor tenantInterceptor =
      new TenantContextServerInterceptor();
  private final AuthorizationRequestValidationInterceptor authzInterceptor =
      new AuthorizationRequestValidationInterceptor();
  private final TenantPropagatingClientInterceptor clientInterceptor =
      new TenantPropagatingClientInterceptor(principalContext);

  @SuppressWarnings("NullAway.Init")
  private io.grpc.Server server;

  @SuppressWarnings("NullAway.Init")
  private ManagedChannel channel;

  private final AtomicReference<@Nullable UUID> observedTenant = new AtomicReference<>();
  private final AtomicReference<@Nullable UUID> observedUser = new AtomicReference<>();
  @org.jspecify.annotations.Nullable private CountDownLatch serverCallLatch;

  @BeforeEach
  void setUp() throws IOException {
    String serverName = "test-" + UUID.randomUUID();
    observedTenant.set(null);
    observedUser.set(null);
    serverCallLatch = null;

    AuthorizationServiceGrpc.AuthorizationServiceImplBase service =
        new AuthorizationServiceGrpc.AuthorizationServiceImplBase() {
          @Override
          public void canAccessResource(
              ResourceAccessRequest request, StreamObserver<AccessResponse> responseObserver) {
            observedTenant.set(TenantContext.get());
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof InternalPrincipalAuthentication internal) {
              observedUser.set(internal.getUserId());
            }
            if (serverCallLatch != null) {
              serverCallLatch.countDown();
            }
            responseObserver.onNext(AccessResponse.newBuilder().setAllowed(true).build());
            responseObserver.onCompleted();
          }
        };

    server =
        InProcessServerBuilder.forName(serverName)
            .directExecutor()
            .addService(
                GrpcInterceptors.interceptOrdered(
                    service.bindService(), List.of(tenantInterceptor, authzInterceptor)))
            .build()
            .start();

    channel =
        InProcessChannelBuilder.forName(serverName)
            .directExecutor()
            .intercept(clientInterceptor)
            .build();
  }

  @AfterEach
  void tearDown() {
    if (channel != null) {
      channel.shutdownNow();
    }
    if (server != null) {
      server.shutdownNow();
    }
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void clientPropagatesAndServerSetsContext() throws Exception {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    serverCallLatch = new CountDownLatch(1);

    AuthorizationServiceGrpc.AuthorizationServiceBlockingStub stub =
        AuthorizationServiceGrpc.newBlockingStub(channel);

    ResourceAccessRequest request =
        ResourceAccessRequest.newBuilder()
            .setTenantId(tenantId.toString())
            .setUserId(userId.toString())
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY)
            .setResourceId(UUID.randomUUID().toString())
            .setAction(ResourceAction.SUBSCRIBE)
            .build();

    // Wrap call to capture context on server thread via server interceptor
    principalContext.withPrincipal(
        tenantId,
        userId,
        () -> {
          stub.canAccessResource(request);
        });

    assertThat(serverCallLatch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(observedTenant.get()).isEqualTo(tenantId);
    assertThat(observedUser.get()).isEqualTo(userId);
  }

  @Test
  void clientFailsFastWithoutContext() {
    AuthorizationServiceGrpc.AuthorizationServiceBlockingStub stub =
        AuthorizationServiceGrpc.newBlockingStub(channel);

    ResourceAccessRequest request =
        ResourceAccessRequest.newBuilder()
            .setTenantId(UUID.randomUUID().toString())
            .setUserId(UUID.randomUUID().toString())
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY)
            .setResourceId(UUID.randomUUID().toString())
            .setAction(ResourceAction.SUBSCRIBE)
            .build();

    assertThatThrownBy(() -> stub.canAccessResource(request))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Cannot make gRPC call");
  }

  @Test
  void requestMetadataMismatchRejected() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    AuthorizationServiceGrpc.AuthorizationServiceBlockingStub stub =
        AuthorizationServiceGrpc.newBlockingStub(channel);

    ResourceAccessRequest request =
        ResourceAccessRequest.newBuilder()
            .setTenantId(UUID.randomUUID().toString())
            .setUserId(UUID.randomUUID().toString())
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY)
            .setResourceId(UUID.randomUUID().toString())
            .setAction(ResourceAction.SUBSCRIBE)
            .build();

    assertThatThrownBy(
            () ->
                principalContext.withPrincipal(
                    tenantId, userId, () -> stub.canAccessResource(request)))
        .isInstanceOf(StatusRuntimeException.class)
        .matches(
            ex ->
                ((StatusRuntimeException) ex).getStatus().getCode()
                    == Status.INVALID_ARGUMENT.getCode())
        .matches(
            ex ->
                GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_CONTEXT_MISMATCH.equals(
                    ((StatusRuntimeException) ex).getStatus().getDescription()));
  }

  @Test
  void unspecifiedResourceTypeRejected() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    AuthorizationServiceGrpc.AuthorizationServiceBlockingStub stub =
        AuthorizationServiceGrpc.newBlockingStub(channel);

    ResourceAccessRequest request =
        ResourceAccessRequest.newBuilder()
            .setTenantId(tenantId.toString())
            .setUserId(userId.toString())
            .setResourceId(UUID.randomUUID().toString())
            .setAction(ResourceAction.SUBSCRIBE)
            .build();

    assertThatThrownBy(
            () ->
                principalContext.withPrincipal(
                    tenantId, userId, () -> stub.canAccessResource(request)))
        .isInstanceOf(StatusRuntimeException.class)
        .matches(
            ex ->
                ((StatusRuntimeException) ex).getStatus().getCode()
                    == Status.INVALID_ARGUMENT.getCode())
        .matches(
            ex ->
                GrpcAuthorizationStatusDescriptions.RESOURCE_TYPE_REQUIRED.equals(
                    ((StatusRuntimeException) ex).getStatus().getDescription()));
  }
}
