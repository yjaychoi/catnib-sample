package com.catnib.poc.platform.grpc;

import com.catnib.poc.platform.security.PrincipalContext;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Propagates tenant and user context to outgoing gRPC calls.
 *
 * <p>FAIL-FAST: Throws if either tenant or user context is missing. All gRPC calls in this system
 * require full context for RLS and auditing. Callers must ensure PrincipalContext is set before
 * making gRPC calls (via HTTP filter, withPrincipal(), withSystemUserForTenant(), or
 * withSystemContext() for health checks).
 */
@Component
public class TenantPropagatingClientInterceptor implements ClientInterceptor {

  private static final Logger log =
      LoggerFactory.getLogger(TenantPropagatingClientInterceptor.class);

  private final PrincipalContext principalContext;

  public TenantPropagatingClientInterceptor(PrincipalContext principalContext) {
    this.principalContext = principalContext;
  }

  @Override
  public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
      MethodDescriptor<ReqT, RespT> method, CallOptions callOptions, Channel next) {
    return new ForwardingClientCall.SimpleForwardingClientCall<>(
        next.newCall(method, callOptions)) {
      @Override
      public void start(Listener<RespT> responseListener, Metadata headers) {
        UUID tenantId = principalContext.tenantIdOrNullIfUnauthenticated();
        UUID userId = principalContext.userIdOrNullIfUnauthenticated();
        List<String> authorityNames =
            principalContext.authorityNamesOrEmptyIfUnauthenticated().stream().sorted().toList();

        if (tenantId == null || userId == null) {
          String missing =
              tenantId == null && userId == null
                  ? "tenant and user"
                  : tenantId == null ? "tenant" : "user";
          throw new IllegalStateException(
              "Cannot make gRPC call to "
                  + method.getFullMethodName()
                  + " without "
                  + missing
                  + " context. Ensure PrincipalContext.withPrincipal(), "
                  + "withSystemUserForTenant(), or HTTP TenantContextFilter has set context before this call. "
                  + "Use withSystemContext() only for health checks.");
        }
        if (authorityNames.isEmpty()) {
          throw new IllegalStateException(
              "Cannot make gRPC call to "
                  + method.getFullMethodName()
                  + " without canonical authorities context.");
        }

        headers.put(GrpcMetadataKeys.TENANT_ID, tenantId.toString());
        headers.put(GrpcMetadataKeys.USER_ID, userId.toString());
        for (String authority : authorityNames) {
          headers.put(GrpcMetadataKeys.AUTHORITY, authority);
        }

        log.trace(
            "gRPC call {} with tenant={} user={} authorities={}",
            method.getFullMethodName(),
            tenantId,
            userId,
            authorityNames);
        super.start(responseListener, headers);
      }
    };
  }
}
