package com.catnib.poc.documentio.okapi;

import java.util.List;
import java.util.Map;

public record CapturedTextUnit(
    String subdocumentName,
    String groupPath,
    String tuId,
    String parentId,
    String parentResourceType,
    boolean referent,
    int referenceCount,
    int ordinalInSubdocument,
    String sourcePlainText,
    String sourceCodedText,
    String sourceFingerprint,
    boolean fmtReinsertionCapable,
    Map<String, String> properties,
    List<SourceInlineTagBinding> sourceInlineTagBindings) {}
