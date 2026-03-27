package com.catnib.poc.platform.authz;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** SpEL-exposed API scope gate for method-security annotations. */
@Component("apiScopeGate")
public class ApiScopeGate {

  public boolean hasReadScope(@Nullable Authentication authentication) {
    return ApiScopePolicy.hasReadScope(authentication);
  }

  public boolean hasWriteScope(@Nullable Authentication authentication) {
    return ApiScopePolicy.hasWriteScope(authentication);
  }

  public boolean hasAdminScope(@Nullable Authentication authentication) {
    return ApiScopePolicy.hasAdminScope(authentication);
  }
}
