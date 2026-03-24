package com.catnib.poc.desktop.config;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * DataSource wrapper that initializes physical connections before they are returned to callers.
 *
 * <p>When placed beneath a pool such as Hikari, initialization runs only when the pool creates a
 * new physical connection, not on every logical checkout.
 */
final class ConnectionInitializingDataSource implements DataSource {

  private final DataSource delegate;
  private final ConnectionInitializer connectionInitializer;

  ConnectionInitializingDataSource(
      DataSource delegate, ConnectionInitializer connectionInitializer) {
    this.delegate = delegate;
    this.connectionInitializer = connectionInitializer;
  }

  @Override
  public Connection getConnection() throws SQLException {
    return initialize(delegate.getConnection());
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    return initialize(delegate.getConnection(username, password));
  }

  private Connection initialize(Connection connection) throws SQLException {
    try {
      connectionInitializer.initialize(connection);
      return connection;
    } catch (SQLException | RuntimeException ex) {
      try {
        connection.close();
      } catch (SQLException closeFailure) {
        ex.addSuppressed(closeFailure);
      }
      throw ex;
    }
  }

  @Override
  public PrintWriter getLogWriter() throws SQLException {
    return delegate.getLogWriter();
  }

  @Override
  public void setLogWriter(PrintWriter out) throws SQLException {
    delegate.setLogWriter(out);
  }

  @Override
  public void setLoginTimeout(int seconds) throws SQLException {
    delegate.setLoginTimeout(seconds);
  }

  @Override
  public int getLoginTimeout() throws SQLException {
    return delegate.getLoginTimeout();
  }

  @Override
  public Logger getParentLogger() throws SQLFeatureNotSupportedException {
    return delegate.getParentLogger();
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

  @FunctionalInterface
  interface ConnectionInitializer {
    void initialize(Connection connection) throws SQLException;
  }
}
