package com.catnib.poc.platform.event;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks EventBus handlers that touch tenant-scoped data and must run with tenant context.
 *
 * <p>Handlers annotated with this must be registered via {@link TenantAwareEventHandler}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface TenantScopedEventHandler {}
