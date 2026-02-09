package com.catnib.poc.common.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.Authorities;
import com.catnib.poc.common.security.DefaultPrincipalContext;
import com.catnib.poc.common.security.PrincipalContext;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientCall.Listener;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class TenantPropagatingClientInterceptorTest {

  private final PrincipalContext principalContext = new DefaultPrincipalContext();

  @Test
  void failsFastWhenContextMissing() {
    TenantPropagatingClientInterceptor interceptor =
        new TenantPropagatingClientInterceptor(principalContext);
    MethodDescriptor<String, String> method = testMethod();
    CapturingChannel channel = new CapturingChannel();

    ClientCall<String, String> call =
        interceptor.interceptCall(method, CallOptions.DEFAULT, channel);

    assertThatThrownBy(() -> call.start(new Listener<>() {}, new Metadata()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Cannot make gRPC call");
  }

  @Test
  void propagatesTenantAndUserHeaders() {
    TenantPropagatingClientInterceptor interceptor =
        new TenantPropagatingClientInterceptor(principalContext);
    MethodDescriptor<String, String> method = testMethod();
    CapturingChannel channel = new CapturingChannel();

    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    principalContext.withPrincipal(
        tenantId,
        userId,
        () -> {
          ClientCall<String, String> call =
              interceptor.interceptCall(method, CallOptions.DEFAULT, channel);
          call.start(new Listener<>() {}, new Metadata());
        });

    assertThat(channel.capturedHeaders.get(GrpcMetadataKeys.TENANT_ID))
        .isEqualTo(tenantId.toString());
    assertThat(channel.capturedHeaders.get(GrpcMetadataKeys.USER_ID)).isEqualTo(userId.toString());
    assertThat(channel.capturedHeaders.get(GrpcMetadataKeys.AUTHORITY))
        .isEqualTo(Authorities.SCOPE_READ);
  }

  @Test
  void failsFastWhenTenantMissing() {
    TenantPropagatingClientInterceptor interceptor =
        new TenantPropagatingClientInterceptor(principalContext);
    MethodDescriptor<String, String> method = testMethod();
    CapturingChannel channel = new CapturingChannel();

    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("user_id", UUID.randomUUID().toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new JwtAuthenticationToken(
                jwt, java.util.List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ))));

    ClientCall<String, String> call =
        interceptor.interceptCall(method, CallOptions.DEFAULT, channel);

    assertThatThrownBy(() -> call.start(new Listener<>() {}, new Metadata()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("tenant_id");
    SecurityContextHolder.clearContext();
  }

  @Test
  void failsFastWhenUserMissing() {
    TenantPropagatingClientInterceptor interceptor =
        new TenantPropagatingClientInterceptor(principalContext);
    MethodDescriptor<String, String> method = testMethod();
    CapturingChannel channel = new CapturingChannel();

    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("tenant_id", UUID.randomUUID().toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new JwtAuthenticationToken(
                jwt, java.util.List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ))));

    ClientCall<String, String> call =
        interceptor.interceptCall(method, CallOptions.DEFAULT, channel);

    assertThatThrownBy(() -> call.start(new Listener<>() {}, new Metadata()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("user_id");
    SecurityContextHolder.clearContext();
  }

  @Test
  void failsFastWhenCanonicalAuthoritiesMissing() {
    TenantPropagatingClientInterceptor interceptor =
        new TenantPropagatingClientInterceptor(principalContext);
    MethodDescriptor<String, String> method = testMethod();
    CapturingChannel channel = new CapturingChannel();

    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("tenant_id", UUID.randomUUID().toString())
            .claim("user_id", UUID.randomUUID().toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new JwtAuthenticationToken(
                jwt, java.util.List.of(new SimpleGrantedAuthority("ROLE_not_scope"))));

    ClientCall<String, String> call =
        interceptor.interceptCall(method, CallOptions.DEFAULT, channel);

    assertThatThrownBy(() -> call.start(new Listener<>() {}, new Metadata()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("canonical authorities");
    SecurityContextHolder.clearContext();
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

  private static class CapturingChannel extends Channel {
    private Metadata capturedHeaders = new Metadata();

    @Override
    public String authority() {
      return "test";
    }

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> newCall(
        MethodDescriptor<ReqT, RespT> methodDescriptor, CallOptions callOptions) {
      return new ClientCall<>() {
        @Override
        public void start(Listener<RespT> responseListener, Metadata headers) {
          capturedHeaders = headers;
        }

        @Override
        public void request(int numMessages) {}

        @Override
        public void cancel(@Nullable String message, @Nullable Throwable cause) {}

        @Override
        public void halfClose() {}

        @Override
        public void sendMessage(ReqT message) {}
      };
    }
  }
}
