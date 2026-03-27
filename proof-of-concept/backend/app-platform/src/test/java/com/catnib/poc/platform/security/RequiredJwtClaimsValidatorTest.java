package com.catnib.poc.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

class RequiredJwtClaimsValidatorTest {

  private final RequiredJwtClaimsValidator validator = new RequiredJwtClaimsValidator();

  @Test
  void failsWhenTenantIdMissing() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim(JwtClaims.USER_ID, "11111111-1111-1111-1111-111111111111")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    OAuth2TokenValidatorResult result = validator.validate(jwt);

    assertThat(result.hasErrors()).isTrue();
    assertThat(result.getErrors())
        .extracting(OAuth2Error::getErrorCode, OAuth2Error::getDescription)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                AuthErrorCodes.AUTH_MISSING_CLAIMS, AuthErrorMessages.JWT_MISSING_REQUIRED_CLAIMS));
  }

  @Test
  void failsWhenUserIdMissing() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim(JwtClaims.TENANT_ID, "22222222-2222-2222-2222-222222222222")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    OAuth2TokenValidatorResult result = validator.validate(jwt);

    assertThat(result.hasErrors()).isTrue();
    assertThat(result.getErrors())
        .extracting(OAuth2Error::getErrorCode)
        .contains(AuthErrorCodes.AUTH_MISSING_CLAIMS);
  }

  @Test
  void failsWhenTenantIdInvalidUuid() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim(JwtClaims.TENANT_ID, "not-a-uuid")
            .claim(JwtClaims.USER_ID, "33333333-3333-3333-3333-333333333333")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    OAuth2TokenValidatorResult result = validator.validate(jwt);

    assertThat(result.hasErrors()).isTrue();
    assertThat(result.getErrors())
        .extracting(OAuth2Error::getErrorCode)
        .contains(AuthErrorCodes.AUTH_INVALID_TOKEN);
  }

  @Test
  void succeedsWhenRequiredClaimsPresentAndValid() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim(JwtClaims.TENANT_ID, "44444444-4444-4444-4444-444444444444")
            .claim(JwtClaims.USER_ID, "55555555-5555-5555-5555-555555555555")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    OAuth2TokenValidatorResult result = validator.validate(jwt);

    assertThat(result.hasErrors()).isFalse();
  }
}
