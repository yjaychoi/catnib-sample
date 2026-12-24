package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Validates translator-facing inline-tag usage against the current source row's visible topology.
 *
 * <p>This keeps inline-tag validation editor-owned while consuming only normalized source text
 * markup and row capability metadata.
 */
final class TranslationStepInlineValidator {

  void validate(String targetText, String sourceText, boolean fmtReinsertionCapable) {
    if (targetText.indexOf('\n') >= 0 || targetText.indexOf('\r') >= 0) {
      throw new PublicBadRequestException(
          "Raw newline characters are not allowed in confirmed translations");
    }

    List<InlineTag> sourceTags = InlineTagParser.parse(sourceText);
    List<InlineTag> targetTags = InlineTagParser.parse(targetText);
    if (targetTags.isEmpty()) {
      return;
    }

    if (!fmtReinsertionCapable
        && targetTags.stream().anyMatch(tag -> tag.kind() == InlineTagKind.FMT)) {
      throw new PublicBadRequestException(
          "Target format tags require a reinsertion-capable source row");
    }

    Map<String, Integer> sourceCounts = new LinkedHashMap<>();
    for (InlineTag tag : sourceTags) {
      sourceCounts.merge(tag.rawToken(), 1, Integer::sum);
    }
    Map<String, Integer> usedCounts = new LinkedHashMap<>();
    Map<String, ActiveFormat> activeFormatsBySemanticKey = new LinkedHashMap<>();

    for (InlineTag tag : targetTags) {
      int available = sourceCounts.getOrDefault(tag.rawToken(), 0);
      if (available <= 0) {
        throw new PublicBadRequestException(
            "Target inline tag is not available in the source row: " + tag.rawToken());
      }
      int used = usedCounts.merge(tag.rawToken(), 1, Integer::sum);
      if (used > available) {
        throw new PublicBadRequestException(
            "Target inline tag exceeds the source row multiplicity budget: " + tag.rawToken());
      }

      switch (tag.kind()) {
        case PH, CODE -> {
          if (tag.shape() != InlineTagShape.SELF_CLOSING) {
            throw new PublicBadRequestException(
                "Only self-closing placeholder/code tags are allowed: " + tag.rawToken());
          }
        }
        case FMT -> {
          if (tag.shape() == InlineTagShape.SELF_CLOSING) {
            throw new PublicBadRequestException(
                "Self-closing format tags are not allowed: " + tag.rawToken());
          }
          if (tag.shape() == InlineTagShape.OPENING) {
            String semanticKey = semanticKey(tag);
            if (semanticKey == null || semanticKey.isBlank()) {
              throw new PublicBadRequestException(
                  "Opening format tag is missing semantic payload: " + tag.rawToken());
            }
            if (activeFormatsBySemanticKey.containsKey(semanticKey)) {
              throw new PublicBadRequestException(
                  "Target format tag reopens an already-active semantic: " + tag.rawToken());
            }
            activeFormatsBySemanticKey.put(
                semanticKey, new ActiveFormat(semanticKey, closingRawToken(tag)));
          } else {
            String semanticKey = semanticKey(tag);
            if (semanticKey == null || semanticKey.isBlank()) {
              throw new PublicBadRequestException(
                  "Closing format tag is missing semantic payload: " + tag.rawToken());
            }
            ActiveFormat activeFormat = activeFormatsBySemanticKey.get(semanticKey);
            if (activeFormat == null) {
              throw new PublicBadRequestException(
                  "Closing format tag has no matching opening tag: " + tag.rawToken());
            }
            if (!activeFormat.expectedClosingRawToken().equals(tag.rawToken())) {
              throw new PublicBadRequestException(
                  "Target format tags are not balanced at " + tag.rawToken());
            }
            activeFormatsBySemanticKey.remove(semanticKey);
          }
        }
      }
    }

    if (!activeFormatsBySemanticKey.isEmpty()) {
      throw new PublicBadRequestException("Opening format tags remain unclosed");
    }
  }

  private static @Nullable String semanticKey(InlineTag tag) {
    return tag.fields().stream()
        .filter(field -> !field.metadata())
        .map(PayloadField::key)
        .findFirst()
        .orElse(null);
  }

  private static String closingRawToken(InlineTag tag) {
    return "</" + tag.kind().prefix() + ":" + serializePayload(visibleFields(tag.fields())) + ">";
  }

  private static List<PayloadField> visibleFields(List<PayloadField> fields) {
    return fields.stream().filter(field -> !field.metadata()).toList();
  }

  private static String serializePayload(List<PayloadField> fields) {
    List<String> encoded = new ArrayList<>(fields.size());
    for (PayloadField field : fields) {
      encoded.add(serializeField(field));
    }
    return String.join(";", encoded);
  }

  private static String serializeField(PayloadField field) {
    if (field.value() == null) {
      return field.key();
    }
    return field.key() + "=" + serializeValue(field.value());
  }

  private static String serializeValue(String value) {
    if (value.indexOf(' ') >= 0 || value.indexOf(';') >= 0 || value.indexOf('=') >= 0) {
      return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
    return value;
  }

  private enum InlineTagKind {
    FMT,
    PH,
    CODE;

    private String prefix() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  private enum InlineTagShape {
    OPENING,
    CLOSING,
    SELF_CLOSING
  }

  private record InlineTag(
      InlineTagKind kind,
      InlineTagShape shape,
      String payload,
      String rawToken,
      List<PayloadField> fields) {}

  private record PayloadField(String key, @Nullable String value, boolean metadata) {}

  private record ActiveFormat(String semanticKey, String expectedClosingRawToken) {}

  private static final class InlineTagParser {

    private static final List<String> RESERVED_METADATA_KEYS = List.of("_id", "_class");

    private InlineTagParser() {}

    static List<InlineTag> parse(String text) {
      if (text == null || text.isEmpty()) {
        return List.of();
      }
      List<InlineTag> tags = new ArrayList<>();
      int index = 0;
      while (index < text.length()) {
        int tagStart = text.indexOf('<', index);
        if (tagStart < 0) {
          break;
        }
        Optional<TagMatch> match = parseAt(text, tagStart);
        if (match.isEmpty()) {
          index = tagStart + 1;
          continue;
        }
        tags.add(match.get().tag());
        index = match.get().endIndex();
      }
      return List.copyOf(tags);
    }

    private static Optional<TagMatch> parseAt(String text, int index) {
      if (index < 0 || index >= text.length() || text.charAt(index) != '<') {
        return Optional.empty();
      }
      int end = text.indexOf('>', index + 1);
      if (end < 0) {
        return Optional.empty();
      }
      String rawToken = text.substring(index, end + 1);
      String inner = rawToken.substring(1, rawToken.length() - 1).trim();
      boolean closing = inner.startsWith("/");
      if (closing) {
        inner = inner.substring(1).trim();
      }
      boolean selfClosing = false;
      if (!closing && inner.endsWith("/")) {
        selfClosing = true;
        inner = inner.substring(0, inner.length() - 1).trim();
      }
      int separator = inner.indexOf(':');
      if (separator <= 0) {
        return Optional.empty();
      }
      InlineTagKind kind =
          switch (inner.substring(0, separator).trim()) {
            case "fmt" -> InlineTagKind.FMT;
            case "ph" -> InlineTagKind.PH;
            case "code" -> InlineTagKind.CODE;
            default -> null;
          };
      if (kind == null) {
        return Optional.empty();
      }
      String payload = inner.substring(separator + 1).trim();
      List<PayloadField> fields = parsePayloadFields(payload);
      return Optional.of(
          new TagMatch(
              new InlineTag(
                  kind,
                  closing
                      ? InlineTagShape.CLOSING
                      : selfClosing ? InlineTagShape.SELF_CLOSING : InlineTagShape.OPENING,
                  payload,
                  rawToken,
                  fields),
              end + 1));
    }

    private static List<PayloadField> parsePayloadFields(String payload) {
      if (payload == null || payload.isBlank()) {
        return List.of();
      }

      List<PayloadField> fields = new ArrayList<>();
      for (String part : splitOnSemicolons(payload)) {
        String token = part.trim();
        if (token.isEmpty()) {
          continue;
        }
        int separator = findFieldSeparator(token);
        if (separator < 0) {
          fields.add(new PayloadField(token, null, RESERVED_METADATA_KEYS.contains(token)));
          continue;
        }

        String key = token.substring(0, separator).trim();
        if (key.isEmpty()) {
          continue;
        }

        String rawValue = token.substring(separator + 1).trim();
        fields.add(
            new PayloadField(key, parseValue(rawValue), RESERVED_METADATA_KEYS.contains(key)));
      }
      return List.copyOf(fields);
    }

    private static List<String> splitOnSemicolons(String payload) {
      List<String> out = new ArrayList<>();
      StringBuilder current = new StringBuilder();
      boolean inQuotes = false;
      boolean escaped = false;

      for (int index = 0; index < payload.length(); index++) {
        char ch = payload.charAt(index);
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

      out.add(current.toString());
      return out;
    }

    private static int findFieldSeparator(String token) {
      boolean inQuotes = false;
      boolean escaped = false;
      for (int index = 0; index < token.length(); index++) {
        char ch = token.charAt(index);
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
          return index;
        }
      }
      return -1;
    }

    private static String parseValue(String rawValue) {
      if (rawValue.startsWith("\"") && rawValue.endsWith("\"") && rawValue.length() >= 2) {
        return unescapeQuoted(rawValue.substring(1, rawValue.length() - 1));
      }
      return rawValue;
    }

    private static String unescapeQuoted(String value) {
      StringBuilder out = new StringBuilder(value.length());
      boolean escaped = false;
      for (int index = 0; index < value.length(); index++) {
        char ch = value.charAt(index);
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

    private record TagMatch(InlineTag tag, int endIndex) {}
  }
}
