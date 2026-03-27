package com.catnib.poc.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.Authorities;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtAuthorityMappingPolicyTest {

  @Test
  void mapsScopeClaimWhenPresent() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim("scope", "read write")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    assertThat(AuthorityMappings.fromJwtClaims(jwt))
        .containsExactly(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE);
  }

  @Test
  void mapsScpClaimWhenPresentAsList() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim("scp", List.of("write", "admin"))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    assertThat(AuthorityMappings.fromJwtClaims(jwt))
        .containsExactly(Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN);
  }

  @Test
  void mergesScopeThenScpDeterministicallyWithDedupe() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .claim("scope", "read write unknown")
            .claim("scp", List.of("write", "admin", "read"))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();

    assertThat(AuthorityMappings.fromJwtClaims(jwt))
        .containsExactly(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN);
  }

  @Test
  void sanitizeAuthorityNamesIsAllowlistBased() {
    assertThat(
            AuthorityMappings.sanitizeAuthorityNames(
                List.of("SCOPE_read", "write", "ROLE_user", "SCOPE_admin", "SCOPE_custom")))
        .containsExactly(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN);
  }
}
