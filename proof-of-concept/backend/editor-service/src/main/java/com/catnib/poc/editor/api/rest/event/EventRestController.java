package com.catnib.poc.editor.api.rest.event;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Composed annotation for Event REST controllers.
 *
 * <p>Combines {@link RestController}, {@link RequestMapping}, and OpenAPI {@link Tag} to reduce
 * boilerplate across event-related controllers.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping(path = "/api/events", version = "1.0+")
@Tag(name = "Events", description = "Event bus operations for testing and monitoring")
public @interface EventRestController {}
