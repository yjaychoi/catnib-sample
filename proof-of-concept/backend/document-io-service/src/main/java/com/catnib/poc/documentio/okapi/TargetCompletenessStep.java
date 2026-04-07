package com.catnib.poc.documentio.okapi;

import net.sf.okapi.common.Event;
import net.sf.okapi.common.pipeline.BasePipelineStep;
import net.sf.okapi.common.resource.ITextUnit;

public class TargetCompletenessStep extends BasePipelineStep {

  @Override
  public String getName() {
    return "TargetCompletenessStep";
  }

  @Override
  public String getDescription() {
    return "Fails export when any required target text unit remains unset.";
  }

  @Override
  protected Event handleTextUnit(Event event) {
    ITextUnit tu = event.getTextUnit();
    if (tu.isTranslatable() && !tu.hasTarget(getTargetLocale())) {
      throw new ReinsertionIntegrityException("Missing target for text unit: " + tu.getId());
    }
    return event;
  }
}
