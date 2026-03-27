package com.catnib.poc.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.Authorities;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class PrincipalIdsExtractorTest {

  @Test
  void extractsFromInternalPrincipalAuthentication() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    InternalPrincipalAuthentication auth =
        new InternalPrincipalAuthentication(
            tenantId, userId, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));

    assertThat(PrincipalIdsExtractor.tenantId(auth)).isEqualTo(tenantId);
    assertThat(PrincipalIdsExtractor.userId(auth)).isEqualTo(userId);
  }

  @Test
  void extractsFromDesktopAuthentication() {
    DesktopAuthentication auth = new DesktopAuthentication();
    assertThat(PrincipalIdsExtractor.tenantId(auth)).isEqualTo(auth.getTenantId());
    assertThat(PrincipalIdsExtractor.userId(auth)).isEqualTo(auth.getUserId());
  }

  @Test
  void extractsFromJwtClaims() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim(JwtClaims.TENANT_ID, tenantId.toString())
            .claim(JwtClaims.USER_ID, userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    JwtAuthenticationToken auth =
        new JwtAuthenticationToken(
            jwt, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));

    assertThat(PrincipalIdsExtractor.tenantId(auth)).isEqualTo(tenantId);
    assertThat(PrincipalIdsExtractor.userId(auth)).isEqualTo(userId);
  }

  @Test
  void throwsOnMalformedUuidClaims() {
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim(JwtClaims.TENANT_ID, "not-a-uuid")
            .claim(JwtClaims.USER_ID, UUID.randomUUID().toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    JwtAuthenticationToken auth =
        new JwtAuthenticationToken(
            jwt, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));

    assertThatThrownBy(() -> PrincipalIdsExtractor.tenantId(auth))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Malformed UUID in JWT claim");
  }
}
