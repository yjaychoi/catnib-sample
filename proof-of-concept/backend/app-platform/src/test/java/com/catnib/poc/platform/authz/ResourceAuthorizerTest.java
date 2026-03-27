package com.catnib.poc.platform.authz;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.Authorities;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ResourceAuthorizerTest {

  private final ResourceAuthorizer authorizer = new ResourceAuthorizer();

  @Test
  void deniesWhenNoBypassNoOwnershipAndNoRoleBinding() {
    UUID userId = UUID.randomUUID();
    AccessDecision decision =
        authorizer.decide(auth(Authorities.SCOPE_READ), userId, ResourceAction.READ, null, null);

    assertThat(decision.allowed()).isFalse();
  }

  @Test
  void allowsWhenCurrentUserOwnsResource() {
    UUID userId = UUID.randomUUID();
    AccessDecision decision =
        authorizer.decide(
            auth(Authorities.SCOPE_READ), userId, ResourceAction.DELETE, userId, null);

    assertThat(decision.allowed()).isTrue();
    assertThat(decision.matchedRole()).isEqualTo(ResourceRole.OWNER.name());
  }

  @Test
  void roleBindingRespectsPermissionMatrix() {
    UUID userId = UUID.randomUUID();
    AccessDecision viewerRead =
        authorizer.decide(
            auth(Authorities.SCOPE_READ), userId, ResourceAction.READ, null, ResourceRole.VIEWER);
    AccessDecision viewerWrite =
        authorizer.decide(
            auth(Authorities.SCOPE_READ), userId, ResourceAction.WRITE, null, ResourceRole.VIEWER);

    assertThat(viewerRead.allowed()).isTrue();
    assertThat(viewerWrite.allowed()).isFalse();
  }

  @Test
  void adminScopeBypassesRoleBindingChecks() {
    UUID userId = UUID.randomUUID();
    AccessDecision decision =
        authorizer.decide(auth(Authorities.SCOPE_ADMIN), userId, ResourceAction.DELETE, null, null);

    assertThat(decision.allowed()).isTrue();
    assertThat(decision.matchedRole()).isEqualTo(ResourceRole.OWNER.name());
  }

  private Authentication auth(String... authorities) {
    TestingAuthenticationToken token =
        new TestingAuthenticationToken(
            "principal",
            "credentials",
            List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
    token.setAuthenticated(true);
    return token;
  }
}
