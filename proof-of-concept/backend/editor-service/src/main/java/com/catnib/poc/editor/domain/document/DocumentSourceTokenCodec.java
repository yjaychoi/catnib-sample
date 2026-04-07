package com.catnib.poc.editor.domain.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tokenizes and serializes canonical source text for split-anchor validation. */
public final class DocumentSourceTokenCodec {

  private static final Pattern INLINE_MARKUP_PATTERN =
      Pattern.compile("^<\\s*/?\\s*(fmt|ph|code)\\s*:.*?/?>$");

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

      int nextMarkupStart = value.indexOf('<', cursor);
      String plainSlice =
          nextMarkupStart < 0 ? value.substring(cursor) : value.substring(cursor, nextMarkupStart);
      int plainSliceBase = value.codePointCount(0, cursor);
      tokens.addAll(tokenizePlainSlice(plainSlice, plainSliceBase));
      cursor = nextMarkupStart < 0 ? value.length() : nextMarkupStart;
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
      }
      if (cursor >= value.length()) {
        break;
      }

      tokenStart = cursor;
      while (cursor < value.length() && !Character.isWhitespace(value.codePointAt(cursor))) {
        int codePoint = value.codePointAt(cursor);
        cursor += Character.charCount(codePoint);
      }
      while (cursor < value.length() && Character.isWhitespace(value.codePointAt(cursor))) {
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

  private static int findInlineMarkupEnd(String value, int startIndex) {
    if (startIndex >= value.length() || value.charAt(startIndex) != '<') {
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
