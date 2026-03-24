package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("NullAway.Init")
class ConnectionInitializingDataSourceTest {

  @Mock private DataSource delegate;
  @Mock private Connection connection;
  @Mock private PreparedStatement preparedStatement;

  @Test
  void getConnection_runsInitializerOncePerPhysicalConnection() throws Exception {
    AtomicInteger invocations = new AtomicInteger();
    when(delegate.getConnection()).thenReturn(connection);

    ConnectionInitializingDataSource dataSource =
        new ConnectionInitializingDataSource(delegate, conn -> invocations.incrementAndGet());

    Connection returnedConnection = dataSource.getConnection();

    assertThat(returnedConnection).isSameAs(connection);
    assertThat(invocations).hasValue(1);
  }

  @Test
  void getConnection_closesConnectionWhenInitializationFails() throws Exception {
    when(delegate.getConnection()).thenReturn(connection);
    SQLException failure = new SQLException("boom");
    ConnectionInitializingDataSource dataSource =
        new ConnectionInitializingDataSource(
            delegate,
            conn -> {
              throw failure;
            });

    assertThatThrownBy(dataSource::getConnection)
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("boom");
    verify(connection).close();
  }

  @Test
  void sqleanInitializer_usesPreparedStatementParameters() throws Exception {
    when(connection.prepareStatement("select load_extension(?, ?)")).thenReturn(preparedStatement);

    DesktopPersistenceConfig.sqleanInitializer("/tmp/user's-home/regexp.dylib")
        .initialize(connection);

    verify(connection).prepareStatement("select load_extension(?, ?)");
    verify(preparedStatement).setString(1, "/tmp/user's-home/regexp.dylib");
    verify(preparedStatement).setString(2, "sqlite3_regexp_init");
    verify(preparedStatement).execute();
    verify(preparedStatement).close();
  }
}
