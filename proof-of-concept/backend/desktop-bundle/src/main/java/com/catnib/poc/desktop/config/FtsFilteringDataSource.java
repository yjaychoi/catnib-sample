package com.catnib.poc.desktop.config;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.Locale;
import javax.sql.DataSource;

/**
 * A proxy DataSource that hides SQLite FTS tables from DatabaseMetaData.
 *
 * <p>This prevents Hibernate's schema validator from crashing when it tries to parse column
 * information for FTS virtual tables (which have atypical metadata).
 */
public class FtsFilteringDataSource implements InvocationHandler {

  private final DataSource delegate;

  public static DataSource wrap(DataSource dataSource) {
    // Ensure we proxy all interfaces so Spring can cast if needed (e.g. Closeable)
    java.util.Set<Class<?>> interfaces = new java.util.HashSet<>();
    interfaces.add(DataSource.class);
    if (dataSource instanceof AutoCloseable) {
      interfaces.add(AutoCloseable.class);
    }
    if (dataSource instanceof java.io.Closeable) {
      interfaces.add(java.io.Closeable.class);
    }

    // Add other interfaces from hierarchy
    Class<?> clazz = dataSource.getClass();
    while (clazz != null) {
      for (Class<?> iface : clazz.getInterfaces()) {
        interfaces.add(iface);
      }
      clazz = clazz.getSuperclass();
    }

    return (DataSource)
        Proxy.newProxyInstance(
            FtsFilteringDataSource.class.getClassLoader(),
            interfaces.toArray(new Class[0]),
            new FtsFilteringDataSource(dataSource));
  }

  private FtsFilteringDataSource(DataSource delegate) {
    this.delegate = delegate;
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
    if ("getConnection".equals(method.getName())) {
      Connection conn = (Connection) method.invoke(delegate, args);
      return wrapConnection(conn);
    }
    return method.invoke(delegate, args);
  }

  private Connection wrapConnection(Connection connection) {
    return (Connection)
        Proxy.newProxyInstance(
            connection.getClass().getClassLoader(),
            new Class[] {Connection.class},
            (proxy, method, args) -> {
              if ("getMetaData".equals(method.getName())) {
                DatabaseMetaData meta = (DatabaseMetaData) method.invoke(connection, args);
                return wrapMetaData(meta);
              }
              return method.invoke(connection, args);
            });
  }

  private DatabaseMetaData wrapMetaData(DatabaseMetaData metaData) {
    return (DatabaseMetaData)
        Proxy.newProxyInstance(
            metaData.getClass().getClassLoader(),
            new Class[] {DatabaseMetaData.class},
            (proxy, method, args) -> {
              if ("getTables".equals(method.getName())) {
                ResultSet rs = (ResultSet) method.invoke(metaData, args);
                return wrapResultSet(rs);
              }
              return method.invoke(metaData, args);
            });
  }

  private ResultSet wrapResultSet(ResultSet resultSet) {
    return (ResultSet)
        Proxy.newProxyInstance(
            resultSet.getClass().getClassLoader(),
            new Class[] {ResultSet.class},
            (proxy, method, args) -> {
              if ("next".equals(method.getName())) {
                boolean hasNext = resultSet.next();
                while (hasNext) {
                  String tableName = resultSet.getString("TABLE_NAME");
                  if (tableName != null && tableName.toLowerCase(Locale.ROOT).contains("_fts")) {
                    // Skip FTS table
                    hasNext = resultSet.next();
                  } else {
                    return true;
                  }
                }
                return false;
              }
              return method.invoke(resultSet, args);
            });
  }
}
