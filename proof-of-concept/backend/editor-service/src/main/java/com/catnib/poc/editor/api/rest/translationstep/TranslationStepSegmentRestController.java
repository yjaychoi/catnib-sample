package com.catnib.poc.editor.api.rest.translationstep;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping(
    path =
        "/api/projects/{projectId}/documents/{documentId}/translation-steps/{stepId}/segmentations/{segmentationId}/segments",
    version = "1.0+")
@Tag(
    name = "Translation Step Source Segments",
    description = "Step-owned segmentation mutation endpoints for translation-step source lanes")
public @interface TranslationStepSegmentRestController {}
