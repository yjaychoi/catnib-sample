package com.catnib.poc.platform.grpc;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.InternalPrincipalAuthentication;
import io.grpc.Attributes;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class TenantContextServerInterceptorTest {

  private final TenantContextServerInterceptor interceptor = new TenantContextServerInterceptor();

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void rejectsMissingMetadata() {
    TestServerCall call = new TestServerCall(testMethod());
    Metadata headers = new Metadata();

    interceptor.interceptCall(call, headers, (c, h) -> new ServerCall.Listener<>() {});

    assertThat(call.closedStatus.getCode()).isEqualTo(Status.UNAUTHENTICATED.getCode());
    assertThat(call.closedStatus.getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA);
  }

  @Test
  void rejectsInvalidUuid() {
    TestServerCall call = new TestServerCall(testMethod());
    Metadata headers = new Metadata();
    headers.put(GrpcMetadataKeys.TENANT_ID, "not-a-uuid");
    headers.put(GrpcMetadataKeys.USER_ID, UUID.randomUUID().toString());
    headers.put(GrpcMetadataKeys.AUTHORITY, Authorities.SCOPE_READ);

    interceptor.interceptCall(call, headers, (c, h) -> new ServerCall.Listener<>() {});

    assertThat(call.closedStatus.getCode()).isEqualTo(Status.INVALID_ARGUMENT.getCode());
    assertThat(call.closedStatus.getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.INVALID_METADATA_IDENTIFIERS)
        .doesNotContain("not-a-uuid");
  }

  @Test
  void setsContextForCallbacksAndRestores() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Metadata headers = new Metadata();
    headers.put(GrpcMetadataKeys.TENANT_ID, tenantId.toString());
    headers.put(GrpcMetadataKeys.USER_ID, userId.toString());
    headers.put(GrpcMetadataKeys.AUTHORITY, Authorities.SCOPE_ADMIN);

    AtomicReference<UUID> observedTenant = new AtomicReference<>();
    AtomicReference<UUID> observedUser = new AtomicReference<>();

    ServerCallHandler<String, String> handler =
        (call, hdrs) ->
            new ServerCall.Listener<>() {
              @Override
              public void onMessage(String message) {
                UUID tenant = requireNonNull(TenantContext.get(), "expected tenant context");
                observedTenant.set(tenant);
                Authentication auth =
                    requireNonNull(
                        SecurityContextHolder.getContext().getAuthentication(), "expected auth");
                InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
                observedUser.set(internal.getUserId());
              }
            };

    ServerCall.Listener<String> listener =
        interceptor.interceptCall(new TestServerCall(testMethod()), headers, handler);

    listener.onMessage("hello");

    assertThat(observedTenant.get()).isEqualTo(tenantId);
    assertThat(observedUser.get()).isEqualTo(userId);
    assertThat(TenantContext.get()).isNull();
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void rejectsMissingAuthoritiesMetadata() {
    TestServerCall call = new TestServerCall(testMethod());
    Metadata headers = new Metadata();
    headers.put(GrpcMetadataKeys.TENANT_ID, UUID.randomUUID().toString());
    headers.put(GrpcMetadataKeys.USER_ID, UUID.randomUUID().toString());

    interceptor.interceptCall(call, headers, (c, h) -> new ServerCall.Listener<>() {});

    assertThat(call.closedStatus.getCode()).isEqualTo(Status.UNAUTHENTICATED.getCode());
    assertThat(call.closedStatus.getDescription())
        .isEqualTo(GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA);
  }

  private static MethodDescriptor<String, String> testMethod() {
    MethodDescriptor.Marshaller<String> marshaller =
        new MethodDescriptor.Marshaller<>() {
          @Override
          public InputStream stream(String value) {
            return new ByteArrayInputStream(new byte[0]);
          }

          @Override
          public String parse(InputStream stream) {
            return "";
          }
        };
    return MethodDescriptor.<String, String>newBuilder()
        .setType(MethodDescriptor.MethodType.UNARY)
        .setFullMethodName("test.Service/Call")
        .setRequestMarshaller(marshaller)
        .setResponseMarshaller(marshaller)
        .build();
  }

  private static class TestServerCall extends ServerCall<String, String> {
    private final MethodDescriptor<String, String> methodDescriptor;
    private Status closedStatus = Status.OK;

    private TestServerCall(MethodDescriptor<String, String> methodDescriptor) {
      this.methodDescriptor = methodDescriptor;
    }

    @Override
    public void request(int numMessages) {}

    @Override
    public void sendHeaders(Metadata headers) {}

    @Override
    public void sendMessage(String message) {}

    @Override
    public void close(Status status, Metadata trailers) {
      this.closedStatus = status;
    }

    @Override
    public boolean isCancelled() {
      return false;
    }

    @Override
    public void setMessageCompression(boolean enabled) {}

    @Override
    public void setCompression(String compressor) {}

    @Override
    public Attributes getAttributes() {
      return Attributes.EMPTY;
    }

    @Override
    public String getAuthority() {
      return "test";
    }

    @Override
    public MethodDescriptor<String, String> getMethodDescriptor() {
      return methodDescriptor;
    }
  }
}
