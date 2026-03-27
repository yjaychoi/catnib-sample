package com.catnib.poc.platform.authz;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.Authorities;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class AuthorityBypassPolicyTest {

  @Test
  void globalBypassAllowsAdminAndSystemOnly() {
    Authentication admin = auth(Authorities.SCOPE_ADMIN);
    Authentication system = auth(Authorities.SCOPE_SYSTEM);
    Authentication read = auth(Authorities.SCOPE_READ);
    Authentication write = auth(Authorities.SCOPE_WRITE);

    assertThat(AuthorityBypassPolicy.hasGlobalBypass(admin)).isTrue();
    assertThat(AuthorityBypassPolicy.hasGlobalBypass(system)).isTrue();
    assertThat(AuthorityBypassPolicy.hasGlobalBypass(read)).isFalse();
    assertThat(AuthorityBypassPolicy.hasGlobalBypass(write)).isFalse();
    assertThat(AuthorityBypassPolicy.hasGlobalBypass(null)).isFalse();
  }

  @Test
  void hasAuthorityMatchesExactAuthorityName() {
    Authentication authentication = auth(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE);

    assertThat(AuthorityBypassPolicy.hasAuthority(authentication, Authorities.SCOPE_READ)).isTrue();
    assertThat(AuthorityBypassPolicy.hasAuthority(authentication, Authorities.SCOPE_ADMIN))
        .isFalse();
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
