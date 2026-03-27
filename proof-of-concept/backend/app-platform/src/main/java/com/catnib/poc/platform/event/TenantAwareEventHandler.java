package com.catnib.poc.platform.event;

import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * Wraps event handlers to execute with tenant context.
 *
 * <p>Use {@link #wrapWithSystemUser} for handlers that access tenant-owned database tables. The
 * handler executes with the event's tenant and SYSTEM_USER for auditing.
 */
@Component
public class TenantAwareEventHandler {

  private final PrincipalContext principalContext;

  public TenantAwareEventHandler(PrincipalContext principalContext) {
    this.principalContext = principalContext;
  }

  /**
   * Wraps handler to execute with tenant context and SYSTEM_USER. Use for handlers that may read or
   * write tenant data.
   *
   * @param handler the event handler
   * @param tenantIdExtractor function to extract tenant_id from event (e.g., Event::getTenantId)
   * @return wrapped consumer that sets context before execution
   */
  public <E> Consumer<E> wrapWithSystemUser(
      Consumer<E> handler, Function<E, String> tenantIdExtractor) {
    return event -> {
      UUID tenantId = extractTenantId(event, tenantIdExtractor);
      principalContext.withSystemUserForTenant(tenantId, () -> handler.accept(event));
    };
  }

  private <E> UUID extractTenantId(E event, Function<E, String> extractor) {
    String tenantIdStr = extractor.apply(event);
    if (tenantIdStr == null || tenantIdStr.isBlank()) {
      throw new IllegalStateException(
          "Event "
              + event.getClass().getSimpleName()
              + " missing tenant_id. All events that trigger tenant data access must include tenant_id.");
    }
    return UUID.fromString(tenantIdStr);
  }
}
