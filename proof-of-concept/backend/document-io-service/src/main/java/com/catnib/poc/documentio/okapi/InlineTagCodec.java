package com.catnib.poc.documentio.okapi;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class InlineTagCodec {

  private static final Set<String> RESERVED_METADATA_KEYS = Set.of("_id", "_class");
  private static final List<String> METADATA_ORDER = List.of("_id", "_class");

  private InlineTagCodec() {}

  static Optional<InlineTag> parseTag(String rawToken) {
    if (rawToken == null) {
      return Optional.empty();
    }
    String trimmed = rawToken.trim();
    if (trimmed.isEmpty()
        || trimmed.charAt(0) != '<'
        || trimmed.charAt(trimmed.length() - 1) != '>') {
      return Optional.empty();
    }

    try {
      return Optional.of(parseNormalizedTag(trimmed));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  static Optional<TagMatch> parseTagAt(String text, int rawIndex) {
    if (text == null || rawIndex < 0 || rawIndex >= text.length() || text.charAt(rawIndex) != '<') {
      return Optional.empty();
    }
    int endIndex = findTagEnd(text, rawIndex);
    if (endIndex < 0) {
      return Optional.empty();
    }
    String rawToken = text.substring(rawIndex, endIndex);
    return parseTag(rawToken).map(tag -> new TagMatch(tag, endIndex));
  }

  static String serializePayload(List<PayloadField> fields) {
    if (fields == null || fields.isEmpty()) {
      return "";
    }
    List<PayloadField> visible = new ArrayList<>();
    List<PayloadField> metadata = new ArrayList<>();
    for (PayloadField field : fields) {
      if (field == null || field.key() == null || field.key().isBlank()) {
        continue;
      }
      if (isMetadataKey(field.key())) {
        metadata.add(field);
      } else {
        visible.add(field);
      }
    }
    metadata.sort(Comparator.comparingInt(field -> metadataOrder(field.key())));

    List<String> encoded = new ArrayList<>(visible.size() + metadata.size());
    for (PayloadField field : visible) {
      encoded.add(serializeField(field));
    }
    for (PayloadField field : metadata) {
      encoded.add(serializeField(field));
    }
    return String.join(";", encoded);
  }

  static List<PayloadField> parsePayloadFields(String payload) {
    try {
      return parsePayload(payload);
    } catch (IllegalArgumentException ex) {
      return List.of();
    }
  }

  static String serializeTag(TagKind kind, TagShape shape, List<PayloadField> fields) {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(shape, "shape");
    String payload = serializePayload(fields);
    return switch (shape) {
      case OPENING -> "<" + kind.prefix() + ":" + payload + ">";
      case CLOSING -> "</" + kind.prefix() + ":" + payload + ">";
      case SELF_CLOSING -> "<" + kind.prefix() + ":" + payload + "/>";
    };
  }

  static PayloadField flag(String key) {
    return new PayloadField(key, null);
  }

  static PayloadField field(String key, String value) {
    return new PayloadField(key, value);
  }

  static boolean isMetadataKey(String key) {
    return key != null && RESERVED_METADATA_KEYS.contains(key);
  }

  private static InlineTag parseNormalizedTag(String token) {
    String inner = token.substring(1, token.length() - 1).trim();
    boolean closing = inner.startsWith("/");
    if (closing) {
      inner = inner.substring(1).trim();
    }

    boolean selfClosing = false;
    if (!closing) {
      int last = lastNonWhitespaceIndex(inner);
      if (last >= 0 && inner.charAt(last) == '/') {
        selfClosing = true;
        inner = inner.substring(0, last).trim();
      }
    }

    int separator = inner.indexOf(':');
    if (separator <= 0) {
      throw new IllegalArgumentException("Missing inline tag kind");
    }
    TagKind kind =
        TagKind.fromPrefix(inner.substring(0, separator).trim())
            .orElseThrow(() -> new IllegalArgumentException("Unknown inline tag kind"));
    String payload = inner.substring(separator + 1).trim();
    List<PayloadField> fields = parsePayload(payload);
    return new InlineTag(
        kind,
        closing ? TagShape.CLOSING : selfClosing ? TagShape.SELF_CLOSING : TagShape.OPENING,
        token,
        payload,
        fields);
  }

  private static List<PayloadField> parsePayload(String payload) {
    if (payload == null || payload.isBlank()) {
      return List.of();
    }
    List<String> parts = splitOnSemicolons(payload);
    List<PayloadField> fields = new ArrayList<>(parts.size());
    for (String part : parts) {
      String token = part == null ? "" : part.trim();
      if (token.isEmpty()) {
        continue;
      }
      int separator = findFieldSeparator(token);
      if (separator < 0) {
        fields.add(new PayloadField(token, null));
        continue;
      }
      String key = token.substring(0, separator).trim();
      if (key.isEmpty()) {
        throw new IllegalArgumentException("Inline payload key must not be blank");
      }
      String rawValue = token.substring(separator + 1).trim();
      fields.add(new PayloadField(key, parseValue(rawValue)));
    }
    return List.copyOf(fields);
  }

  private static List<String> splitOnSemicolons(String payload) {
    List<String> out = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    boolean escaped = false;
    for (int i = 0; i < payload.length(); i++) {
      char ch = payload.charAt(i);
      if (inQuotes) {
        current.append(ch);
        if (escaped) {
          escaped = false;
        } else if (ch == '\\') {
          escaped = true;
        } else if (ch == '"') {
          inQuotes = false;
        }
        continue;
      }

      if (ch == '"') {
        inQuotes = true;
        current.append(ch);
        continue;
      }
      if (ch == ';') {
        out.add(current.toString());
        current.setLength(0);
        continue;
      }
      current.append(ch);
    }
    if (inQuotes) {
      throw new IllegalArgumentException("Unterminated quoted inline payload value");
    }
    out.add(current.toString());
    return out;
  }

  private static int findFieldSeparator(String token) {
    boolean inQuotes = false;
    boolean escaped = false;
    for (int i = 0; i < token.length(); i++) {
      char ch = token.charAt(i);
      if (inQuotes) {
        if (escaped) {
          escaped = false;
        } else if (ch == '\\') {
          escaped = true;
        } else if (ch == '"') {
          inQuotes = false;
        }
        continue;
      }
      if (ch == '"') {
        inQuotes = true;
        continue;
      }
      if (ch == '=') {
        return i;
      }
    }
    if (inQuotes) {
      throw new IllegalArgumentException("Unterminated quoted inline payload value");
    }
    return -1;
  }

  private static String parseValue(String rawValue) {
    if (rawValue == null) {
      return null;
    }
    String trimmed = rawValue.trim();
    if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      return unescapeQuoted(trimmed.substring(1, trimmed.length() - 1));
    }
    return trimmed;
  }

  private static String unescapeQuoted(String value) {
    StringBuilder out = new StringBuilder(value.length());
    boolean escaped = false;
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (escaped) {
        out.append(ch);
        escaped = false;
        continue;
      }
      if (ch == '\\') {
        escaped = true;
        continue;
      }
      out.append(ch);
    }
    if (escaped) {
      out.append('\\');
    }
    return out.toString();
  }

  private static String serializeField(PayloadField field) {
    if (field.value() == null) {
      return field.key();
    }
    return field.key() + "=" + encodeValue(field.value());
  }

  private static String encodeValue(String value) {
    if (!needsQuoting(value)) {
      return value;
    }
    StringBuilder out = new StringBuilder(value.length() + 2).append('"');
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\\' || ch == '"' || ch == ';' || ch == '=') {
        out.append('\\');
      }
      out.append(ch);
    }
    return out.append('"').toString();
  }

  private static boolean needsQuoting(String value) {
    if (value == null || value.isEmpty()) {
      return true;
    }
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (Character.isWhitespace(ch)
          || ch == ';'
          || ch == '='
          || ch == '"'
          || ch == '\\'
          || ch == '<'
          || ch == '>') {
        return true;
      }
    }
    return false;
  }

  private static int metadataOrder(String key) {
    int index = METADATA_ORDER.indexOf(key);
    return index >= 0 ? index : METADATA_ORDER.size();
  }

  private static int lastNonWhitespaceIndex(String value) {
    for (int i = value.length() - 1; i >= 0; i--) {
      if (!Character.isWhitespace(value.charAt(i))) {
        return i;
      }
    }
    return -1;
  }

  private static int findTagEnd(String text, int rawIndex) {
    boolean inQuotes = false;
    boolean escaped = false;
    for (int i = rawIndex + 1; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (inQuotes) {
        if (escaped) {
          escaped = false;
        } else if (ch == '\\') {
          escaped = true;
        } else if (ch == '"') {
          inQuotes = false;
        }
        continue;
      }
      if (ch == '"') {
        inQuotes = true;
        continue;
      }
      if (ch == '>') {
        return i + 1;
      }
    }
    return -1;
  }

  enum TagKind {
    FMT("fmt"),
    PH("ph"),
    CODE("code");

    private final String prefix;

    TagKind(String prefix) {
      this.prefix = prefix;
    }

    String prefix() {
      return prefix;
    }

    static Optional<TagKind> fromPrefix(String raw) {
      if (raw == null || raw.isBlank()) {
        return Optional.empty();
      }
      String normalized = raw.trim().toLowerCase(Locale.ROOT);
      for (TagKind value : values()) {
        if (value.prefix.equals(normalized)) {
          return Optional.of(value);
        }
      }
      return Optional.empty();
    }
  }

  enum TagShape {
    OPENING,
    CLOSING,
    SELF_CLOSING
  }

  enum PlaceholderClass {
    EXPLICIT_EVENT("explicit-event"),
    FALLBACK_CODE_TYPE("fallback-code-type"),
    NONE("none");

    private final String wireValue;

    PlaceholderClass(String wireValue) {
      this.wireValue = wireValue;
    }

    String wireValue() {
      return wireValue;
    }

    static PlaceholderClass fromWireValue(String raw) {
      if (raw == null || raw.isBlank()) {
        return NONE;
      }
      String normalized = raw.trim().toLowerCase(Locale.ROOT);
      for (PlaceholderClass value : values()) {
        if (value.wireValue.equals(normalized)) {
          return value;
        }
      }
      return NONE;
    }
  }

  record PayloadField(String key, String value) {
    boolean metadata() {
      return isMetadataKey(key);
    }
  }

  record InlineTag(
      TagKind kind, TagShape shape, String rawToken, String rawPayload, List<PayloadField> fields) {

    List<PayloadField> visibleFields() {
      return fields.stream().filter(field -> !field.metadata()).toList();
    }

    Optional<String> fieldValue(String key) {
      if (key == null) {
        return Optional.empty();
      }
      return fields.stream()
          .filter(field -> key.equals(field.key()))
          .map(PayloadField::value)
          .findFirst();
    }

    Optional<Integer> placeholderId() {
      return fieldValue("_id")
          .map(
              value -> {
                try {
                  return Integer.parseInt(value);
                } catch (NumberFormatException ex) {
                  return null;
                }
              });
    }

    PlaceholderClass placeholderClass() {
      return PlaceholderClass.fromWireValue(fieldValue("_class").orElse(null));
    }

    String placeholderKind() {
      if (kind != TagKind.PH) {
        return "";
      }
      for (PayloadField field : visibleFields()) {
        if (field.value() == null) {
          return field.key();
        }
        if ("kind".equals(field.key()) && field.value() != null && !field.value().isBlank()) {
          return field.value();
        }
      }
      return "";
    }
  }

  record TagMatch(InlineTag tag, int endIndex) {}
}
