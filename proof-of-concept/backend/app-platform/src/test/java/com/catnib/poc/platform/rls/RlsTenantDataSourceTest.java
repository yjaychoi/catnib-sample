package com.catnib.poc.platform.rls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RlsTenantDataSourceTest {

  @Mock private DataSource delegateDataSource;
  @Mock private HikariDataSource hikariDataSource;
  @Mock private Connection connection;
  @Mock private PreparedStatement preparedStatement;

  private RlsTenantDataSource rlsDataSource;
  private RlsTenantContextGuard guard;

  @BeforeEach
  @SuppressWarnings("NullAway.Init")
  void setUp() throws SQLException {
    guard = new RlsTenantContextGuard(false);
    rlsDataSource = new RlsTenantDataSource(delegateDataSource, guard);
  }

  @AfterEach
  void tearDown() {
    TenantContext.clear();
  }

  @Test
  void shouldSetTenantVariableOnConnectionCheckout() throws SQLException {
    UUID testTenant = UUID.randomUUID();
    TenantContext.set(testTenant);

    when(delegateDataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);

    Connection conn = rlsDataSource.getConnection();

    // Verify session variable is set
    verify(connection).prepareStatement("SELECT set_config('app.tenant_id', ?, false)");
    verify(preparedStatement).setString(1, testTenant.toString());
    verify(preparedStatement).execute();

    conn.close();
  }

  @Test
  void shouldResetTenantVariableOnConnectionClose() throws SQLException {
    UUID testTenant = UUID.randomUUID();
    TenantContext.set(testTenant);

    when(delegateDataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);

    Connection conn = rlsDataSource.getConnection();

    conn.close();

    // Verify reset to empty string
    verify(connection).prepareStatement("SELECT set_config('app.tenant_id', '', false)");
    // execute() called twice: once for set, once for reset
    // We could verify order but simple verification is likely enough for now
  }

  @Test
  void shouldThrowWhenTenantMissingAndNotAllowed() {
    TenantContext.clear();
    org.junit.jupiter.api.Assertions.assertThrows(
        IllegalStateException.class, () -> rlsDataSource.getConnection());
  }

  @Test
  void shouldAllowMissingTenantWhenGuardAllows() throws SQLException {
    RlsTenantDataSource allowed =
        new RlsTenantDataSource(delegateDataSource, new RlsTenantContextGuard(true));
    when(delegateDataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);

    Connection conn = allowed.getConnection();
    conn.close();
  }

  @Test
  void shouldAllowMissingTenantDuringEmfValidation() throws SQLException {
    SecurityTenantResolver.enterEmfBuild("testEmf", "validate");
    try {
      when(delegateDataSource.getConnection()).thenReturn(connection);
      when(connection.prepareStatement(anyString())).thenReturn(preparedStatement);
      Connection conn = rlsDataSource.getConnection();
      conn.close();
    } finally {
      SecurityTenantResolver.exitEmfBuild("testEmf");
    }
  }

  @Test
  void unwrapDelegatesToUnderlyingDatasource() throws SQLException {
    when(delegateDataSource.unwrap(HikariDataSource.class)).thenReturn(hikariDataSource);

    HikariDataSource unwrapped = rlsDataSource.unwrap(HikariDataSource.class);

    assertThat(unwrapped).isSameAs(hikariDataSource);
  }
}
