package com.catnib.poc.platform.jdbc;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Extracts typed values from raw row maps with explicit null handling.
 *
 * <p>Use {@code require*} methods for non-nullable columns (fail-fast on null). Use {@code get*}
 * methods for nullable columns (returns null safely).
 *
 * <p>Designed for use with {@link org.springframework.jdbc.core.JdbcTemplate#queryForList(String)}
 * results.
 */
public final class RowValueExtractor {

  private RowValueExtractor() {}

  /**
   * Extracts a required non-null String column.
   *
   * @param row the row map from JdbcTemplate
   * @param column the column name
   * @return the string value
   * @throws IllegalStateException if column is null
   */
  public static String requireString(Map<String, @Nullable Object> row, String column) {
    @Nullable Object value = row.get(column);
    if (value == null) {
      throw new IllegalStateException("Required column '" + column + "' is null");
    }
    return value.toString();
  }

  /**
   * Extracts a required non-null UUID column (from String representation).
   *
   * @param row the row map from JdbcTemplate
   * @param column the column name
   * @return the UUID value
   * @throws IllegalStateException if column is null
   */
  public static UUID requireUuid(Map<String, @Nullable Object> row, String column) {
    return UUID.fromString(requireString(row, column));
  }

  /**
   * Extracts a required UUID from SQLite BLOB bytes.
   *
   * @param row the row map from JdbcTemplate
   * @param column the column name
   * @return the UUID value
   * @throws IllegalStateException if column is null or not a byte array
   */
  public static UUID requireUuidFromBytes(Map<String, @Nullable Object> row, String column) {
    @Nullable Object value = row.get(column);
    if (value == null) {
      throw new IllegalStateException("Required column '" + column + "' is null");
    }
    if (!(value instanceof byte[] bytes)) {
      throw new IllegalStateException(
          "Column '" + column + "' expected byte[] but was " + value.getClass().getName());
    }
    return bytesToUuid(bytes);
  }

  /**
   * Extracts a required non-null Instant from a timestamp column.
   *
   * @param row the row map from JdbcTemplate
   * @param column the column name
   * @return the Instant value
   * @throws IllegalStateException if column is null
   */
  public static Instant requireInstant(Map<String, @Nullable Object> row, String column) {
    Instant value = getInstant(row, column);
    if (value == null) {
      throw new IllegalStateException("Required column '" + column + "' is null");
    }
    return value;
  }

  /**
   * Extracts an optional Instant from a timestamp column.
   *
   * <p>Handles multiple formats:
   *
   * <ul>
   *   <li>{@link Timestamp} (PostgreSQL)
   *   <li>{@link Long} epoch millis (SQLite numeric)
   *   <li>{@link String} ISO-8601 (SQLite text)
   * </ul>
   *
   * @param row the row map from JdbcTemplate
   * @param column the column name
   * @return the Instant value, or null if column is null
   * @throws IllegalStateException if column value is an unsupported type
   */
  public static @Nullable Instant getInstant(Map<String, @Nullable Object> row, String column) {
    @Nullable Object value = row.get(column);
    if (value == null) {
      return null;
    }
    if (value instanceof Timestamp ts) {
      return ts.toInstant();
    }
    if (value instanceof Long epoch) {
      return Instant.ofEpochMilli(epoch);
    }
    if (value instanceof String str) {
      return Instant.parse(str);
    }
    throw new IllegalStateException(
        "Column '" + column + "' cannot be converted to Instant: " + value.getClass().getName());
  }

  /**
   * Converts a 16-byte array to a UUID.
   *
   * <p>Used for SQLite BLOB(16) UUID columns.
   */
  private static UUID bytesToUuid(byte[] bytes) {
    if (bytes.length != 16) {
      throw new IllegalArgumentException(
          "UUID bytes must be exactly 16 bytes, got " + bytes.length);
    }
    StringBuilder sb = new StringBuilder(32);
    for (byte b : bytes) {
      sb.append(String.format("%02x", b));
    }
    String hex = sb.toString();
    return UUID.fromString(
        hex.substring(0, 8)
            + "-"
            + hex.substring(8, 12)
            + "-"
            + hex.substring(12, 16)
            + "-"
            + hex.substring(16, 20)
            + "-"
            + hex.substring(20, 32));
  }
}
