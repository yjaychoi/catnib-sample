package com.catnib.poc.editor.domain.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tokenizes and serializes canonical source text for split-anchor validation. */
public final class DocumentSourceTokenCodec {

  private static final Pattern INLINE_MARKUP_PATTERN =
      Pattern.compile("^<\\s*/?\\s*(fmt|ph|code)\\s*:.*?/?>$");

  private static final Pattern INLINE_MARKUP_PREFIX_PATTERN =
      Pattern.compile("<\\s*/?\\s*(fmt|ph|code)\\s*:");

  private static final Pattern TOKEN_ID_PATTERN = Pattern.compile("^tok:(\\d+):(\\d+)$");

  private static final TypeReference<List<DocumentSourceToken>> TOKEN_LIST_TYPE =
      new TypeReference<>() {};

  private DocumentSourceTokenCodec() {}

  public static List<DocumentSourceToken> tokenize(String value) {
    Objects.requireNonNull(value, "value must not be null");
    if (value.isEmpty()) {
      return List.of();
    }

    List<DocumentSourceToken> tokens = new ArrayList<>();
    int cursor = 0;
    while (cursor < value.length()) {
      int markupEnd = findInlineMarkupEnd(value, cursor);
      if (markupEnd > cursor) {
        int start = value.codePointCount(0, cursor);
        int end = value.codePointCount(0, markupEnd);
        tokens.add(
            new DocumentSourceToken(
                tokenId(start, end), value.substring(cursor, markupEnd), start, end));
        cursor = markupEnd;
        continue;
      }

      // The text at the cursor is plain, even when it is a literal '<', so always move past it.
      int plainEnd = nextInlineMarkupStart(value, cursor + 1);
      int plainSliceBase = value.codePointCount(0, cursor);
      tokens.addAll(tokenizePlainSlice(value.substring(cursor, plainEnd), plainSliceBase));
      cursor = plainEnd;
    }

    return tokens;
  }

  public static String toJson(ObjectMapper objectMapper, String value) {
    try {
      return objectMapper.writeValueAsString(tokenize(value));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize source tokens", e);
    }
  }

  public static List<DocumentSourceToken> fromJson(ObjectMapper objectMapper, String json) {
    try {
      return List.copyOf(objectMapper.readValue(json, TOKEN_LIST_TYPE));
    } catch (Exception e) {
      throw new IllegalStateException("Failed to deserialize source tokens", e);
    }
  }

  public static int tokenEndOffset(String tokenId) {
    Matcher matcher = TOKEN_ID_PATTERN.matcher(tokenId.trim());
    if (!matcher.matches()) {
      throw new IllegalArgumentException("Invalid source token id: " + tokenId);
    }
    return Integer.parseInt(matcher.group(2));
  }

  public static String tokenId(int startOffset, int endOffset) {
    return "tok:" + startOffset + ":" + endOffset;
  }

  public static Optional<DocumentSourceToken> findToken(String value, String tokenId) {
    return tokenize(value).stream().filter(token -> token.tokenId().equals(tokenId)).findFirst();
  }

  public static int consumeJoinableBoundaryEndOffset(String value, int startOffset) {
    int cursor = startOffset;
    for (DocumentSourceToken token : tokenize(value)) {
      if (token.endOffset() <= cursor) {
        continue;
      }
      if (token.startOffset() != cursor || !isJoinableBoundaryToken(token.value())) {
        break;
      }
      cursor = token.endOffset();
    }
    return cursor;
  }

  public static Optional<String> joinableBoundaryText(
      String value, int startOffset, int endOffset) {
    if (startOffset < 0 || endOffset < startOffset) {
      return Optional.empty();
    }
    if (startOffset == endOffset) {
      return Optional.of("");
    }

    StringBuilder boundary = new StringBuilder();
    int cursor = startOffset;
    for (DocumentSourceToken token : tokenize(value)) {
      if (token.endOffset() <= cursor) {
        continue;
      }
      if (token.startOffset() >= endOffset) {
        break;
      }
      if (token.startOffset() != cursor
          || token.endOffset() > endOffset
          || !isJoinableBoundaryToken(token.value())) {
        return Optional.empty();
      }
      boundary.append(token.value());
      cursor = token.endOffset();
    }

    return cursor == endOffset ? Optional.of(boundary.toString()) : Optional.empty();
  }

  public static boolean isExplicitLinebreakPlaceholderToken(String tokenValue) {
    String trimmed = tokenValue.trim();
    if (!trimmed.startsWith("<") || !trimmed.endsWith(">")) {
      return false;
    }
    String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
    return lower.startsWith("<ph:")
        && lower.contains("linebreak")
        && lower.contains("_id=")
        && lower.contains("_class=explicit-event");
  }

  private static List<DocumentSourceToken> tokenizePlainSlice(String value, int baseOffset) {
    if (value.isEmpty()) {
      return List.of();
    }

    List<DocumentSourceToken> tokens = new ArrayList<>();
    int cursor = 0;
    while (cursor < value.length()) {
      int tokenStart = cursor;
      while (cursor < value.length() && Character.isWhitespace(value.codePointAt(cursor))) {
        int codePoint = value.codePointAt(cursor);
        cursor += Character.charCount(codePoint);
      }
      if (tokenStart != cursor) {
        int start = baseOffset + value.codePointCount(0, tokenStart);
        int end = baseOffset + value.codePointCount(0, cursor);
        tokens.add(
            new DocumentSourceToken(
                tokenId(start, end), value.substring(tokenStart, cursor), start, end));
        if (cursor >= value.length()) {
          break;
        }
      }

      tokenStart = cursor;
      while (cursor < value.length() && !Character.isWhitespace(value.codePointAt(cursor))) {
        int codePoint = value.codePointAt(cursor);
        cursor += Character.charCount(codePoint);
      }
      int start = baseOffset + value.codePointCount(0, tokenStart);
      int end = baseOffset + value.codePointCount(0, cursor);
      tokens.add(
          new DocumentSourceToken(
              tokenId(start, end), value.substring(tokenStart, cursor), start, end));
    }
    return tokens;
  }

  private static boolean isJoinableBoundaryToken(String tokenValue) {
    return tokenValue.codePoints().allMatch(Character::isWhitespace)
        || isExplicitLinebreakPlaceholderToken(tokenValue);
  }

  private static int nextInlineMarkupStart(String value, int fromIndex) {
    int candidate = value.indexOf('<', fromIndex);
    while (candidate >= 0) {
      if (findInlineMarkupEnd(value, candidate) > candidate) {
        return candidate;
      }
      candidate = value.indexOf('<', candidate + 1);
    }
    return value.length();
  }

  private static int findInlineMarkupEnd(String value, int startIndex) {
    if (startIndex >= value.length() || value.charAt(startIndex) != '<') {
      return -1;
    }
    Matcher prefix = INLINE_MARKUP_PREFIX_PATTERN.matcher(value);
    if (!prefix.region(startIndex, value.length()).lookingAt()) {
      return -1;
    }

    boolean inQuotes = false;
    boolean escaped = false;
    for (int index = startIndex + 1; index < value.length(); index += 1) {
      char current = value.charAt(index);
      if (inQuotes) {
        if (escaped) {
          escaped = false;
        } else if (current == '\\') {
          escaped = true;
        } else if (current == '"') {
          inQuotes = false;
        }
        continue;
      }

      if (current == '"') {
        inQuotes = true;
        continue;
      }
      if (current == '>') {
        String candidate = value.substring(startIndex, index + 1);
        return INLINE_MARKUP_PATTERN.matcher(candidate.trim()).matches() ? index + 1 : -1;
      }
    }
    return -1;
  }
}
