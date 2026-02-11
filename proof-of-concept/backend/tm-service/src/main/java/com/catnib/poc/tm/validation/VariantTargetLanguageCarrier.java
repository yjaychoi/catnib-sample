package com.catnib.poc.tm.validation;

/** Marker contract for DTOs that expose a variant target-language token. */
public interface VariantTargetLanguageCarrier {

  /** Returns the target language token. */
  String targetLang();
}
