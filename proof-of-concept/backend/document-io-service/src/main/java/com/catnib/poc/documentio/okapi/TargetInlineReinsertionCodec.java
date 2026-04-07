package com.catnib.poc.documentio.okapi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import javax.xml.namespace.QName;
import javax.xml.stream.events.Attribute;
import javax.xml.stream.events.StartElement;
import javax.xml.stream.events.XMLEvent;
import net.sf.okapi.common.ISkeleton;
import net.sf.okapi.common.resource.Code;
import net.sf.okapi.common.resource.TextContainer;
import net.sf.okapi.common.resource.TextFragment;

public final class TargetInlineReinsertionCodec {

  private static final String BLOCK_SKELETON_CLASS_NAME =
      "net.sf.okapi.filters.openxml.BlockSkeleton";
  private static final Class<?> BLOCK_SKELETON_CLASS = loadClass(BLOCK_SKELETON_CLASS_NAME);
  private static final String RUN_PROPERTIES_CLASS_NAME =
      "net.sf.okapi.filters.openxml.RunProperties";
  private static final String RUN_PROPERTIES_PAIR_CLASS_NAME =
      "net.sf.okapi.filters.openxml.RunPropertiesPairWithDetectedRunFonts";
  private static final String RUN_FONTS_CLASS_NAME = "net.sf.okapi.filters.openxml.RunFonts";
  private static final Class<?> RUN_PROPERTIES_CLASS = loadClass(RUN_PROPERTIES_CLASS_NAME);
  private static final Class<?> RUN_PROPERTIES_PAIR_CLASS =
      loadClass(RUN_PROPERTIES_PAIR_CLASS_NAME);
  private static final Class<?> RUN_FONTS_CLASS = loadClass(RUN_FONTS_CLASS_NAME);
  private static final Method CREATE_CODE_TYPE_METHOD = resolveCreateCodeTypeMethod();

  private TargetInlineReinsertionCodec() {}

  public record ReinsertionPlan(TextContainer targetContainer, ISkeleton reinsertionSkeleton) {}

  public static void assertReinsertionSafeTargetText(
      String targetText,
      String sourceText,
      List<SourceInlineTagBinding> sourceInlineTagBindings,
      boolean fmtReinsertionCapable) {
    String safeTarget = targetText == null ? "" : targetText;
    rejectRawNewlines(safeTarget);
    ParsedTarget parsedTarget = parseTarget(safeTarget);
    if (!parsedTarget.hasRecognizedInlineTags()) {
      return;
    }
    if (parsedTarget.hasFmtTags() && !fmtReinsertionCapable) {
      throw new ReinsertionIntegrityException(
          "Target format tags require a reinsertion-capable source skeleton; re-import the document");
    }

    ValidationCatalog catalog = ValidationCatalog.create(sourceText, sourceInlineTagBindings);
    Map<String, Integer> usedVisibleCountByRawToken = new LinkedHashMap<>();
    Map<String, ActiveValidationFormat> activeFormatsByKey = new LinkedHashMap<>();

    for (TargetPiece piece : parsedTarget.pieces()) {
      if (!(piece instanceof TagTargetPiece tagPiece)) {
        continue;
      }
      InlineTagCodec.InlineTag tag = tagPiece.tag();
      validateVisibleUsage(tag, catalog.visibleCountByRawToken(), usedVisibleCountByRawToken);

      switch (tag.kind()) {
        case PH -> {
          if (tag.shape() != InlineTagCodec.TagShape.SELF_CLOSING) {
            throw new ReinsertionIntegrityException(
                "Only self-closing placeholder tags are export-safe: " + tag.rawToken());
          }
          if (catalog.consumeSelfClosingBinding(tag.rawToken()) == null) {
            throw new ReinsertionIntegrityException(
                "Target inline tag cannot be reinserted from source inline topology: "
                    + tag.rawToken());
          }
        }
        case CODE -> {
          if (tag.shape() != InlineTagCodec.TagShape.SELF_CLOSING) {
            throw new ReinsertionIntegrityException(
                "Only self-closing code tags are export-safe: " + tag.rawToken());
          }
          if (catalog.consumeSelfClosingBinding(tag.rawToken()) == null) {
            throw new ReinsertionIntegrityException(
                "Target inline tag cannot be reinserted from source inline topology: "
                    + tag.rawToken());
          }
        }
        case FMT -> {
          switch (tag.shape()) {
            case OPENING -> {
              SourceInlineTagBinding binding = catalog.consumeFormatOpeningBinding(tag.rawToken());
              if (binding == null) {
                throw new ReinsertionIntegrityException(
                    "Target format tag cannot be reinserted from source inline topology: "
                        + tag.rawToken());
              }
              if (binding.semanticKey() == null || binding.semanticKey().isBlank()) {
                throw new ReinsertionIntegrityException(
                    "Target format tag is missing semantic binding metadata: " + tag.rawToken());
              }
              if (activeFormatsByKey.containsKey(binding.semanticKey())) {
                throw new ReinsertionIntegrityException(
                    "Target format tag reopens an already-active semantic: " + tag.rawToken());
              }
              ActiveValidationFormat state =
                  new ActiveValidationFormat(binding.semanticKey(), closingRawToken(tag));
              activeFormatsByKey.put(state.semanticKey(), state);
            }
            case CLOSING -> {
              String semanticKey = semanticKey(tag);
              if (semanticKey == null || semanticKey.isBlank()) {
                throw new ReinsertionIntegrityException(
                    "Closing target format tag is missing semantic payload: " + tag.rawToken());
              }
              ActiveValidationFormat activeState = activeFormatsByKey.get(semanticKey);
              if (activeState == null) {
                throw new ReinsertionIntegrityException(
                    "Closing target format tag has no matching opening tag: " + tag.rawToken());
              }
              if (!Objects.equals(activeState.expectedClosingRawToken(), tag.rawToken())) {
                throw new ReinsertionIntegrityException(
                    "Target format tags are not balanced at " + tag.rawToken());
              }
              activeFormatsByKey.remove(semanticKey);
            }
            case SELF_CLOSING ->
                throw new ReinsertionIntegrityException(
                    "Self-closing format tags are not supported: " + tag.rawToken());
          }
        }
      }
    }

    if (!activeFormatsByKey.isEmpty()) {
      throw new ReinsertionIntegrityException(
          "Opening target format tags remain unclosed: " + activeFormatsByKey.keySet());
    }
  }

  public static void assertResolvableTargetText(
      String targetText,
      TextFragment source,
      ISkeleton skeleton,
      List<SourceInlineTagBinding> sourceInlineTagBindings) {
    planReinsertion(targetText, source, skeleton, sourceInlineTagBindings);
  }

  public static TextContainer toTargetContainer(
      String targetText,
      TextFragment source,
      ISkeleton skeleton,
      List<SourceInlineTagBinding> sourceInlineTagBindings) {
    return planReinsertion(targetText, source, skeleton, sourceInlineTagBindings).targetContainer();
  }

  public static ReinsertionPlan planReinsertion(
      String targetText,
      TextFragment source,
      ISkeleton skeleton,
      List<SourceInlineTagBinding> sourceInlineTagBindings) {
    String safeTarget = targetText == null ? "" : targetText;
    rejectRawNewlines(safeTarget);

    ParsedTarget parsedTarget = parseTarget(safeTarget);
    if (!parsedTarget.hasRecognizedInlineTags()) {
      return new ReinsertionPlan(new TextContainer(safeTarget), null);
    }
    if (parsedTarget.hasFmtTags() && !isFmtReinsertionCapable(skeleton)) {
      throw new ReinsertionIntegrityException(
          "Target format tags require a reinsertion-capable source skeleton");
    }
    if (source == null || !source.hasCode()) {
      throw new ReinsertionIntegrityException("Target inline tags require source inline topology");
    }

    ReinsertionContext context =
        ReinsertionContext.create(source, skeleton, sourceInlineTagBindings);
    TextFragment fragment = new TextFragment();
    Map<String, DesiredFormatState> desiredFormatsByKey = new LinkedHashMap<>();
    EmittedFormatSpan emittedSpan = null;

    for (TargetPiece piece : parsedTarget.pieces()) {
      if (piece instanceof LiteralTargetPiece literal) {
        if (!literal.text().isEmpty()) {
          emittedSpan =
              emitFormatTransition(fragment, emittedSpan, desiredFormatsByKey.values(), context);
          fragment.append(literal.text());
        }
        continue;
      }

      InlineTagCodec.InlineTag tag = ((TagTargetPiece) piece).tag();
      switch (tag.kind()) {
        case PH -> {
          if (tag.shape() != InlineTagCodec.TagShape.SELF_CLOSING) {
            throw new ReinsertionIntegrityException(
                "Only self-closing placeholder tags are export-safe: " + tag.rawToken());
          }
          emittedSpan =
              emitFormatTransition(fragment, emittedSpan, desiredFormatsByKey.values(), context);
          SourceInlineTagBinding binding = context.consumeSelfClosingBinding(tag.rawToken());
          fragment.append(context.cloneSourceCode(binding.sourceCodeId()));
        }
        case FMT -> {
          switch (tag.shape()) {
            case OPENING -> {
              SourceInlineTagBinding binding = context.consumeFormatOpeningBinding(tag.rawToken());
              if (binding.semanticKey() == null || binding.semanticKey().isBlank()) {
                throw new ReinsertionIntegrityException(
                    "Target format tag is missing semantic binding metadata: " + tag.rawToken());
              }
              if (desiredFormatsByKey.containsKey(binding.semanticKey())) {
                throw new ReinsertionIntegrityException(
                    "Target format tag reopens an already-active semantic: " + tag.rawToken());
              }
              Object subsetDirectRunProperties =
                  context
                      .bridge()
                      .subsetDirectRunProperties(
                          context.codeObject(binding.sourceCodeId()),
                          binding.semanticKey(),
                          binding.semanticValue());
              if (context.bridge().isEmpty(subsetDirectRunProperties)) {
                throw new ReinsertionIntegrityException(
                    "Target format tag cannot be reinserted from source inline topology: "
                        + tag.rawToken());
              }
              DesiredFormatState state =
                  new DesiredFormatState(
                      binding.semanticKey(),
                      binding.semanticValue(),
                      tag.rawToken(),
                      closingRawToken(tag),
                      subsetDirectRunProperties,
                      context
                          .bridge()
                          .detectedRunFonts(context.codeObject(binding.sourceCodeId())));
              desiredFormatsByKey.put(binding.semanticKey(), state);
            }
            case CLOSING -> {
              String semanticKey = semanticKey(tag);
              if (semanticKey == null || semanticKey.isBlank()) {
                throw new ReinsertionIntegrityException(
                    "Closing target format tag is missing semantic payload: " + tag.rawToken());
              }
              DesiredFormatState activeState = desiredFormatsByKey.get(semanticKey);
              if (activeState == null) {
                throw new ReinsertionIntegrityException(
                    "Closing target format tag has no matching opening tag: " + tag.rawToken());
              }
              if (!Objects.equals(activeState.expectedClosingRawToken(), tag.rawToken())) {
                throw new ReinsertionIntegrityException(
                    "Target format tags are not balanced at " + tag.rawToken());
              }
              desiredFormatsByKey.remove(semanticKey);
            }
            case SELF_CLOSING ->
                throw new ReinsertionIntegrityException(
                    "Self-closing format tags are not supported: " + tag.rawToken());
          }
        }
        case CODE -> {
          if (tag.shape() != InlineTagCodec.TagShape.SELF_CLOSING) {
            throw new ReinsertionIntegrityException(
                "Only self-closing code tags are export-safe: " + tag.rawToken());
          }
          emittedSpan =
              emitFormatTransition(fragment, emittedSpan, desiredFormatsByKey.values(), context);
          SourceInlineTagBinding binding = context.consumeSelfClosingBinding(tag.rawToken());
          fragment.append(context.cloneSourceCode(binding.sourceCodeId()));
        }
      }
    }

    if (!desiredFormatsByKey.isEmpty()) {
      throw new ReinsertionIntegrityException(
          "Opening target format tags remain unclosed: " + desiredFormatsByKey.keySet());
    }
    emitFormatTransition(fragment, emittedSpan, List.of(), context);
    return new ReinsertionPlan(new TextContainer(fragment), context.reinsertionSkeleton());
  }

  private static void rejectRawNewlines(String targetText) {
    if (targetText == null) {
      return;
    }
    if (targetText.indexOf('\n') >= 0 || targetText.indexOf('\r') >= 0) {
      throw new ReinsertionIntegrityException(
          "Raw newline characters are not reinsertion-safe; use source line-break placeholder chips");
    }
  }

  static boolean isFmtReinsertionCapable(ISkeleton skeleton) {
    if (skeleton == null
        || BLOCK_SKELETON_CLASS == null
        || !BLOCK_SKELETON_CLASS.isInstance(skeleton)) {
      return false;
    }
    try {
      resolveOriginalSkeletonCodes(skeleton);
      resolveBlockSkeletonConstructor();
      invokeDeclaredNoArg(skeleton, "block");
      invokeDeclaredNoArg(skeleton, "baseRunPropertiesPairWithDetectedRunFonts");
      invokeDeclaredNoArg(skeleton, "leadingCodes");
      return true;
    } catch (ReinsertionIntegrityException | ReflectiveOperationException ex) {
      return false;
    }
  }

  private static ParsedTarget parseTarget(String targetText) {
    String safeTarget = targetText == null ? "" : targetText;
    List<TargetPiece> pieces = new ArrayList<>();
    int cursor = 0;
    int index = 0;
    boolean hasRecognizedInlineTags = false;
    boolean hasFmtTags = false;

    while (index < safeTarget.length()) {
      int nextTag = safeTarget.indexOf('<', index);
      if (nextTag < 0) {
        break;
      }
      Optional<InlineTagCodec.TagMatch> match = InlineTagCodec.parseTagAt(safeTarget, nextTag);
      if (match.isEmpty()) {
        index = nextTag + 1;
        continue;
      }

      if (nextTag > cursor) {
        pieces.add(new LiteralTargetPiece(safeTarget.substring(cursor, nextTag)));
      }
      pieces.add(new TagTargetPiece(match.get().tag()));
      hasRecognizedInlineTags = true;
      if (match.get().tag().kind() == InlineTagCodec.TagKind.FMT) {
        hasFmtTags = true;
      }
      cursor = match.get().endIndex();
      index = cursor;
    }

    if (cursor < safeTarget.length()) {
      pieces.add(new LiteralTargetPiece(safeTarget.substring(cursor)));
    }

    return new ParsedTarget(List.copyOf(pieces), hasRecognizedInlineTags, hasFmtTags);
  }

  private static void validateVisibleUsage(
      InlineTagCodec.InlineTag tag,
      Map<String, Integer> visibleCountByRawToken,
      Map<String, Integer> usedVisibleCountByRawToken) {
    int available = visibleCountByRawToken.getOrDefault(tag.rawToken(), 0);
    if (available <= 0) {
      throw new ReinsertionIntegrityException(
          "Target inline tag does not exist in the source inline topology: " + tag.rawToken());
    }
    int used = usedVisibleCountByRawToken.merge(tag.rawToken(), 1, Integer::sum);
    if (used > available) {
      throw new ReinsertionIntegrityException(
          "Target inline tag is used more times than the source allows: " + tag.rawToken());
    }
  }

  private static EmittedFormatSpan emitFormatTransition(
      TextFragment fragment,
      EmittedFormatSpan emittedSpan,
      Iterable<DesiredFormatState> desiredFormats,
      ReinsertionContext context) {
    List<DesiredFormatState> targetFormats = canonicalDesiredFormats(desiredFormats);
    if (sameSemanticState(emittedSpan, targetFormats)) {
      return emittedSpan;
    }

    if (emittedSpan != null) {
      fragment.append(
          TextFragment.TagType.CLOSING,
          "fmt",
          emittedSpan.expectedClosingRawToken(),
          emittedSpan.codeId());
    }

    if (targetFormats.isEmpty()) {
      return null;
    }

    Object combinedRunProperties = recomputeCombinedRunProperties(targetFormats, context.bridge());
    Object detectedRunFonts =
        recomputeDetectedRunFonts(targetFormats, context.bridge(), combinedRunProperties);
    String rawOpeningToken = syntheticSpanRawToken(InlineTagCodec.TagShape.OPENING, targetFormats);
    String expectedClosingRawToken =
        syntheticSpanRawToken(InlineTagCodec.TagShape.CLOSING, targetFormats);
    int syntheticCodeId =
        context.registerSyntheticCode(
            context
                .bridge()
                .newRunPropertiesPair(
                    combinedRunProperties, combinedRunProperties, detectedRunFonts));
    fragment.append(TextFragment.TagType.OPENING, "fmt", rawOpeningToken, syntheticCodeId);
    return new EmittedFormatSpan(
        semanticState(targetFormats), expectedClosingRawToken, syntheticCodeId);
  }

  private static boolean sameSemanticState(
      EmittedFormatSpan emittedSpan, List<DesiredFormatState> targetFormats) {
    return emittedSpan != null && emittedSpan.semantics().equals(semanticState(targetFormats));
  }

  private static List<SemanticState> semanticState(List<DesiredFormatState> targetFormats) {
    List<SemanticState> state = new ArrayList<>(targetFormats.size());
    for (DesiredFormatState targetFormat : targetFormats) {
      state.add(new SemanticState(targetFormat.semanticKey(), targetFormat.semanticValue()));
    }
    return List.copyOf(state);
  }

  private static String syntheticSpanRawToken(
      InlineTagCodec.TagShape shape, List<DesiredFormatState> targetFormats) {
    List<InlineTagCodec.PayloadField> fields = new ArrayList<>(targetFormats.size());
    for (DesiredFormatState targetFormat : targetFormats) {
      String value = targetFormat.semanticValue();
      fields.add(
          value == null || value.isBlank()
              ? InlineTagCodec.flag(targetFormat.semanticKey())
              : InlineTagCodec.field(targetFormat.semanticKey(), value));
    }
    return InlineTagCodec.serializeTag(InlineTagCodec.TagKind.FMT, shape, fields);
  }

  private static List<DesiredFormatState> canonicalDesiredFormats(
      Iterable<DesiredFormatState> desiredFormats) {
    List<DesiredFormatState> ordered = new ArrayList<>();
    for (DesiredFormatState desiredFormat : desiredFormats) {
      ordered.add(desiredFormat);
    }
    ordered.sort(
        Comparator.comparingInt((DesiredFormatState state) -> semanticPriority(state.semanticKey()))
            .thenComparing(DesiredFormatState::semanticKey));
    return ordered;
  }

  private static int semanticPriority(String key) {
    if ("size".equals(key)) {
      return 0;
    }
    if ("sizeCs".equals(key)) {
      return 1;
    }
    return 10;
  }

  private static Object recomputeCombinedRunProperties(
      List<DesiredFormatState> desiredFormats, OpenXmlRunPropertyBridge bridge) {
    if (desiredFormats.isEmpty()) {
      return null;
    }
    Iterator<DesiredFormatState> iterator = desiredFormats.iterator();
    DesiredFormatState first = iterator.next();
    Object combined = bridge.emptyLike(first.subsetDirectRunProperties());
    combined = bridge.merge(combined, first.subsetDirectRunProperties());
    while (iterator.hasNext()) {
      combined = bridge.merge(combined, iterator.next().subsetDirectRunProperties());
    }
    return combined;
  }

  private static Object recomputeDetectedRunFonts(
      List<DesiredFormatState> desiredFormats,
      OpenXmlRunPropertyBridge bridge,
      Object combinedRunProperties) {
    List<Object> detectedRunFonts = new ArrayList<>();
    for (DesiredFormatState desiredFormat : desiredFormats) {
      if (desiredFormat.detectedRunFonts() != null) {
        detectedRunFonts.add(desiredFormat.detectedRunFonts());
      }
    }
    return bridge.mergeDetectedRunFonts(detectedRunFonts, combinedRunProperties);
  }

  private static String semanticKey(InlineTagCodec.InlineTag tag) {
    return tag.visibleFields().stream()
        .findFirst()
        .map(InlineTagCodec.PayloadField::key)
        .orElse(null);
  }

  private static String closingRawToken(InlineTagCodec.InlineTag tag) {
    return InlineTagCodec.serializeTag(
        tag.kind(), InlineTagCodec.TagShape.CLOSING, tag.visibleFields());
  }

  private record ParsedTarget(
      List<TargetPiece> pieces, boolean hasRecognizedInlineTags, boolean hasFmtTags) {}

  private sealed interface TargetPiece permits LiteralTargetPiece, TagTargetPiece {}

  private record LiteralTargetPiece(String text) implements TargetPiece {}

  private record TagTargetPiece(InlineTagCodec.InlineTag tag) implements TargetPiece {}

  private record ActiveValidationFormat(String semanticKey, String expectedClosingRawToken) {}

  private record DesiredFormatState(
      String semanticKey,
      String semanticValue,
      String rawOpeningToken,
      String expectedClosingRawToken,
      Object subsetDirectRunProperties,
      Object detectedRunFonts) {}

  private record EmittedFormatSpan(
      List<SemanticState> semantics, String expectedClosingRawToken, int codeId) {}

  private record SemanticState(String semanticKey, String semanticValue) {}

  private record BindingQueues(
      Map<String, Deque<SourceInlineTagBinding>> formatBindingsByRawOpeningToken,
      Map<String, Deque<SourceInlineTagBinding>> selfClosingBindingsByRawToken) {

    private static BindingQueues create(List<SourceInlineTagBinding> sourceInlineTagBindings) {
      Map<String, Deque<SourceInlineTagBinding>> formatBindingsByRawOpeningToken =
          new LinkedHashMap<>();
      Map<String, Deque<SourceInlineTagBinding>> selfClosingBindingsByRawToken =
          new LinkedHashMap<>();
      for (SourceInlineTagBinding binding :
          sourceInlineTagBindings == null
              ? List.<SourceInlineTagBinding>of()
              : sourceInlineTagBindings) {
        if (binding == null || binding.rawToken() == null || binding.rawToken().isBlank()) {
          continue;
        }
        if (binding.shape() == SourceInlineTagBinding.Shape.OPENING
            && binding.kind() == SourceInlineTagBinding.Kind.FMT) {
          formatBindingsByRawOpeningToken
              .computeIfAbsent(binding.rawToken(), ignored -> new ArrayDeque<>())
              .addLast(binding);
          continue;
        }
        if (binding.shape() == SourceInlineTagBinding.Shape.SELF_CLOSING) {
          selfClosingBindingsByRawToken
              .computeIfAbsent(binding.rawToken(), ignored -> new ArrayDeque<>())
              .addLast(binding);
        }
      }
      return new BindingQueues(formatBindingsByRawOpeningToken, selfClosingBindingsByRawToken);
    }
  }

  private record ValidationCatalog(
      Map<String, Integer> visibleCountByRawToken,
      Map<String, Deque<SourceInlineTagBinding>> formatBindingsByRawOpeningToken,
      Map<String, Deque<SourceInlineTagBinding>> selfClosingBindingsByRawToken) {

    private static ValidationCatalog create(
        String sourceText, List<SourceInlineTagBinding> sourceInlineTagBindings) {
      Map<String, Integer> visibleCountByRawToken = new LinkedHashMap<>();
      for (TargetPiece piece : parseTarget(sourceText).pieces()) {
        if (piece instanceof TagTargetPiece tagPiece) {
          visibleCountByRawToken.merge(tagPiece.tag().rawToken(), 1, Integer::sum);
        }
      }
      BindingQueues bindingQueues = BindingQueues.create(sourceInlineTagBindings);
      return new ValidationCatalog(
          visibleCountByRawToken,
          bindingQueues.formatBindingsByRawOpeningToken(),
          bindingQueues.selfClosingBindingsByRawToken());
    }

    private SourceInlineTagBinding consumeFormatOpeningBinding(String rawToken) {
      Deque<SourceInlineTagBinding> bindings = formatBindingsByRawOpeningToken.get(rawToken);
      return bindings == null || bindings.isEmpty() ? null : bindings.removeFirst();
    }

    private SourceInlineTagBinding consumeSelfClosingBinding(String rawToken) {
      Deque<SourceInlineTagBinding> bindings = selfClosingBindingsByRawToken.get(rawToken);
      return bindings == null || bindings.isEmpty() ? null : bindings.removeFirst();
    }
  }

  private record ClonedBlockSkeleton(ISkeleton skeleton, Map<Integer, Object> codes) {}

  private static final class ReinsertionContext {
    private final Map<Integer, Code> sourceCodesById;
    private final Map<Integer, Object> sourceSkeletonCodes;
    private final Map<String, Deque<SourceInlineTagBinding>> formatBindingsByRawOpeningToken;
    private final Map<String, Deque<SourceInlineTagBinding>> selfClosingBindingsByRawToken;
    private final OpenXmlRunPropertyBridge bridge;
    private final AtomicInteger nextSyntheticCodeId;
    private final ISkeleton originalSkeleton;
    private ClonedBlockSkeleton reinsertionSkeleton;

    private static ReinsertionContext create(
        TextFragment source,
        ISkeleton skeleton,
        List<SourceInlineTagBinding> sourceInlineTagBindings) {
      Map<Integer, Code> sourceCodesById = new LinkedHashMap<>();
      int maxCodeId = -1;
      for (Code code : source.getCodes()) {
        sourceCodesById.putIfAbsent(code.getId(), code);
        maxCodeId = Math.max(maxCodeId, code.getId());
      }

      Map<Integer, Object> sourceSkeletonCodes = resolveOriginalSkeletonCodes(skeleton);
      if (!sourceSkeletonCodes.isEmpty()) {
        for (Integer codeId : sourceSkeletonCodes.keySet()) {
          if (codeId != null) {
            maxCodeId = Math.max(maxCodeId, codeId);
          }
        }
      }

      BindingQueues bindingQueues = BindingQueues.create(sourceInlineTagBindings);
      return new ReinsertionContext(
          sourceCodesById,
          sourceSkeletonCodes,
          bindingQueues.formatBindingsByRawOpeningToken(),
          bindingQueues.selfClosingBindingsByRawToken(),
          new OpenXmlRunPropertyBridge(),
          new AtomicInteger(maxCodeId + 1),
          skeleton);
    }

    private ReinsertionContext(
        Map<Integer, Code> sourceCodesById,
        Map<Integer, Object> sourceSkeletonCodes,
        Map<String, Deque<SourceInlineTagBinding>> formatBindingsByRawOpeningToken,
        Map<String, Deque<SourceInlineTagBinding>> selfClosingBindingsByRawToken,
        OpenXmlRunPropertyBridge bridge,
        AtomicInteger nextSyntheticCodeId,
        ISkeleton originalSkeleton) {
      this.sourceCodesById = sourceCodesById;
      this.sourceSkeletonCodes = sourceSkeletonCodes;
      this.formatBindingsByRawOpeningToken = formatBindingsByRawOpeningToken;
      this.selfClosingBindingsByRawToken = selfClosingBindingsByRawToken;
      this.bridge = bridge;
      this.nextSyntheticCodeId = nextSyntheticCodeId;
      this.originalSkeleton = originalSkeleton;
      this.reinsertionSkeleton = null;
    }

    private SourceInlineTagBinding consumeFormatOpeningBinding(String rawToken) {
      Deque<SourceInlineTagBinding> bindings = formatBindingsByRawOpeningToken.get(rawToken);
      if (bindings == null || bindings.isEmpty()) {
        throw new ReinsertionIntegrityException(
            "Target format tag does not exist in the source inline topology: " + rawToken);
      }
      return bindings.removeFirst();
    }

    private SourceInlineTagBinding consumeSelfClosingBinding(String rawToken) {
      Deque<SourceInlineTagBinding> bindings = selfClosingBindingsByRawToken.get(rawToken);
      if (bindings == null || bindings.isEmpty()) {
        throw new ReinsertionIntegrityException(
            "Target inline tag does not exist in the source inline topology: " + rawToken);
      }
      return bindings.removeFirst();
    }

    private Code cloneSourceCode(int codeId) {
      Code sourceCode = sourceCodesById.get(codeId);
      if (sourceCode == null) {
        throw new ReinsertionIntegrityException(
            "Source inline code _id=" + codeId + " is missing during export reinsertion");
      }
      return sourceCode.clone();
    }

    private Object codeObject(int codeId) {
      Object codeObject = sourceSkeletonCodes.get(codeId);
      if (codeObject == null) {
        throw new ReinsertionIntegrityException(
            "Source inline code _id=" + codeId + " is missing from the export skeleton");
      }
      return codeObject;
    }

    private int registerSyntheticCode(Object codeObject) {
      int assigned = nextSyntheticCodeId.getAndIncrement();
      ensureWritableReinsertionSkeleton().codes().put(assigned, codeObject);
      return assigned;
    }

    private OpenXmlRunPropertyBridge bridge() {
      return bridge;
    }

    private ISkeleton reinsertionSkeleton() {
      return reinsertionSkeleton == null ? null : reinsertionSkeleton.skeleton();
    }

    private ClonedBlockSkeleton ensureWritableReinsertionSkeleton() {
      if (reinsertionSkeleton != null) {
        return reinsertionSkeleton;
      }
      reinsertionSkeleton =
          cloneBlockSkeletonWithCopiedCodes(originalSkeleton, sourceSkeletonCodes);
      return reinsertionSkeleton;
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<Integer, Object> resolveOriginalSkeletonCodes(ISkeleton skeleton) {
    if (skeleton == null) {
      return new LinkedHashMap<>();
    }
    if (BLOCK_SKELETON_CLASS == null || !BLOCK_SKELETON_CLASS.isInstance(skeleton)) {
      return new LinkedHashMap<>();
    }
    try {
      Method method = skeleton.getClass().getDeclaredMethod("codes");
      method.setAccessible(true);
      Object raw = method.invoke(skeleton);
      if (raw instanceof Map<?, ?> codeMap) {
        for (Map.Entry<?, ?> entry : codeMap.entrySet()) {
          if (!(entry.getKey() instanceof Integer)) {
            throw new ReinsertionIntegrityException(
                "OpenXML skeleton codes map uses non-integer ids");
          }
        }
        return new LinkedHashMap<>((Map<Integer, Object>) codeMap);
      }
    } catch (ReflectiveOperationException ex) {
      throw new ReinsertionIntegrityException("Failed to access OpenXML skeleton codes", ex);
    }
    throw new ReinsertionIntegrityException("OpenXML skeleton did not expose a usable codes map");
  }

  private static ClonedBlockSkeleton cloneBlockSkeletonWithCopiedCodes(
      ISkeleton skeleton, Map<Integer, Object> sourceSkeletonCodes) {
    if (skeleton == null
        || BLOCK_SKELETON_CLASS == null
        || !BLOCK_SKELETON_CLASS.isInstance(skeleton)) {
      throw new ReinsertionIntegrityException("OpenXML block skeleton cloning is unavailable");
    }
    try {
      Constructor<?> constructor = resolveBlockSkeletonConstructor();
      Object block = invokeDeclaredNoArg(skeleton, "block");
      Object baseRunPropertiesPair =
          invokeDeclaredNoArg(skeleton, "baseRunPropertiesPairWithDetectedRunFonts");
      Object leadingCodes = invokeDeclaredNoArg(skeleton, "leadingCodes");
      Map<Integer, Object> copiedCodes = new LinkedHashMap<>(sourceSkeletonCodes);
      ISkeleton clonedSkeleton =
          (ISkeleton)
              constructor.newInstance(block, baseRunPropertiesPair, leadingCodes, copiedCodes);
      clonedSkeleton.setParent(skeleton.getParent());
      return new ClonedBlockSkeleton(clonedSkeleton, copiedCodes);
    } catch (ReflectiveOperationException ex) {
      throw new ReinsertionIntegrityException("Failed to clone OpenXML block skeleton", ex);
    }
  }

  private static Constructor<?> resolveBlockSkeletonConstructor() {
    if (BLOCK_SKELETON_CLASS == null) {
      throw new ReinsertionIntegrityException("OpenXML block skeleton cloning is unavailable");
    }
    for (Constructor<?> constructor : BLOCK_SKELETON_CLASS.getDeclaredConstructors()) {
      if (constructor.getParameterCount() == 4) {
        constructor.setAccessible(true);
        return constructor;
      }
    }
    throw new ReinsertionIntegrityException("OpenXML block skeleton constructor is unavailable");
  }

  private static Object invokeDeclaredNoArg(Object target, String methodName)
      throws ReflectiveOperationException {
    Method method = target.getClass().getDeclaredMethod(methodName);
    method.setAccessible(true);
    return method.invoke(target);
  }

  private static final class OpenXmlRunPropertyBridge {

    private final Map<String, Method> noArgMethodCache = new ConcurrentHashMap<>();
    private final Map<String, Method> oneArgMethodCache = new ConcurrentHashMap<>();

    private Object subsetDirectRunProperties(
        Object runPropertiesPair, String semanticKey, String semanticValue) {
      try {
        Object directRunProperties = invokeNoArg(runPropertiesPair, "direct");
        return invokeSingleArg(
            directRunProperties,
            "filteredBy",
            (Predicate<Object>)
                property ->
                    propertyMatchesSemantic(
                        directRunProperties, property, semanticKey, semanticValue));
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to filter source run properties", ex);
      }
    }

    private boolean isEmpty(Object runProperties) {
      try {
        Object rawProperties = invokeNoArg(runProperties, "properties");
        return !(rawProperties instanceof List<?> properties) || properties.isEmpty();
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to inspect synthetic run properties", ex);
      }
    }

    private Object emptyLike(Object runPropertiesPairOrRunProperties) {
      try {
        Object runProperties =
            RUN_PROPERTIES_PAIR_CLASS != null
                    && RUN_PROPERTIES_PAIR_CLASS.isInstance(runPropertiesPairOrRunProperties)
                ? invokeNoArg(runPropertiesPairOrRunProperties, "direct")
                : runPropertiesPairOrRunProperties;
        return invokeSingleArg(runProperties, "filteredBy", (Predicate<Object>) property -> false);
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException(
            "Failed to create empty synthetic run properties", ex);
      }
    }

    private Object merge(Object left, Object right) {
      try {
        return invokeSingleArg(left, "mergedWith", right);
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to merge synthetic run properties", ex);
      }
    }

    private Object detectedRunFonts(Object runPropertiesPair) {
      try {
        return invokeNoArg(runPropertiesPair, "detectedRunFonts");
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to access source detected run fonts", ex);
      }
    }

    private Object mergeDetectedRunFonts(
        List<Object> detectedRunFonts, Object combinedRunProperties) {
      if (detectedRunFonts.isEmpty()) {
        return defaultDetectedRunFonts(combinedRunProperties);
      }
      try {
        Object merged = detectedRunFonts.getFirst();
        for (int i = 1; i < detectedRunFonts.size(); i++) {
          merged = invokeSingleArg(merged, "merge", detectedRunFonts.get(i));
        }
        return merged;
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to merge detected run fonts", ex);
      }
    }

    private Object defaultDetectedRunFonts(Object combinedRunProperties) {
      try {
        Object fontsRunProperty = invokeNoArg(combinedRunProperties, "fontsRunProperty");
        return invokeNoArg(fontsRunProperty, "getRunFonts");
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException("Failed to derive detected run fonts", ex);
      }
    }

    private Object newRunPropertiesPair(
        Object directRunProperties, Object combinedRunProperties, Object detectedRunFonts) {
      if (RUN_PROPERTIES_PAIR_CLASS == null
          || RUN_PROPERTIES_CLASS == null
          || RUN_FONTS_CLASS == null) {
        throw new ReinsertionIntegrityException(
            "OpenXML run-properties reinsertion support is unavailable");
      }
      try {
        Constructor<?> constructor =
            RUN_PROPERTIES_PAIR_CLASS.getDeclaredConstructor(
                RUN_PROPERTIES_CLASS, RUN_PROPERTIES_CLASS, RUN_FONTS_CLASS);
        constructor.setAccessible(true);
        return constructor.newInstance(
            directRunProperties, combinedRunProperties, detectedRunFonts);
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException(
            "Failed to construct synthetic OpenXML run-properties pair", ex);
      }
    }

    private boolean propertyMatchesSemantic(
        Object directRunProperties, Object property, String semanticKey, String semanticValue) {
      try {
        Object singlePropertyRunProperties =
            invokeSingleArg(
                directRunProperties,
                "filteredBy",
                (Predicate<Object>) candidate -> candidate == property);
        String descriptor =
            semanticDescriptor(singlePropertyRunProperties, singlePropertyRunProperties);
        return InlineTagCodec.parsePayloadFields(descriptor).stream()
            .filter(field -> !field.metadata())
            .anyMatch(
                field ->
                    semanticEquals(field.key(), semanticKey)
                        && semanticEquals(field.value(), semanticValue));
      } catch (ReflectiveOperationException ex) {
        throw new ReinsertionIntegrityException(
            "Failed to match source property to semantic tag", ex);
      }
    }

    private boolean semanticEquals(String left, String right) {
      String normalizedLeft = left == null || left.isBlank() ? null : left.trim();
      String normalizedRight = right == null || right.isBlank() ? null : right.trim();
      return Objects.equals(normalizedLeft, normalizedRight);
    }

    private String semanticDescriptor(Object combinedRunProperties, Object directRunProperties)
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

      List<SemanticEntry> entries = new ArrayList<>();
      for (Map.Entry<String, String> attr : attrs.entrySet()) {
        String attrValue = asTrimmedString(attr.getValue());
        if (attrValue == null || attrValue.isBlank()) {
          continue;
        }
        String normalizedValue = normalizeFlagValue(attrValue);
        String normalizedKey = normalizeSemanticKey(rawKey + "." + attr.getKey(), normalizedValue);
        normalizedValue = normalizeSemanticValue(normalizedKey, normalizedValue);
        if (isSuppressedSemantic(normalizedKey, normalizedValue)) {
          continue;
        }
        entries.add(new SemanticEntry(normalizedKey, normalizedValue));
      }
      return entries;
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
      labels.sort(
          Comparator.comparingInt(
                  (InlineTagCodec.PayloadField field) -> "size".equals(field.key()) ? 0 : 10)
              .thenComparing(InlineTagCodec.PayloadField::key));
      return InlineTagCodec.serializePayload(labels);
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
      return "color".equals(key) && isDefaultBlack(value);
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

    private String halfPointToPt(String raw) {
      if (raw == null || raw.isBlank()) {
        return raw;
      }
      try {
        java.math.BigDecimal halfPoints = new java.math.BigDecimal(raw.trim());
        java.math.BigDecimal points = halfPoints.divide(new java.math.BigDecimal("2"));
        return points.stripTrailingZeros().toPlainString() + "pt";
      } catch (NumberFormatException ex) {
        return raw;
      }
    }

    private String asTrimmedString(Object value) {
      if (value == null) {
        return null;
      }
      String text = value.toString().trim();
      return text.isEmpty() ? null : text;
    }

    private Object invokeNoArg(Object target, String methodName)
        throws ReflectiveOperationException {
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
  }

  private record SemanticEntry(String key, String value) {}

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
}
