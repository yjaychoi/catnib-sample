package com.catnib.poc.common.pagination;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.stereotype.Component;

/**
 * Encodes and decodes cursor values for keyset pagination.
 *
 * <p>Cursors are HMAC-signed to prevent tampering. The cursor encodes:
 *
 * <ul>
 *   <li>Sort field values (the "keyset")
 *   <li>Scroll direction (forward/backward)
 * </ul>
 *
 * <p>Uses Spring Data's {@link KeysetScrollPosition} internally.
 */
@Component
public class CursorCodec {

  private static final String HMAC_ALGORITHM = "HmacSHA256";
  private static final String SEPARATOR = "|";

  // In production, inject from configuration
  private final byte[] secretKey =
      "cursor-signing-key-change-in-prod".getBytes(StandardCharsets.UTF_8);

  /**
   * Encodes a keyset scroll position into an opaque cursor string.
   *
   * @param position the scroll position from Spring Data
   * @return base64-encoded, HMAC-signed cursor
   */
  public String encode(KeysetScrollPosition position) {
    Map<String, Object> keys = position.getKeys();
    ScrollPosition.Direction direction = position.getDirection();

    // Serialize keys to a simple format: key1=value1,key2=value2
    StringBuilder sb = new StringBuilder();
    sb.append(direction.name()).append(SEPARATOR);

    boolean first = true;
    for (Map.Entry<String, Object> entry : keys.entrySet()) {
      if (!first) sb.append(",");
      sb.append(entry.getKey()).append("=").append(serializeValue(entry.getValue()));
      first = false;
    }

    String payload = sb.toString();
    String signature = sign(payload);

    return base64Encode(payload + SEPARATOR + signature);
  }

  /**
   * Encodes a position for backward navigation.
   *
   * @param position the scroll position
   * @return cursor for previous page navigation
   */
  public String encodeReverse(KeysetScrollPosition position) {
    // Create a backward position from the forward one
    KeysetScrollPosition backward =
        ScrollPosition.of(position.getKeys(), ScrollPosition.Direction.BACKWARD);
    return encode(backward);
  }

  /**
   * Decodes a cursor string back to a scroll position.
   *
   * @param cursor the cursor string
   * @return decoded scroll position, or null if invalid
   */
  public @Nullable KeysetScrollPosition decode(String cursor) {
    try {
      String decoded = base64Decode(cursor);
      String[] parts = decoded.split("\\" + SEPARATOR);
      if (parts.length != 3) return null;

      String directionStr = parts[0];
      String keysStr = parts[1];
      String signature = parts[2];

      // Verify signature
      String payload = directionStr + SEPARATOR + keysStr;
      if (!verify(payload, signature)) {
        return null;
      }

      // Parse direction
      ScrollPosition.Direction direction = ScrollPosition.Direction.valueOf(directionStr);

      // Parse keys
      Map<String, Object> keys = new LinkedHashMap<>();
      if (!keysStr.isEmpty()) {
        for (String pair : keysStr.split(",")) {
          String[] kv = pair.split("=", 2);
          if (kv.length == 2) {
            keys.put(kv[0], deserializeValue(kv[1]));
          }
        }
      }

      return ScrollPosition.of(keys, direction);
    } catch (Exception e) {
      return null;
    }
  }

  // --- Manual Cursor API for Native SQL Repositories ---

  /**
   * Decoded cursor values for manual keyset pagination.
   *
   * <p>Used by native SQL repositories that don't use Spring Data's Scroll API.
   *
   * @param sortField the name of the sort field
   * @param sortValue the value at the cursor position (nullable)
   * @param id the entity ID as tiebreaker
   * @param direction the sort direction
   */
  public record ManualCursorValues(
      String sortField, @Nullable Object sortValue, java.util.UUID id, SortDirection direction) {}

  /**
   * Encodes arbitrary sort values into an HMAC-signed cursor.
   *
   * <p>Use this method when building cursors in native SQL implementations where you don't have a
   * Spring Data KeysetScrollPosition.
   *
   * @param sortField the name of the sort field (e.g., "CREATED_AT")
   * @param sortValue the value of the sort field (must be serializable)
   * @param id the entity ID as tiebreaker
   * @param direction the sort direction
   * @return HMAC-signed cursor string
   */
  public String encodeManual(
      String sortField, @Nullable Object sortValue, java.util.UUID id, SortDirection direction) {
    String payload =
        direction.name()
            + SEPARATOR
            + sortField
            + "="
            + serializeValue(sortValue)
            + ",id="
            + id.toString();
    String signature = sign(payload);
    return base64Encode(payload + SEPARATOR + signature);
  }

  /**
   * Encodes a manual cursor for backward navigation.
   *
   * @param sortField the name of the sort field
   * @param sortValue the value of the sort field
   * @param id the entity ID as tiebreaker
   * @param direction the current sort direction (will be reversed)
   * @return cursor for previous page navigation
   */
  public String encodeManualReverse(
      String sortField, @Nullable Object sortValue, java.util.UUID id, SortDirection direction) {
    SortDirection reversed =
        direction == SortDirection.ASC ? SortDirection.DESC : SortDirection.ASC;
    return encodeManual(sortField, sortValue, id, reversed);
  }

  /**
   * Decodes an HMAC-signed cursor into its component values.
   *
   * @param cursor the cursor string
   * @return decoded cursor values, or null if invalid/tampered
   */
  public @Nullable ManualCursorValues decodeManual(String cursor) {
    try {
      String decoded = base64Decode(cursor);
      String[] parts = decoded.split("\\" + SEPARATOR);
      if (parts.length != 3) return null;

      String directionStr = parts[0];
      String keysStr = parts[1];
      String signature = parts[2];

      // Verify signature
      String payload = directionStr + SEPARATOR + keysStr;
      if (!verify(payload, signature)) {
        return null;
      }

      // Parse direction
      SortDirection direction = SortDirection.valueOf(directionStr);

      // Parse keys: expect exactly sortField and id
      String sortField = null;
      Object sortValue = null;
      java.util.UUID id = null;

      for (String pair : keysStr.split(",")) {
        String[] kv = pair.split("=", 2);
        if (kv.length == 2) {
          if ("id".equals(kv[0])) {
            id = java.util.UUID.fromString(kv[1]);
          } else {
            sortField = kv[0];
            sortValue = deserializeValue(kv[1]);
          }
        }
      }

      if (sortField == null || id == null) return null;
      return new ManualCursorValues(sortField, sortValue, id, direction);
    } catch (Exception e) {
      return null;
    }
  }

  private String serializeValue(@Nullable Object value) {
    if (value == null) return "null";
    return value.toString();
  }

  @SuppressWarnings("NullAway") // Null values are valid keyset positions
  private @Nullable Object deserializeValue(String value) {
    if ("null".equals(value)) return null;
    // Try to parse as UUID, then as number, default to string
    try {
      return java.util.UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      // Not a UUID
    }
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      // Not a number
    }
    return value;
  }

  private String sign(String payload) {
    try {
      Mac mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(secretKey, HMAC_ALGORITHM));
      byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("Failed to sign cursor", e);
    }
  }

  private boolean verify(String payload, String signature) {
    String expected = sign(payload);
    return expected.equals(signature);
  }

  private String base64Encode(String value) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }

  private String base64Decode(String encoded) {
    return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
  }
}
