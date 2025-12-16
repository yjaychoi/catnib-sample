package com.catnib.poc.tm.api.rest.tu;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Composed annotation for translation unit REST controllers. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@RestController
@Tag(name = "Translation Units", description = "Operations for translation units within a TM")
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
public @interface TranslationUnitRestController {}
