package com.catnib.poc.common;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Condition that matches when the "desktop" profile is active.
 * <p>
 * Use with {@code @Conditional(DesktopCondition.class)} instead of
 * {@code @Profile("desktop")} to reference {@link ProfileNames#DESKTOP}
 * programmatically.
 */
public class DesktopCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return context.getEnvironment().matchesProfiles(ProfileNames.DESKTOP);
    }
}
