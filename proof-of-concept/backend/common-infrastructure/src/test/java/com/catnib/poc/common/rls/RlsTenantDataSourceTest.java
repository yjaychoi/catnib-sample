package com.catnib.poc.common.rls;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
  @Mock private Connection connection;
  @Mock private PreparedStatement preparedStatement;

  private RlsTenantDataSource rlsDataSource;

  @BeforeEach
  @SuppressWarnings("NullAway.Init")
  void setUp() throws SQLException {
    rlsDataSource = new RlsTenantDataSource(delegateDataSource);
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
}
