package com.catnib.poc.documentio.usecase.imports;

import com.catnib.poc.platform.jdbc.RowValueExtractor;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Small JDBC dialect adapter for UUID handling across PostgreSQL and SQLite. */
@Component
final class DocumentIoJdbcSupport {

  private final boolean sqlite;

  DocumentIoJdbcSupport(@Qualifier("documentIoJdbcTemplate") JdbcTemplate jdbcTemplate) {
    this.sqlite = detectSqlite(jdbcTemplate);
  }

  Object uuidParam(UUID value) {
    return sqlite ? uuidToBytes(value) : value;
  }

  UUID requireUuid(Map<String, @Nullable Object> row, String column) {
    return sqlite
        ? RowValueExtractor.requireUuidFromBytes(row, column)
        : RowValueExtractor.requireUuid(row, column);
  }

  boolean isSqlite() {
    return sqlite;
  }

  private boolean detectSqlite(JdbcTemplate jdbcTemplate) {
    var dataSource = jdbcTemplate.getDataSource();
    if (dataSource == null) {
      throw new IllegalStateException("documentIoJdbcTemplate has no DataSource");
    }
    try {
      HikariDataSource hikariDataSource = dataSource.unwrap(HikariDataSource.class);
      String url = hikariDataSource.getJdbcUrl();
      if (url != null) {
        return url.startsWith("jdbc:sqlite:");
      }
    } catch (SQLException ignored) {
      // Fall back to metadata lookup when the datasource does not support Hikari unwrap.
    }
    try (Connection connection = dataSource.getConnection()) {
      String url = connection.getMetaData().getURL();
      return url != null && url.startsWith("jdbc:sqlite:");
    } catch (SQLException e) {
      throw new IllegalStateException("Failed to detect database dialect", e);
    }
  }

  private byte[] uuidToBytes(UUID uuid) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(uuid.getMostSignificantBits());
    buffer.putLong(uuid.getLeastSignificantBits());
    return buffer.array();
  }
}
