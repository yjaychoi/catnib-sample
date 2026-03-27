package com.catnib.poc.platform.grpc;

import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.AuthorityMappings;
import com.catnib.poc.platform.security.InternalPrincipalAuthentication;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class TenantContextServerInterceptor implements ServerInterceptor {

  private static final Logger log = LoggerFactory.getLogger(TenantContextServerInterceptor.class);

  @Override
  public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
      ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
    String tenantIdStr = headers.get(GrpcMetadataKeys.TENANT_ID);
    String userIdStr = headers.get(GrpcMetadataKeys.USER_ID);
    List<String> authorityHeaderValues = new ArrayList<>();
    @Nullable Iterable<String> authoritiesMetadata = headers.getAll(GrpcMetadataKeys.AUTHORITY);
    if (authoritiesMetadata != null) {
      for (String value : authoritiesMetadata) {
        authorityHeaderValues.add(value);
      }
    }

    if (tenantIdStr == null) {
      call.close(
          Status.UNAUTHENTICATED.withDescription(
              GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }
    if (userIdStr == null) {
      call.close(
          Status.UNAUTHENTICATED.withDescription(
              GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }
    List<String> canonicalAuthorities =
        AuthorityMappings.sanitizeAuthorityNames(authorityHeaderValues);
    if (canonicalAuthorities.isEmpty()) {
      call.close(
          Status.UNAUTHENTICATED.withDescription(
              GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }

    UUID tenantId;
    UUID userId;
    try {
      tenantId = UUID.fromString(tenantIdStr);
      userId = UUID.fromString(userIdStr);
    } catch (IllegalArgumentException e) {
      log.warn("Invalid UUID in gRPC metadata", e);
      call.close(
          Status.INVALID_ARGUMENT.withDescription(
              GrpcAuthorizationStatusDescriptions.INVALID_METADATA_IDENTIFIERS),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }

    log.debug(
        "gRPC call {} with tenant={} user={}",
        call.getMethodDescriptor().getFullMethodName(),
        tenantId,
        userId);

    ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);
    return new ContextSettingListener<>(delegate, tenantId, userId, canonicalAuthorities);
  }

  private static class ContextSettingListener<ReqT>
      extends ForwardingServerCallListener.SimpleForwardingServerCallListener<ReqT> {

    private final UUID tenantId;
    private final UUID userId;
    private final List<String> canonicalAuthorities;

    ContextSettingListener(
        ServerCall.Listener<ReqT> delegate,
        UUID tenantId,
        UUID userId,
        List<String> canonicalAuthorities) {
      super(delegate);
      this.tenantId = tenantId;
      this.userId = userId;
      this.canonicalAuthorities = canonicalAuthorities;
    }

    @Override
    public void onMessage(ReqT message) {
      runWithContext(() -> super.onMessage(message));
    }

    @Override
    public void onHalfClose() {
      runWithContext(() -> super.onHalfClose());
    }

    @Override
    public void onCancel() {
      runWithContext(() -> super.onCancel());
    }

    @Override
    public void onComplete() {
      runWithContext(() -> super.onComplete());
    }

    @Override
    public void onReady() {
      runWithContext(() -> super.onReady());
    }

    private void runWithContext(Runnable action) {
      @Nullable UUID prevTenant = TenantContext.get();
      SecurityContext prevSecurity = SecurityContextHolder.getContext();
      try {
        TenantContext.set(tenantId);
        setSecurityContext(tenantId, userId);
        action.run();
      } finally {
        SecurityContextHolder.setContext(prevSecurity);
        if (prevTenant != null) {
          TenantContext.set(prevTenant);
        } else {
          TenantContext.clear();
        }
      }
    }

    private void setSecurityContext(UUID tenantId, UUID userId) {
      List<GrantedAuthority> authorities =
          canonicalAuthorities.stream()
              .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new)
              .map(GrantedAuthority.class::cast)
              .toList();
      SecurityContext ctx = SecurityContextHolder.createEmptyContext();
      ctx.setAuthentication(new InternalPrincipalAuthentication(tenantId, userId, authorities));
      SecurityContextHolder.setContext(ctx);
    }
  }
}
