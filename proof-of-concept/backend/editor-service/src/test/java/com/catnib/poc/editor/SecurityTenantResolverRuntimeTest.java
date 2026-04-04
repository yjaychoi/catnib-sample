package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.catnib.poc.platform.rls.TenantContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class SecurityTenantResolverRuntimeTest {

  private final SecurityTenantResolver resolver = new SecurityTenantResolver();

  @BeforeEach
  void setUp() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
    SecurityTenantResolver.clearEmfBuildPhase();
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
    SecurityTenantResolver.clearEmfBuildPhase();
  }

  @Test
  void throwsWhenNoContext() {
    assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No tenant context");
  }

  @Test
  void returnsUnknownDuringEmfValidation() {
    SecurityTenantResolver.enterEmfBuild("testEmf", "validate");
    try {
      assertThat(resolver.resolveCurrentTenantIdentifier()).isEqualTo(TenantIds.UNKNOWN);
    } finally {
      SecurityTenantResolver.exitEmfBuild("testEmf");
    }
  }

  @Test
  void throwsWhenAuthenticatedMissingTenantClaim() {
    UUID userId = UUID.randomUUID();
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("user_id", userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    JwtAuthenticationToken auth =
        new JwtAuthenticationToken(
            jwt, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));
    SecurityContextHolder.getContext().setAuthentication(auth);

    assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("tenant_id");
  }

  @Test
  void cleanupRemovesEmfValidationFallback() {
    SecurityTenantResolver.enterEmfBuild("testEmf", "validate");
    SecurityTenantResolver.clearEmfBuildPhase();

    assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No tenant context");
  }
}
