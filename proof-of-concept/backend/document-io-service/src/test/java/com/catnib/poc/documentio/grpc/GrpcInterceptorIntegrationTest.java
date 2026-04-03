package com.catnib.poc.documentio.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.contracts.documentio.DocumentIoServiceGrpc;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.documentio.infrastructure.grpc.DocumentIoRequestValidationInterceptor;
import com.catnib.poc.platform.grpc.GrpcAuthorizationStatusDescriptions;
import com.catnib.poc.platform.grpc.GrpcInterceptors;
import com.catnib.poc.platform.grpc.TenantContextServerInterceptor;
import com.catnib.poc.platform.grpc.TenantPropagatingClientInterceptor;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import com.catnib.poc.platform.security.InternalPrincipalAuthentication;
import com.catnib.poc.platform.security.PrincipalContext;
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
  private final DocumentIoRequestValidationInterceptor requestValidationInterceptor =
      new DocumentIoRequestValidationInterceptor();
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
    String serverName = "document-io-test-" + UUID.randomUUID();
    observedTenant.set(null);
    observedUser.set(null);
    serverCallLatch = null;

    DocumentIoServiceGrpc.DocumentIoServiceImplBase service =
        new DocumentIoServiceGrpc.DocumentIoServiceImplBase() {
          @Override
          public void getSourcePackageTopology(
              GetSourcePackageTopologyRequest request,
              StreamObserver<GetSourcePackageTopologyResponse> responseObserver) {
            observedTenant.set(TenantContext.get());
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof InternalPrincipalAuthentication internal) {
              observedUser.set(internal.getUserId());
            }
            if (serverCallLatch != null) {
              serverCallLatch.countDown();
            }
            responseObserver.onNext(GetSourcePackageTopologyResponse.newBuilder().build());
            responseObserver.onCompleted();
          }
        };

    server =
        InProcessServerBuilder.forName(serverName)
            .directExecutor()
            .addService(
                GrpcInterceptors.interceptOrdered(
                    service.bindService(),
                    List.of(tenantInterceptor, requestValidationInterceptor)))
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

    DocumentIoServiceGrpc.DocumentIoServiceBlockingStub stub =
        DocumentIoServiceGrpc.newBlockingStub(channel);

    GetSourcePackageTopologyRequest request =
        GetSourcePackageTopologyRequest.newBuilder()
            .setTenantId(tenantId.toString())
            .setUserId(userId.toString())
            .setSourcePackageId(UUID.randomUUID().toString())
            .build();

    principalContext.withPrincipal(tenantId, userId, () -> stub.getSourcePackageTopology(request));

    assertThat(serverCallLatch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(observedTenant.get()).isEqualTo(tenantId);
    assertThat(observedUser.get()).isEqualTo(userId);
  }

  @Test
  void clientFailsFastWithoutContext() {
    DocumentIoServiceGrpc.DocumentIoServiceBlockingStub stub =
        DocumentIoServiceGrpc.newBlockingStub(channel);

    GetSourcePackageTopologyRequest request =
        GetSourcePackageTopologyRequest.newBuilder()
            .setTenantId(UUID.randomUUID().toString())
            .setUserId(UUID.randomUUID().toString())
            .setSourcePackageId(UUID.randomUUID().toString())
            .build();

    assertThatThrownBy(() -> stub.getSourcePackageTopology(request))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Cannot make gRPC call");
  }

  @Test
  void requestMetadataMismatchRejected() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    DocumentIoServiceGrpc.DocumentIoServiceBlockingStub stub =
        DocumentIoServiceGrpc.newBlockingStub(channel);

    GetSourcePackageTopologyRequest request =
        GetSourcePackageTopologyRequest.newBuilder()
            .setTenantId(UUID.randomUUID().toString())
            .setUserId(UUID.randomUUID().toString())
            .setSourcePackageId(UUID.randomUUID().toString())
            .build();

    assertThatThrownBy(
            () ->
                principalContext.withPrincipal(
                    tenantId, userId, () -> stub.getSourcePackageTopology(request)))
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
}
