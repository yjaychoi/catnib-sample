package com.catnib.poc.common.jpa;

import com.catnib.poc.common.UserIds;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.AuditorAware;
import org.springframework.stereotype.Component;

/**
 * Temporary AuditorAware implementation that returns a default user ID.
 *
 * <p>TODO: Replace with real implementation using Spring Security's SecurityContextHolder once
 * authentication is integrated.
 */
@Component("auditorAware")
public class MockAuditorAware implements AuditorAware<UUID> {

  @Override
  public Optional<UUID> getCurrentAuditor() {
    return Optional.of(UserIds.DEFAULT_USER);
  }
}
