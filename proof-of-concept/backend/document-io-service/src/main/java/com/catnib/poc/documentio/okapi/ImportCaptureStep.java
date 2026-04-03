package com.catnib.poc.documentio.okapi;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import javax.xml.namespace.QName;
import javax.xml.stream.events.Attribute;
import javax.xml.stream.events.StartElement;
import javax.xml.stream.events.XMLEvent;
import net.sf.okapi.common.Event;
import net.sf.okapi.common.ISkeleton;
import net.sf.okapi.common.pipeline.BasePipelineStep;
import net.sf.okapi.common.resource.Code;
import net.sf.okapi.common.resource.DocumentPart;
import net.sf.okapi.common.resource.ITextUnit;
import net.sf.okapi.common.resource.StartGroup;
import net.sf.okapi.common.resource.StartSubDocument;
import net.sf.okapi.common.resource.TextFragment;

public class ImportCaptureStep extends BasePipelineStep {

  private static final String BLOCK_SKELETON_CLASS_NAME =
      "net.sf.okapi.filters.openxml.BlockSkeleton";
  private static final String RUN_PROPERTIES_PAIR_CLASS_NAME =
      "net.sf.okapi.filters.openxml.RunPropertiesPairWithDetectedRunFonts";
  private static final Class<?> RUN_PROPERTIES_CLASS =
      loadClass("net.sf.okapi.filters.openxml.RunProperties");
  private static final Class<?> RUN_PROPERTIES_PAIR_CLASS =
      loadClass(RUN_PROPERTIES_PAIR_CLASS_NAME);
  private static final Method CREATE_CODE_TYPE_METHOD = resolveCreateCodeTypeMethod();
  private static final String PLACEHOLDER_LINEBREAK = "linebreak";
  private static final String PLACEHOLDER_TAB = "tab";

  private final List<CapturedTextUnit> capturedTextUnits = new ArrayList<>();
  private final Deque<String> groupStack = new ArrayDeque<>();
  private final Map<String, Integer> subDocOrdinalCounter = new LinkedHashMap<>();
  private final Map<String, Method> noArgMethodCache = new ConcurrentHashMap<>();
  private final Map<String, Method> oneArgMethodCache = new ConcurrentHashMap<>();
  private final Map<String, String> resourceTypesById = new LinkedHashMap<>();
  private String currentSubDocument = "__root__";

  public List<CapturedTextUnit> capturedTextUnits() {
    return capturedTextUnits.stream()
        .map(
            tu ->
                new CapturedTextUnit(
                    tu.subdocumentName(),
                    tu.groupPath(),
                    tu.tuId(),
                    tu.parentId(),
                    resolveParentResourceType(tu.parentId(), tu.parentResourceType()),
                    tu.referent(),
                    tu.referenceCount(),
                    tu.ordinalInSubdocument(),
                    tu.sourcePlainText(),
                    tu.sourceCodedText(),
                    tu.sourceFingerprint(),
                    tu.fmtReinsertionCapable(),
                    tu.properties(),
                    List.copyOf(tu.sourceInlineTagBindings())))
        .toList();
  }

  @Override
  public String getName() {
    return "ImportCaptureStep";
  }

  @Override
  public String getDescription() {
    return "Captures OpenXML text units into app-owned persistence payloads.";
  }

  @Override
  protected Event handleStartSubDocument(Event event) {
    StartSubDocument subDocument = (StartSubDocument) event.getResource();
    String name = subDocument.getName();
    if (name == null || name.isBlank()) {
      name = subDocument.getId();
    }
    currentSubDocument = (name == null || name.isBlank()) ? "__subdoc__" : name;
    subDocOrdinalCounter.putIfAbsent(currentSubDocument, 0);
    return event;
  }

  @Override
  protected Event handleEndSubDocument(Event event) {
    currentSubDocument = "__root__";
    groupStack.clear();
    return event;
  }

  @Override
  protected Event handleStartGroup(Event event) {
    StartGroup group = (StartGroup) event.getResource();
    String candidate = group.getName();
    if (candidate == null || candidate.isBlank()) {
      candidate = group.getId();
    }
    if (candidate == null || candidate.isBlank()) {
      candidate = "group";
    }
    groupStack.push(candidate);
    return event;
  }

  @Override
  protected Event handleEndGroup(Event event) {
    if (!groupStack.isEmpty()) {
      groupStack.pop();
    }
    return event;
  }

  @Override
  protected Event handleDocumentPart(Event event) {
    DocumentPart documentPart = event.getDocumentPart();
    if (documentPart.getId() != null && !documentPart.getId().isBlank()) {
      resourceTypesById.put(documentPart.getId(), AnchorKeys.PARENT_RESOURCE_TYPE_DOCUMENT_PART);
    }
    return event;
  }

  @Override
  protected Event handleTextUnit(Event event) {
    ITextUnit tu = event.getTextUnit();
    if (tu.getId() != null && !tu.getId().isBlank()) {
      resourceTypesById.put(tu.getId(), AnchorKeys.PARENT_RESOURCE_TYPE_TEXT_UNIT);
    }
    if (!tu.isTranslatable()) {
      return event;
    }

    TextFragment fragment = tu.getSource().getUnSegmentedContentCopy();
    Map<Integer, String> semanticsByCodeIndex = resolveSemanticsByCodeIndex(tu, fragment);
    RenderedInlineText rendered = renderInlineAwareText(fragment, semanticsByCodeIndex);
    String plain = rendered.text();
    if (plain.isBlank()) {
      return event;
    }

    Map<String, String> properties = new LinkedHashMap<>();
    for (String propertyName : tu.getPropertyNames()) {
      properties.put(propertyName, tu.getProperty(propertyName).getValue());
    }

    String coded = fragment.getCodedText();
    String codeTopology =
        fragment.getCodes().stream()
            .map(code -> code.getTagType() + ":" + code.getId() + ":" + code.getData())
            .collect(Collectors.joining("|"));

    int ordinal = subDocOrdinalCounter.merge(currentSubDocument, 1, Integer::sum);
    String fp = Hashing.sha256(coded + "\n" + codeTopology);

    capturedTextUnits.add(
        new CapturedTextUnit(
            currentSubDocument,
            groupPath(),
            tu.getId(),
            tu.getParentId(),
            resolveParentResourceType(tu.getParentId(), null),
            tu.isReferent(),
            tu.getReferenceCount(),
            ordinal,
            plain,
            coded,
            fp,
            FmtReinsertionCapability.isFmtReinsertionCapable(tu.getSkeleton()),
            properties,
            rendered.bindings()));
    return event;
  }

  private String resolveParentResourceType(String parentId, String fallback) {
    if (parentId == null || parentId.isBlank()) {
      return null;
    }
    String resolved = resourceTypesById.get(parentId);
    if (resolved != null && !resolved.isBlank()) {
      return resolved;
    }
    return (fallback == null || fallback.isBlank())
        ? AnchorKeys.PARENT_RESOURCE_TYPE_UNKNOWN
        : fallback;
  }

  private RenderedInlineText renderInlineAwareText(
      TextFragment fragment, Map<Integer, String> semanticsByCodeIndex) {
    if (!fragment.hasCode()) {
      return new RenderedInlineText(UnicodeOffsets.nfc(fragment.toText()), List.of());
    }

    String codedText = fragment.getCodedText();
    List<Code> codes = fragment.getCodes();
    StringBuilder rendered = new StringBuilder(codedText.length());
    Deque<Map<String, BoundSemanticToken>> activeSemantics = new ArrayDeque<>();
    List<BoundSemanticToken> emitted = new ArrayList<>();
    List<SourceInlineTagBinding> bindings = new ArrayList<>();

    for (int i = 0; i < codedText.length(); ) {
      char ch = codedText.charAt(i);
      if (!TextFragment.isMarker(ch)) {
        int chunkStart = i;
        while (i < codedText.length() && !TextFragment.isMarker(codedText.charAt(i))) {
          i++;
        }
        emitSemanticTransition(rendered, emitted, effectiveSemantics(activeSemantics), bindings);
        rendered.append(codedText, chunkStart, i);
        continue;
      }

      if (i + 1 >= codedText.length()) {
        break;
      }
      int codeIndex = TextFragment.toIndex(codedText.charAt(i + 1));
      i += 2;
      if (codeIndex < 0 || codeIndex >= codes.size()) {
        continue;
      }
      Code code = codes.get(codeIndex);
      String semantics = resolvedSemanticDescriptor(code, codeIndex, semanticsByCodeIndex);
      switch (code.getTagType()) {
        case OPENING -> activeSemantics.push(parseBoundDescriptor(semantics, code.getId()));
        case CLOSING -> {
          if (!activeSemantics.isEmpty()) {
            activeSemantics.pop();
          }
        }
        case PLACEHOLDER -> {
          emitSemanticTransition(rendered, emitted, effectiveSemantics(activeSemantics), bindings);
          String descriptor = resolvedPlaceholderDescriptor(code, codeIndex, semanticsByCodeIndex);
          if (!descriptor.isBlank()) {
            String rawToken = "<ph:" + descriptor + "/>";
            rendered.append(rawToken);
            bindings.add(
                new SourceInlineTagBinding(
                    rawToken,
                    SourceInlineTagBinding.Kind.PH,
                    SourceInlineTagBinding.Shape.SELF_CLOSING,
                    null,
                    null,
                    code.getId()));
          }
        }
        default -> {
          emitSemanticTransition(rendered, emitted, effectiveSemantics(activeSemantics), bindings);
          if (!semantics.isBlank()) {
            rendered.append("<code:").append(semantics).append(">");
          }
        }
      }
    }

    emitSemanticTransition(rendered, emitted, List.of(), bindings);
    return new RenderedInlineText(UnicodeOffsets.nfc(rendered.toString()), List.copyOf(bindings));
  }

  private String resolvedSemanticDescriptor(
      Code code, int codeIndex, Map<Integer, String> semanticsByCodeIndex) {
    String semantics =
        semanticsByCodeIndex.containsKey(codeIndex)
            ? semanticsByCodeIndex.get(codeIndex)
            : semanticDescriptor(code.getType());
    return semantics == null ? "" : semantics.trim();
  }

  private String resolvedPlaceholderDescriptor(
      Code code, int codeIndex, Map<Integer, String> semanticsByCodeIndex) {
    if (semanticsByCodeIndex.containsKey(codeIndex)) {
      return semanticsByCodeIndex.get(codeIndex);
    }
    PlaceholderSemantics semantics = placeholderSemanticDescriptor(code, null);
    return PlaceholderIdentityCodec.encodeDescriptor(
        code, semantics.descriptor(), semantics.placeholderClass());
  }

  private List<BoundSemanticToken> effectiveSemantics(
      Deque<Map<String, BoundSemanticToken>> activeSemantics) {
    if (activeSemantics.isEmpty()) {
      return List.of();
    }
    Map<String, BoundSemanticToken> merged = new LinkedHashMap<>();
    Iterator<Map<String, BoundSemanticToken>> iterator = activeSemantics.descendingIterator();
    while (iterator.hasNext()) {
      Map<String, BoundSemanticToken> current = iterator.next();
      for (Map.Entry<String, BoundSemanticToken> entry : current.entrySet()) {
        String key = entry.getKey();
        if (key == null || key.isBlank()) {
          continue;
        }
        merged.put(key, entry.getValue());
      }
    }
    if (merged.isEmpty()) {
      return List.of();
    }
    return merged.entrySet().stream()
        .map(Map.Entry::getValue)
        .sorted(
            Comparator.comparingInt((BoundSemanticToken token) -> semanticPriority(token.key()))
                .thenComparing(BoundSemanticToken::key))
        .toList();
  }

  private int semanticPriority(String key) {
    return switch (key) {
      case "size" -> 0;
      case "sizeCs" -> 1;
      default -> 10;
    };
  }

  private void emitSemanticTransition(
      StringBuilder out,
      List<BoundSemanticToken> emitted,
      List<BoundSemanticToken> target,
      List<SourceInlineTagBinding> bindings) {
    Map<String, BoundSemanticToken> currentByKey = new LinkedHashMap<>();
    for (BoundSemanticToken token : emitted) {
      currentByKey.put(token.key(), token);
    }
    Map<String, BoundSemanticToken> targetByKey = new LinkedHashMap<>();
    for (BoundSemanticToken token : target) {
      targetByKey.put(token.key(), token);
    }

    for (int i = emitted.size() - 1; i >= 0; i--) {
      BoundSemanticToken existing = emitted.get(i);
      BoundSemanticToken next = targetByKey.get(existing.key());
      if (!sameSemantic(existing, next)) {
        out.append("</fmt:").append(existing.descriptor()).append(">");
      }
    }

    List<BoundSemanticToken> opening = new ArrayList<>();
    for (Map.Entry<String, BoundSemanticToken> entry : targetByKey.entrySet()) {
      BoundSemanticToken next = entry.getValue();
      BoundSemanticToken existing = currentByKey.get(entry.getKey());
      if (!sameSemantic(next, existing)) {
        opening.add(next);
      }
    }
    opening.sort(semanticTokenComparator());
    for (BoundSemanticToken token : opening) {
      String rawToken = "<fmt:" + token.descriptor() + ">";
      out.append(rawToken);
      bindings.add(
          new SourceInlineTagBinding(
              rawToken,
              SourceInlineTagBinding.Kind.FMT,
              SourceInlineTagBinding.Shape.OPENING,
              token.key(),
              token.value(),
              token.sourceCodeId()));
    }

    emitted.clear();
    emitted.addAll(target);
  }

  private boolean sameSemantic(BoundSemanticToken left, BoundSemanticToken right) {
    if (left == null || right == null) {
      return left == right;
    }
    return Objects.equals(left.key(), right.key()) && Objects.equals(left.value(), right.value());
  }

  private Comparator<BoundSemanticToken> semanticTokenComparator() {
    return Comparator.comparingInt((BoundSemanticToken token) -> semanticPriority(token.key()))
        .thenComparing(BoundSemanticToken::key);
  }

  private String semanticDescriptor(String codeType) {
    if (codeType == null || codeType.isBlank()) {
      return "code";
    }

    String normalized = codeType;
    if (normalized.startsWith(Code.EXTENDED_CODE_TYPE_PREFIX)) {
      normalized = normalized.substring(Code.EXTENDED_CODE_TYPE_PREFIX.length());
    }

    List<InlineTagCodec.PayloadField> fields = new ArrayList<>();
    for (String part : normalized.split(Code.EXTENDED_CODE_TYPE_DELIMITER)) {
      if (part == null || part.isBlank()) {
        continue;
      }
      int valueSeparator = part.indexOf(Code.EXTENDED_CODE_TYPE_VALUE_DELIMITER);
      if (valueSeparator <= 0) {
        fields.add(InlineTagCodec.flag(part.trim()));
        continue;
      }
      String key = part.substring(0, valueSeparator).trim();
      String value = part.substring(valueSeparator + 1).trim();
      if (value.isBlank()) {
        fields.add(InlineTagCodec.flag(key));
      } else {
        fields.add(InlineTagCodec.field(key, value));
      }
    }

    if (fields.isEmpty()) {
      return normalized.trim();
    }
    return InlineTagCodec.serializePayload(fields);
  }

  private Map<Integer, String> resolveSemanticsByCodeIndex(
      ITextUnit textUnit, TextFragment fragment) {
    if (!fragment.hasCode()) {
      return Map.of();
    }

    ISkeleton skeleton = textUnit.getSkeleton();
    if (skeleton == null || !BLOCK_SKELETON_CLASS_NAME.equals(skeleton.getClass().getName())) {
      return Map.of();
    }

    try {
      Object basePair = invokeNoArg(skeleton, "baseRunPropertiesPairWithDetectedRunFonts");
      Object baseCombined = invokeNoArg(basePair, "combined");

      Object rawCodes = invokeNoArg(skeleton, "codes");
      if (!(rawCodes instanceof Map<?, ?> codeMap)) {
        return Map.of();
      }
      return deriveCodeSemanticsFromOkapiMinified(fragment, codeMap, baseCombined);
    } catch (ReflectiveOperationException | RuntimeException ex) {
      return Map.of();
    }
  }

  private Map<Integer, String> deriveCodeSemanticsFromOkapiMinified(
      TextFragment fragment, Map<?, ?> codeMap, Object baseRunProperties)
      throws ReflectiveOperationException {
    Map<Integer, String> byCodeIndex = new LinkedHashMap<>();
    Deque<ActiveSpan> activeStack = new ArrayDeque<>();
    String codedText = fragment.getCodedText();
    List<Code> codes = fragment.getCodes();

    for (int i = 0; i < codedText.length(); i++) {
      char marker = codedText.charAt(i);
      if (!TextFragment.isMarker(marker) || i + 1 >= codedText.length()) {
        continue;
      }
      int codeIndex = TextFragment.toIndex(codedText.charAt(++i));
      if (codeIndex < 0 || codeIndex >= codes.size()) {
        continue;
      }
      Code code = codes.get(codeIndex);
      if (code.getTagType() == TextFragment.TagType.OPENING) {
        ActiveSpan parentSpan = activeStack.peek();
        Object parentRunProperties =
            parentSpan == null ? baseRunProperties : parentSpan.runProperties();
        Object currentRunProperties = parentRunProperties;
        String semantics = null;

        Object pair = codeMap.get(code.getId());
        if (pair != null
            && RUN_PROPERTIES_PAIR_CLASS != null
            && RUN_PROPERTIES_PAIR_CLASS.isInstance(pair)) {
          currentRunProperties = invokeNoArg(pair, "combined");
          Object directRunProperties = invokeNoArg(pair, "direct");
          Object minifiedForCodeType =
              parentRunProperties == null
                  ? currentRunProperties
                  : invokeSingleArg(currentRunProperties, "minified", parentRunProperties);
          semantics = okapiSemanticDescriptorUnchecked(minifiedForCodeType, directRunProperties);
          if (semantics != null && !semantics.isBlank()) {
            byCodeIndex.put(codeIndex, semantics);
          }
        }
        if (currentRunProperties != null) {
          activeStack.push(new ActiveSpan(currentRunProperties, semantics));
        }
      } else if (code.getTagType() == TextFragment.TagType.CLOSING && !activeStack.isEmpty()) {
        ActiveSpan span = activeStack.pop();
        if (span.semantics() != null && !span.semantics().isBlank()) {
          byCodeIndex.put(codeIndex, span.semantics());
        }
      } else if (code.getTagType() == TextFragment.TagType.PLACEHOLDER) {
        PlaceholderSemantics semantics =
            placeholderSemanticDescriptor(code, codeMap.get(code.getId()));
        String descriptor =
            PlaceholderIdentityCodec.encodeDescriptor(
                code, semantics.descriptor(), semantics.placeholderClass());
        if (!descriptor.isBlank()) {
          byCodeIndex.put(codeIndex, descriptor);
        }
      }
    }

    return byCodeIndex;
  }

  private PlaceholderSemantics placeholderSemanticDescriptor(Code code, Object codeObject) {
    String classified = classifyPlaceholderSemantic(codeObject);
    if (classified != null && !classified.isBlank()) {
      return new PlaceholderSemantics(classified, InlineTagCodec.PlaceholderClass.EXPLICIT_EVENT);
    }
    String fallback = fallbackPlaceholderSemanticDescriptor(code);
    if (!fallback.isBlank()) {
      return new PlaceholderSemantics(fallback, InlineTagCodec.PlaceholderClass.FALLBACK_CODE_TYPE);
    }
    return new PlaceholderSemantics("x", InlineTagCodec.PlaceholderClass.NONE);
  }

  private String fallbackPlaceholderSemanticDescriptor(Code code) {
    if (code == null || code.getType() == null || code.getType().isBlank()) {
      return "";
    }
    return semanticDescriptor(code.getType());
  }

  private String classifyPlaceholderSemantic(Object codeObject) {
    List<XMLEvent> events = extractCodeObjectEvents(codeObject);
    if (events.isEmpty()) {
      return "";
    }

    for (XMLEvent event : events) {
      if (!event.isStartElement()) {
        continue;
      }
      StartElement start = event.asStartElement();
      if (isLineBreakStartElement(start)) {
        return PLACEHOLDER_LINEBREAK;
      }
      if (isTabStartElement(start)) {
        return PLACEHOLDER_TAB;
      }
    }
    return "";
  }

  @SuppressWarnings("unchecked")
  private List<XMLEvent> extractCodeObjectEvents(Object codeObject) {
    if (codeObject == null) {
      return List.of();
    }
    if (codeObject instanceof XMLEvent xmlEvent) {
      return List.of(xmlEvent);
    }
    if (codeObject instanceof List<?> rawList) {
      List<XMLEvent> events = new ArrayList<>();
      for (Object item : rawList) {
        if (item instanceof XMLEvent xmlEvent) {
          events.add(xmlEvent);
        }
      }
      return events.isEmpty() ? List.of() : events;
    }
    try {
      Object rawEvents = invokeAnyNoArg(codeObject, "getEvents");
      if (rawEvents instanceof List<?> list) {
        List<XMLEvent> events = new ArrayList<>();
        for (Object item : list) {
          if (item instanceof XMLEvent xmlEvent) {
            events.add(xmlEvent);
          }
        }
        return events.isEmpty() ? List.of() : events;
      }
    } catch (ReflectiveOperationException ignored) {
      return List.of();
    }
    return List.of();
  }

  private boolean isLineBreakStartElement(StartElement start) {
    String localPart = start.getName().getLocalPart();
    if ("cr".equals(localPart)) {
      return true;
    }
    if (!"br".equals(localPart)) {
      return false;
    }
    String breakType = breakType(start);
    return breakType == null
        || (!"page".equalsIgnoreCase(breakType) && !"column".equalsIgnoreCase(breakType));
  }

  private boolean isTabStartElement(StartElement start) {
    return "tab".equals(start.getName().getLocalPart());
  }

  private String breakType(StartElement start) {
    Attribute attribute =
        start.getAttributeByName(new QName(start.getName().getNamespaceURI(), "type"));
    if (attribute == null) {
      attribute = start.getAttributeByName(new QName("type"));
    }
    return attribute == null ? null : attribute.getValue();
  }

  private String okapiSemanticDescriptorUnchecked(
      Object combinedRunProperties, Object directRunProperties) {
    try {
      return okapiSemanticDescriptor(combinedRunProperties, directRunProperties);
    } catch (ReflectiveOperationException ex) {
      return "";
    }
  }

  private String okapiSemanticDescriptor(Object combinedRunProperties, Object directRunProperties)
      throws ReflectiveOperationException {
    String codeType = invokeCodeTypeFactory(combinedRunProperties);
    if (codeType != null && !codeType.isBlank()) {
      Map<String, String> merged = parseDescriptor(semanticDescriptor(codeType));
      for (Map.Entry<String, String> entry :
          sizeOnlySemantics(
                  directRunProperties == null ? combinedRunProperties : directRunProperties)
              .entrySet()) {
        merged.putIfAbsent(entry.getKey(), entry.getValue());
      }
      return descriptorString(merged);
    }
    return genericRunPropertiesDescriptor(
        directRunProperties == null ? combinedRunProperties : directRunProperties);
  }

  private Map<String, String> sizeOnlySemantics(Object runProperties)
      throws ReflectiveOperationException {
    Map<String, String> normalized =
        normalizeRunPropertiesSemantics(extractRunPropertiesSemantics(runProperties));
    if (normalized.isEmpty()) {
      return Map.of();
    }
    Map<String, String> sizes = new LinkedHashMap<>();
    String size = normalized.get("size");
    if (size != null && !size.isBlank()) {
      sizes.put("size", size);
    }
    String sizeCs = normalized.get("sizeCs");
    if (sizeCs != null && !sizeCs.isBlank()) {
      sizes.put("sizeCs", sizeCs);
    }
    return sizes;
  }

  private Map<String, String> parseDescriptor(String descriptor) {
    if (descriptor == null || descriptor.isBlank()) {
      return new LinkedHashMap<>();
    }
    Map<String, String> parsed = new LinkedHashMap<>();
    for (InlineTagCodec.PayloadField field : InlineTagCodec.parsePayloadFields(descriptor)) {
      if (field.metadata()) {
        continue;
      }
      String key = field.key();
      String value = normalizeSemanticValue(key, field.value());
      String normalizedKey = normalizeSemanticKey(key, value);
      if (isSuppressedSemantic(normalizedKey, value)) {
        continue;
      }
      parsed.put(normalizedKey, value);
    }
    return parsed;
  }

  private Map<String, BoundSemanticToken> parseBoundDescriptor(
      String descriptor, int sourceCodeId) {
    if (descriptor == null || descriptor.isBlank()) {
      return new LinkedHashMap<>();
    }
    Map<String, BoundSemanticToken> parsed = new LinkedHashMap<>();
    for (InlineTagCodec.PayloadField field : InlineTagCodec.parsePayloadFields(descriptor)) {
      if (field.metadata()) {
        continue;
      }
      String key = field.key();
      String value = normalizeSemanticValue(key, field.value());
      String normalizedKey = normalizeSemanticKey(key, value);
      if (isSuppressedSemantic(normalizedKey, value)) {
        continue;
      }
      parsed.put(normalizedKey, new BoundSemanticToken(normalizedKey, value, sourceCodeId));
    }
    return parsed;
  }

  private String descriptorString(Map<String, String> semantics) {
    if (semantics.isEmpty()) {
      return "";
    }
    List<InlineTagCodec.PayloadField> labels = new ArrayList<>(semantics.size());
    for (Map.Entry<String, String> entry : semantics.entrySet()) {
      String value = entry.getValue();
      labels.add(
          value == null || value.isBlank()
              ? InlineTagCodec.flag(entry.getKey())
              : InlineTagCodec.field(entry.getKey(), value));
    }
    return InlineTagCodec.serializePayload(labels);
  }

  private String invokeCodeTypeFactory(Object runProperties) throws ReflectiveOperationException {
    if (CREATE_CODE_TYPE_METHOD == null
        || RUN_PROPERTIES_CLASS == null
        || runProperties == null
        || !RUN_PROPERTIES_CLASS.isInstance(runProperties)) {
      return "";
    }
    Object result = CREATE_CODE_TYPE_METHOD.invoke(null, runProperties);
    return result == null ? "" : result.toString();
  }

  private String genericRunPropertiesDescriptor(Object runProperties)
      throws ReflectiveOperationException {
    Map<String, String> semantics =
        normalizeRunPropertiesSemantics(extractRunPropertiesSemantics(runProperties));
    if (semantics.isEmpty()) {
      return "";
    }
    return descriptorString(semantics);
  }

  private Map<String, String> normalizeRunPropertiesSemantics(Map<String, String> semantics) {
    if (semantics.isEmpty()) {
      return semantics;
    }
    Map<String, String> normalized = new LinkedHashMap<>();
    String sz = semantics.get("sz");
    String szCs = semantics.get("szCs");
    for (Map.Entry<String, String> entry : semantics.entrySet()) {
      String key = entry.getKey();
      String value = entry.getValue();
      if ("rFonts".equals(key) || key.startsWith("rFonts.")) {
        continue;
      }
      if ("sz".equals(key)) {
        normalized.put("size", halfPointToPt(value));
        continue;
      }
      if ("szCs".equals(key)) {
        if (sz != null && sz.equals(szCs)) {
          continue;
        }
        normalized.put("sizeCs", halfPointToPt(value));
        continue;
      }
      normalized.put(key, value);
    }
    return normalized;
  }

  private String halfPointToPt(String raw) {
    if (raw == null || raw.isBlank()) {
      return raw;
    }
    try {
      BigDecimal halfPoints = new BigDecimal(raw.trim());
      BigDecimal points = halfPoints.divide(new BigDecimal("2"));
      return points.stripTrailingZeros().toPlainString() + "pt";
    } catch (NumberFormatException ex) {
      return raw;
    }
  }

  @SuppressWarnings("unchecked")
  private Map<String, String> extractRunPropertiesSemantics(Object runProperties)
      throws ReflectiveOperationException {
    if (runProperties == null) {
      return Map.of();
    }
    List<Object> properties = (List<Object>) invokeNoArg(runProperties, "properties");
    if (properties == null || properties.isEmpty()) {
      return Map.of();
    }

    Map<String, String> semantics = new LinkedHashMap<>();
    for (Object property : properties) {
      for (SemanticEntry entry : extractPropertyEntries(property)) {
        semantics.put(entry.key(), entry.value());
      }
    }
    return semantics;
  }

  @SuppressWarnings("unchecked")
  private List<SemanticEntry> extractPropertyEntries(Object property)
      throws ReflectiveOperationException {
    Object qNameValue = invokeAnyNoArg(property, "getName");
    if (!(qNameValue instanceof QName qName)) {
      return List.of();
    }
    String rawKey = qName.getLocalPart();
    String value = asTrimmedString(invokeAnyNoArg(property, "value"));
    if (value != null) {
      String normalizedValue = normalizeFlagValue(value);
      String normalizedKey = normalizeSemanticKey(rawKey, normalizedValue);
      normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
      if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, normalizedValue));
    }

    List<XMLEvent> events = (List<XMLEvent>) invokeAnyNoArg(property, "getEvents");
    if (events == null || events.isEmpty() || !events.getFirst().isStartElement()) {
      String normalizedKey = normalizeSemanticKey(rawKey, null);
      if (isSuppressedSemantic(normalizedKey, null)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, null));
    }

    Map<String, String> attrs = startElementAttributes(events.getFirst().asStartElement());
    String val = asTrimmedString(attrs.get("val"));
    if (val != null) {
      String normalizedValue = normalizeFlagValue(val);
      String normalizedKey = normalizeSemanticKey(rawKey, normalizedValue);
      normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
      if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, normalizedValue));
    }
    String descendantValue = descendantSemanticValue(events);
    if (descendantValue != null) {
      String normalizedValue = normalizeFlagValue(descendantValue);
      String normalizedKey = normalizeSemanticKey(rawKey, normalizedValue);
      normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
      if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, normalizedValue));
    }

    if (attrs.isEmpty()) {
      String normalizedKey = normalizeSemanticKey(rawKey, null);
      if (isSuppressedSemantic(normalizedKey, null)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, null));
    }

    List<String> distinctValues =
        attrs.values().stream()
            .map(this::asTrimmedString)
            .filter(v -> v != null && !v.isBlank())
            .distinct()
            .toList();
    if (distinctValues.size() == 1) {
      String normalizedValue = normalizeFlagValue(distinctValues.getFirst());
      String normalizedKey = normalizeSemanticKey(rawKey, normalizedValue);
      normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
      if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
        return List.of();
      }
      return List.of(new SemanticEntry(normalizedKey, normalizedValue));
    }

    List<SemanticEntry> expanded = new ArrayList<>();
    for (Map.Entry<String, String> attr : attrs.entrySet()) {
      String attrValue = asTrimmedString(attr.getValue());
      if (attrValue == null) {
        continue;
      }
      String normalizedValue = normalizeFlagValue(attrValue);
      String normalizedKey = normalizeSemanticKey(rawKey + "." + attr.getKey(), normalizedValue);
      normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
      if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
        continue;
      }
      expanded.add(new SemanticEntry(normalizedKey, normalizedValue));
    }
    return expanded;
  }

  private String descendantSemanticValue(List<XMLEvent> events) {
    if (events == null || events.size() < 2) {
      return null;
    }
    for (int i = 1; i < events.size(); i++) {
      XMLEvent event = events.get(i);
      if (!event.isStartElement()) {
        continue;
      }
      Map<String, String> attrs = startElementAttributes(event.asStartElement());
      String value = firstNonBlank(attrs, "val", "rgb", "lastClr");
      if (value != null) {
        return value;
      }
      if (attrs.size() == 1) {
        String onlyValue = asTrimmedString(attrs.values().iterator().next());
        if (onlyValue != null) {
          return onlyValue;
        }
      }
    }
    return null;
  }

  private String normalizeSemanticKey(String key, String value) {
    if (key == null || key.isBlank()) {
      return key;
    }
    if (key.endsWith("Fill") && isHexColor(value)) {
      return "color";
    }
    return key;
  }

  private boolean isSuppressedSemantic(String key, String value) {
    if (key == null || key.isBlank()) {
      return true;
    }
    if ("color".equals(key) && isDefaultBlack(value)) {
      return true;
    }
    return false;
  }

  private boolean isDefaultBlack(String value) {
    if (value == null) {
      return false;
    }
    String normalized = value.replace("#", "").trim();
    return "000000".equalsIgnoreCase(normalized) || "FF000000".equalsIgnoreCase(normalized);
  }

  private boolean isHexColor(String value) {
    if (value == null) {
      return false;
    }
    String normalized = value.replace("#", "").trim();
    return normalized.matches("(?i)[0-9a-f]{6}") || normalized.matches("(?i)[0-9a-f]{8}");
  }

  private String normalizeSemanticValue(String key, String value) {
    if (value == null || key == null) {
      return value;
    }
    if (("color".equals(key) || "highlight".equals(key)) && value.contains(",")) {
      String first = value.substring(0, value.indexOf(',')).trim();
      if (isHexColor(first)) {
        return first;
      }
    }
    return value;
  }

  private String firstNonBlank(Map<String, String> attrs, String... keys) {
    if (attrs == null || attrs.isEmpty()) {
      return null;
    }
    for (String key : keys) {
      String value = asTrimmedString(attrs.get(key));
      if (value != null) {
        return value;
      }
    }
    return null;
  }

  private Map<String, String> startElementAttributes(StartElement startElement) {
    if (startElement == null) {
      return Map.of();
    }
    Map<String, String> attrs = new LinkedHashMap<>();
    Iterator<?> it = startElement.getAttributes();
    while (it.hasNext()) {
      Attribute attribute = (Attribute) it.next();
      attrs.put(attribute.getName().getLocalPart(), attribute.getValue());
    }
    return attrs;
  }

  private String normalizeFlagValue(String value) {
    if (value == null) {
      return null;
    }
    String normalized = value.trim();
    if (normalized.isEmpty()) {
      return null;
    }
    if ("1".equals(normalized)
        || "true".equalsIgnoreCase(normalized)
        || "on".equalsIgnoreCase(normalized)) {
      return null;
    }
    return normalized;
  }

  private String asTrimmedString(Object value) {
    if (value == null) {
      return null;
    }
    String text = value.toString().trim();
    return text.isEmpty() ? null : text;
  }

  private Object invokeNoArg(Object target, String methodName) throws ReflectiveOperationException {
    Method method = resolveNoArgMethod(target.getClass(), methodName, false);
    return method.invoke(target);
  }

  private Object invokeAnyNoArg(Object target, String methodName)
      throws ReflectiveOperationException {
    Method method = resolveNoArgMethod(target.getClass(), methodName, true);
    return method.invoke(target);
  }

  private Object invokeSingleArg(Object target, String methodName, Object arg)
      throws ReflectiveOperationException {
    Method method = resolveOneArgMethod(target.getClass(), methodName, arg);
    return method.invoke(target, arg);
  }

  private String groupPath() {
    if (groupStack.isEmpty()) {
      return "";
    }
    List<String> path = new ArrayList<>(groupStack.size());
    Iterator<String> iterator = groupStack.descendingIterator();
    while (iterator.hasNext()) {
      path.add(iterator.next());
    }
    return String.join("/", path);
  }

  private Method resolveNoArgMethod(Class<?> startType, String methodName, boolean searchSuper)
      throws NoSuchMethodException {
    String key = startType.getName() + "#" + methodName + "#" + searchSuper;
    Method cached = noArgMethodCache.get(key);
    if (cached != null) {
      return cached;
    }

    Class<?> current = startType;
    while (current != null) {
      try {
        Method method = current.getDeclaredMethod(methodName);
        method.setAccessible(true);
        noArgMethodCache.put(key, method);
        return method;
      } catch (NoSuchMethodException ignored) {
        if (!searchSuper) {
          break;
        }
        current = current.getSuperclass();
      }
    }
    throw new NoSuchMethodException(startType.getName() + "." + methodName + "()");
  }

  private Method resolveOneArgMethod(Class<?> startType, String methodName, Object arg)
      throws NoSuchMethodException {
    String argTypeName = arg == null ? "null" : arg.getClass().getName();
    String key = startType.getName() + "#" + methodName + "#" + argTypeName;
    Method cached = oneArgMethodCache.get(key);
    if (cached != null) {
      return cached;
    }

    Class<?> current = startType;
    while (current != null) {
      for (Method method : current.getDeclaredMethods()) {
        if (!method.getName().equals(methodName) || method.getParameterCount() != 1) {
          continue;
        }
        Class<?> parameterType = method.getParameterTypes()[0];
        if (arg == null || parameterType.isAssignableFrom(arg.getClass())) {
          method.setAccessible(true);
          oneArgMethodCache.put(key, method);
          return method;
        }
      }
      current = current.getSuperclass();
    }

    throw new NoSuchMethodException(
        startType.getName()
            + "."
            + methodName
            + "("
            + (arg == null ? "null" : arg.getClass().getName())
            + ")");
  }

  private static Class<?> loadClass(String fqcn) {
    try {
      return Class.forName(fqcn);
    } catch (ClassNotFoundException ex) {
      return null;
    }
  }

  private static Method resolveCreateCodeTypeMethod() {
    if (RUN_PROPERTIES_CLASS == null) {
      return null;
    }
    try {
      Class<?> factoryClass = Class.forName("net.sf.okapi.filters.openxml.CodeTypeFactory");
      Method method = factoryClass.getDeclaredMethod("createCodeType", RUN_PROPERTIES_CLASS);
      method.setAccessible(true);
      return method;
    } catch (ReflectiveOperationException ex) {
      return null;
    }
  }

  private record ActiveSpan(Object runProperties, String semantics) {}

  private record RenderedInlineText(String text, List<SourceInlineTagBinding> bindings) {}

  private record BoundSemanticToken(String key, String value, int sourceCodeId) {
    private String descriptor() {
      return value == null || value.isBlank()
          ? InlineTagCodec.serializePayload(List.of(InlineTagCodec.flag(key)))
          : InlineTagCodec.serializePayload(List.of(InlineTagCodec.field(key, value)));
    }
  }

  private record PlaceholderSemantics(
      String descriptor, InlineTagCodec.PlaceholderClass placeholderClass) {}

  private record SemanticEntry(String key, String value) {}
}
