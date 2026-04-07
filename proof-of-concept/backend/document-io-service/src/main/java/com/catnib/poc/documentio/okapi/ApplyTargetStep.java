package com.catnib.poc.documentio.okapi;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import net.sf.okapi.common.Event;
import net.sf.okapi.common.ISkeleton;
import net.sf.okapi.common.pipeline.BasePipelineStep;
import net.sf.okapi.common.resource.Code;
import net.sf.okapi.common.resource.DocumentPart;
import net.sf.okapi.common.resource.ITextUnit;
import net.sf.okapi.common.resource.StartSubDocument;
import net.sf.okapi.common.resource.TextFragment;

public class ApplyTargetStep extends BasePipelineStep {

  public record ReinsertionBinding(
      String targetText,
      String expectedTuSourceFingerprint,
      java.util.List<SourceInlineTagBinding> sourceInlineTagBindings) {}

  private final Map<String, ReinsertionBinding> reinsertionBindingsByAnchorKey;
  private final Set<String> appliedAnchorKeys;
  private final Map<String, String> resourceTypesById = new ConcurrentHashMap<>();
  private String currentSubdocument = "__root__";

  public ApplyTargetStep(
      Map<String, ReinsertionBinding> reinsertionBindingsByAnchorKey,
      Set<String> appliedAnchorKeys) {
    this.reinsertionBindingsByAnchorKey = reinsertionBindingsByAnchorKey;
    this.appliedAnchorKeys = appliedAnchorKeys;
  }

  @Override
  public String getName() {
    return "ApplyTargetStep";
  }

  @Override
  public String getDescription() {
    return "Applies materialized target text to matched text units before writer execution.";
  }

  @Override
  protected Event handleStartSubDocument(Event event) {
    StartSubDocument subDocument = (StartSubDocument) event.getResource();
    String name = subDocument.getName();
    if (name == null || name.isBlank()) {
      name = subDocument.getId();
    }
    currentSubdocument = (name == null || name.isBlank()) ? "__subdoc__" : name;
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

    TextFragment source = tu.getSource().getUnSegmentedContentCopy();
    String key =
        AnchorKeys.from(
            currentSubdocument,
            tu.getId(),
            tu.getParentId(),
            resolveParentResourceType(tu.getParentId()),
            tu.isReferent());

    ReinsertionBinding binding = reinsertionBindingsByAnchorKey.get(key);
    if (binding == null) {
      throw new ReinsertionIntegrityException(
          "Missing reinsertion binding for translatable TU anchorKey="
              + key
              + ", tuId="
              + tu.getId());
    }

    String runtimeFingerprint = fingerprint(source);
    if (!runtimeFingerprint.equals(binding.expectedTuSourceFingerprint())) {
      throw new ReinsertionIntegrityException(
          "TU source fingerprint mismatch for anchorKey="
              + key
              + ", tuId="
              + tu.getId()
              + ", expected="
              + binding.expectedTuSourceFingerprint()
              + ", actual="
              + runtimeFingerprint);
    }

    ISkeleton skeleton = tu.getSkeleton();
    TargetInlineReinsertionCodec.ReinsertionPlan reinsertionPlan =
        TargetInlineReinsertionCodec.planReinsertion(
            binding.targetText(), source, skeleton, binding.sourceInlineTagBindings());
    if (reinsertionPlan.reinsertionSkeleton() != null) {
      tu.setSkeleton(reinsertionPlan.reinsertionSkeleton());
    }
    tu.setTarget(getTargetLocale(), reinsertionPlan.targetContainer());
    appliedAnchorKeys.add(key);
    return event;
  }

  private String resolveParentResourceType(String parentId) {
    if (parentId == null || parentId.isBlank()) {
      return null;
    }
    return resourceTypesById.getOrDefault(parentId, AnchorKeys.PARENT_RESOURCE_TYPE_UNKNOWN);
  }

  private String fingerprint(TextFragment fragment) {
    String coded = fragment.getCodedText();
    String codeTopology =
        fragment.getCodes().stream().map(this::codeSignature).collect(Collectors.joining("|"));
    return Hashing.sha256(coded + "\n" + codeTopology);
  }

  private String codeSignature(Code code) {
    return code.getTagType() + ":" + code.getId() + ":" + code.getData();
  }
}
