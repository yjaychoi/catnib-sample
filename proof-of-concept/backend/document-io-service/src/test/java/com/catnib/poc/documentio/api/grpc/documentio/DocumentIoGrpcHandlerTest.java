package com.catnib.poc.documentio.api.grpc.documentio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyResponse;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.security.PrincipalContext;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DocumentIoGrpcHandlerTest {

  private final PrincipalContext principalContext = mock(PrincipalContext.class);
  private final DocumentIoGrpcHandler handler = new DocumentIoGrpcHandler(principalContext);

  @Test
  void foundationMethodsReturnStableUnimplementedDescription() {
    when(principalContext.tenantId()).thenReturn(TenantIds.DEFAULT_TENANT);
    when(principalContext.userId()).thenReturn(UserIds.DEFAULT_USER);
    TestStreamObserver<GetSourcePackageTopologyResponse> observer = new TestStreamObserver<>();

    handler.getSourcePackageTopology(validRequest(), observer);

    StatusRuntimeException error = observer.error.get();
    assertThat(error).isNotNull();
    assertThat(error.getStatus().getCode()).isEqualTo(Status.UNIMPLEMENTED.getCode());
    assertThat(error.getStatus().getDescription())
        .isEqualTo(DocumentIoGrpcHandler.FOUNDATION_ONLY_DESCRIPTION);
  }

  private GetSourcePackageTopologyRequest validRequest() {
    return GetSourcePackageTopologyRequest.newBuilder()
        .setTenantId(TenantIds.DEFAULT_TENANT.toString())
        .setUserId(UserIds.DEFAULT_USER.toString())
        .setSourcePackageId("11111111-1111-1111-1111-111111111111")
        .build();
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
