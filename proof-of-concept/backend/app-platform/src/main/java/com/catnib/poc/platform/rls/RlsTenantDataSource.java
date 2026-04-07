package com.catnib.poc.platform.rls;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.UUID;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

/**
 * DataSource wrapper that sets PostgreSQL session variable on connection checkout.
 *
 * <p>Flow:
 *
 * <ol>
 *   <li>Application requests connection
 *   <li>Get tenant from TenantContext BEFORE checkout (prevent leak)
 *   <li>Get real connection from delegate DataSource
 *   <li>Execute: SELECT set_config('app.tenant_id', ?, false)
 *   <li>Return proxied connection
 *   <li>On connection.close(), reset session variable and close real connection
 * </ol>
 *
 * <p><b>CRITICAL:</b> Tenant is fetched BEFORE getConnection() to avoid connection leaks if tenant
 * is missing. Missing tenant is only allowed during EMF validation or explicit debug override.
 *
 * <p><b>CRITICAL:</b> Failed reset aborts connection instead of returning to pool to prevent tenant
 * leakage.
 *
 * <p><b>Security Note:</b> RLS protects against programmer errors (forgotten tenant filters), NOT
 * SQL injection. An attacker with SQL injection can still execute {@code
 * set_config('app.tenant_id', '<victim-id>', false)}.
 *
 * @see TenantContext
 */
public class RlsTenantDataSource extends AbstractDataSource {
  private static final org.slf4j.Logger log = LoggerFactory.getLogger(RlsTenantDataSource.class);

  private final DataSource delegate;
  private final RlsTenantContextGuard guard;

  public RlsTenantDataSource(DataSource delegate, RlsTenantContextGuard guard) {
    this.delegate = delegate;
    this.guard = guard;
  }

  @Override
  public Connection getConnection() throws SQLException {
    UUID tenantId = TenantContext.get();
    if (tenantId == null && !guard.isMissingTenantAllowed()) {
      throw new IllegalStateException(
          "No TenantContext set for RLS-protected datasource. "
              + "Ensure TenantContextFilter, gRPC interceptor, or PrincipalContext has set context.");
    }

    Connection real = delegate.getConnection();
    try {
      if (tenantId != null) {
        setTenant(real, tenantId);
      }
      return wrapWithResetProxy(real);
    } catch (Throwable t) {
      // ✅ CRITICAL: Close connection on ANY failure (not just SQLException)
      try {
        real.close();
      } catch (SQLException ignored) {
      }
      throw t;
    }
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    UUID tenantId = TenantContext.get();
    if (tenantId == null && !guard.isMissingTenantAllowed()) {
      throw new IllegalStateException(
          "No TenantContext set for RLS-protected datasource. "
              + "Ensure TenantContextFilter, gRPC interceptor, or PrincipalContext has set context.");
    }

    Connection real = delegate.getConnection(username, password);
    try {
      if (tenantId != null) {
        setTenant(real, tenantId);
      }
      return wrapWithResetProxy(real);
    } catch (Throwable t) {
      try {
        real.close();
      } catch (SQLException ignored) {
      }
      throw t;
    }
  }

  @Override
  public <T> T unwrap(Class<T> iface) throws SQLException {
    if (iface.isInstance(this)) {
      return iface.cast(this);
    }
    return delegate.unwrap(iface);
  }

  @Override
  public boolean isWrapperFor(Class<?> iface) throws SQLException {
    return iface.isInstance(this) || delegate.isWrapperFor(iface);
  }

  @Override
  public Logger getParentLogger() {
    try {
      return delegate.getParentLogger();
    } catch (SQLFeatureNotSupportedException e) {
      throw new UnsupportedOperationException(
          "Delegate DataSource does not expose parent logger", e);
    }
  }

  private void setTenant(Connection conn, UUID tenantId) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT set_config('app.tenant_id', ?, false)")) {
      ps.setString(1, tenantId.toString());
      ps.execute();
      log.trace("Set app.tenant_id = {} on connection", tenantId);
    }
  }

  private Connection wrapWithResetProxy(Connection real) {
    return (Connection)
        Proxy.newProxyInstance(
            real.getClass().getClassLoader(),
            new Class<?>[] {Connection.class},
            new ConnectionInvocationHandler(real));
  }

  private static class ConnectionInvocationHandler implements InvocationHandler {
    private static final org.slf4j.Logger log =
        LoggerFactory.getLogger(ConnectionInvocationHandler.class);
    private final Connection delegate;

    ConnectionInvocationHandler(Connection delegate) {
      this.delegate = delegate;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      if ("close".equals(method.getName())) {
        try {
          resetTenant(delegate);
        } catch (SQLException e) {
          log.error(
              "Failed to reset app.tenant_id - aborting connection to prevent tenant leakage", e);
          try {
            // ✅ CRITICAL: Abort connection instead of returning it to pool
            // This prevents tenant leakage to next borrower
            delegate.abort(Runnable::run); // Use direct executor for immediate abort
          } catch (SQLException abortError) {
            log.error("Failed to abort connection", abortError);
          }
          throw e;
        }
        return method.invoke(delegate, args); // Close real connection
      }
      return method.invoke(delegate, args);
    }

    private void resetTenant(Connection conn) throws SQLException {
      // ✅ CRITICAL: Reset to empty string (not NULL) - custom GUCs can't be truly unset
      // Empty string causes ::uuid cast to fail in app.current_tenant_uuid() (fail-closed
      // behavior)
      try (PreparedStatement ps =
          conn.prepareStatement("SELECT set_config('app.tenant_id', '', false)")) {
        ps.execute();
        log.trace("Reset app.tenant_id to empty string on connection close");
      }
    }
  }
}
