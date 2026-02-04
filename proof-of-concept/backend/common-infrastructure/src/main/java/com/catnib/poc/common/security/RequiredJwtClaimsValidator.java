package com.catnib.poc.common.security;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;

/**
 * Validates that required JWT claims are present and correctly formatted.
 *
 * <p>Required claims:
 *
 * <ul>
 *   <li>{@link JwtClaims#TENANT_ID} (UUID)
 *   <li>{@link JwtClaims#USER_ID} (UUID)
 * </ul>
 */
public final class RequiredJwtClaimsValidator implements OAuth2TokenValidator<Jwt> {

  @Override
  public OAuth2TokenValidatorResult validate(Jwt token) {
    List<String> missingClaims = new ArrayList<>();

    String tenantId = token.getClaimAsString(JwtClaims.TENANT_ID);
    String userId = token.getClaimAsString(JwtClaims.USER_ID);

    if (!StringUtils.hasText(tenantId)) {
      missingClaims.add(JwtClaims.TENANT_ID);
    }
    if (!StringUtils.hasText(userId)) {
      missingClaims.add(JwtClaims.USER_ID);
    }

    if (!missingClaims.isEmpty()) {
      return OAuth2TokenValidatorResult.failure(
          new OAuth2Error(
              AuthErrorCodes.AUTH_MISSING_CLAIMS,
              "JWT missing required claims: " + String.join(", ", missingClaims),
              null));
    }

    // Validate UUID format for required claims
    try {
      UUID.fromString(tenantId);
    } catch (IllegalArgumentException e) {
      return OAuth2TokenValidatorResult.failure(
          new OAuth2Error(
              AuthErrorCodes.AUTH_INVALID_TOKEN,
              "JWT claim '" + JwtClaims.TENANT_ID + "' must be a valid UUID",
              null));
    }

    try {
      UUID.fromString(userId);
    } catch (IllegalArgumentException e) {
      return OAuth2TokenValidatorResult.failure(
          new OAuth2Error(
              AuthErrorCodes.AUTH_INVALID_TOKEN,
              "JWT claim '" + JwtClaims.USER_ID + "' must be a valid UUID",
              null));
    }

    return OAuth2TokenValidatorResult.success();
  }
}
