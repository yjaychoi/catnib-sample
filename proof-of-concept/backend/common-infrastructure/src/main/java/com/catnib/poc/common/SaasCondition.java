package com.catnib.poc.common;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Condition that matches when the "saas" profile is active.
 * <p>
 * Use with {@code @Conditional(SaasCondition.class)} instead of
 * {@code @Profile("saas")} to reference {@link ProfileNames#SAAS}
 * programmatically.
 */
public class SaasCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return context.getEnvironment().matchesProfiles(ProfileNames.SAAS);
    }
}
