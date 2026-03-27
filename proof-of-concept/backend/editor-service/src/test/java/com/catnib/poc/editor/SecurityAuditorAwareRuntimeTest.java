package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.jpa.SecurityAuditorAware;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class SecurityAuditorAwareRuntimeTest {

  private final SecurityAuditorAware auditorAware = new SecurityAuditorAware();

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void throwsWhenNoAuthentication() {
    assertThatThrownBy(() -> auditorAware.getCurrentAuditor())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No authenticated user");
  }

  @Test
  void returnsUserWhenAuthenticated() {
    UUID userId = UUID.randomUUID();
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("tenant_id", UUID.randomUUID().toString())
            .claim("user_id", userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    JwtAuthenticationToken auth =
        new JwtAuthenticationToken(
            jwt, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));
    SecurityContextHolder.getContext().setAuthentication(auth);

    assertThat(auditorAware.getCurrentAuditor()).contains(userId);
  }
}
