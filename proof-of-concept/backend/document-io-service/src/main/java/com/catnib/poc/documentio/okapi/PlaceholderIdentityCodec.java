package com.catnib.poc.documentio.okapi;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.sf.okapi.common.resource.Code;

final class PlaceholderIdentityCodec {

  private static final String ID_KEY = "_id";
  private static final String CLASS_KEY = "_class";
  private static final String DEFAULT_PLACEHOLDER_KIND = "x";

  private PlaceholderIdentityCodec() {}

  static String encodeDescriptor(Code code, String semantics) {
    return encodeDescriptor(code, semantics, InlineTagCodec.PlaceholderClass.NONE);
  }

  static String encodeDescriptor(
      Code code, String semantics, InlineTagCodec.PlaceholderClass placeholderClass) {
    List<InlineTagCodec.PayloadField> fields = new ArrayList<>();
    fields.addAll(visibleFields(semantics, code));
    if (fields.isEmpty()) {
      fields.add(InlineTagCodec.flag(DEFAULT_PLACEHOLDER_KIND));
    }
    if (code != null && code.getId() >= 0) {
      fields.add(InlineTagCodec.field(ID_KEY, String.valueOf(code.getId())));
    }
    fields.add(
        InlineTagCodec.field(
            CLASS_KEY,
            (placeholderClass == null ? InlineTagCodec.PlaceholderClass.NONE : placeholderClass)
                .wireValue()));
    return InlineTagCodec.serializePayload(fields);
  }

  private static List<InlineTagCodec.PayloadField> visibleFields(String semantics, Code code) {
    String trimmedSemantics = semantics == null ? "" : semantics.trim();
    if (!trimmedSemantics.isBlank()) {
      return new ArrayList<>(InlineTagCodec.parsePayloadFields(trimmedSemantics));
    }
    if (code != null && code.getType() != null && !code.getType().isBlank()) {
      return List.of(InlineTagCodec.flag(code.getType().trim()));
    }
    return List.of();
  }

  static Optional<PlaceholderTag> parseTagToken(String tokenValue) {
    Optional<InlineTagCodec.InlineTag> tag = InlineTagCodec.parseTag(tokenValue);
    if (tag.isEmpty() || tag.get().kind() != InlineTagCodec.TagKind.PH) {
      return Optional.empty();
    }
    InlineTagCodec.InlineTag parsed = tag.get();
    return Optional.of(
        new PlaceholderTag(
            parsed.placeholderKind(),
            parsed.placeholderId().orElse(null),
            parsed.placeholderClass(),
            parsed.rawPayload()));
  }

  static boolean isLineBreakKind(String kind) {
    return "linebreak".equals(kind == null ? "" : kind.trim());
  }

  record PlaceholderTag(
      String kind,
      Integer codeId,
      InlineTagCodec.PlaceholderClass placeholderClass,
      String descriptor) {}
}
