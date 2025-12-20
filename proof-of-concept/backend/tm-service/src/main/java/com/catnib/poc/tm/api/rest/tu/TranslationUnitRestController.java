package com.catnib.poc.tm.api.rest.tu;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Composed annotation for Translation Unit REST controllers.
 *
 * <p>Combines {@link RestController}, {@link RequestMapping}, and OpenAPI {@link Tag} to reduce
 * boilerplate across translation unit-related controllers.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping(path = "/api/translation-memories/{tmId}/translation-units", version = "1.0+")
@Tag(name = "Translation Units", description = "Operations for translation units within a TM")
public @interface TranslationUnitRestController {}
