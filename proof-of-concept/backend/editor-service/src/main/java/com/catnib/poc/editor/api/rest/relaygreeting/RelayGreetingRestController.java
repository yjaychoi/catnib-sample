package com.catnib.poc.editor.api.rest.relaygreeting;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Composed annotation for Relay Greeting REST controllers.
 *
 * <p>Combines {@link RestController}, {@link RequestMapping}, and OpenAPI {@link Tag} to reduce
 * boilerplate across relay greeting controllers.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping(path = "/api/grpc", version = "1.0+")
@Tag(name = "gRPC Probe", description = "Endpoints for testing gRPC connectivity to TM service")
public @interface RelayGreetingRestController {}
