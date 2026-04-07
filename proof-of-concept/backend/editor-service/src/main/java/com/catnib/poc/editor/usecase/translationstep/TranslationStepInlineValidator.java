package com.catnib.poc.editor.usecase.translationstep;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
    ArrayDeque<String> openFormats = new ArrayDeque<>();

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
            openFormats.push(tag.payload());
          } else {
            if (openFormats.isEmpty()) {
              throw new PublicBadRequestException(
                  "Closing format tag has no matching opening tag: " + tag.rawToken());
            }
            String expectedPayload = openFormats.pop();
            if (!expectedPayload.equals(tag.payload())) {
              throw new PublicBadRequestException(
                  "Target format tags are not balanced at " + tag.rawToken());
            }
          }
        }
      }
    }

    if (!openFormats.isEmpty()) {
      throw new PublicBadRequestException("Opening format tags remain unclosed");
    }
  }

  private enum InlineTagKind {
    FMT,
    PH,
    CODE
  }

  private enum InlineTagShape {
    OPENING,
    CLOSING,
    SELF_CLOSING
  }

  private record InlineTag(
      InlineTagKind kind, InlineTagShape shape, String payload, String rawToken) {}

  private static final class InlineTagParser {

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
      return Optional.of(
          new TagMatch(
              new InlineTag(
                  kind,
                  closing
                      ? InlineTagShape.CLOSING
                      : selfClosing ? InlineTagShape.SELF_CLOSING : InlineTagShape.OPENING,
                  payload,
                  rawToken),
              end + 1));
    }

    private record TagMatch(InlineTag tag, int endIndex) {}
  }
}
