package com.catnib.poc.platform.authz;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.Authorities;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ApiScopeGateTest {

  private final ApiScopeGate gate = new ApiScopeGate();

  @Test
  void readScopeGateAcceptsReadWriteAdminAndSystem() {
    assertThat(gate.hasReadScope(auth(Authorities.SCOPE_READ))).isTrue();
    assertThat(gate.hasReadScope(auth(Authorities.SCOPE_WRITE))).isTrue();
    assertThat(gate.hasReadScope(auth(Authorities.SCOPE_ADMIN))).isTrue();
    assertThat(gate.hasReadScope(auth(Authorities.SCOPE_SYSTEM))).isTrue();
    assertThat(gate.hasReadScope(null)).isFalse();
  }

  @Test
  void writeScopeGateRejectsReadOnly() {
    assertThat(gate.hasWriteScope(auth(Authorities.SCOPE_READ))).isFalse();
    assertThat(gate.hasWriteScope(auth(Authorities.SCOPE_WRITE))).isTrue();
    assertThat(gate.hasWriteScope(auth(Authorities.SCOPE_ADMIN))).isTrue();
    assertThat(gate.hasWriteScope(auth(Authorities.SCOPE_SYSTEM))).isTrue();
  }

  @Test
  void adminScopeGateAcceptsOnlyAdminOrSystem() {
    assertThat(gate.hasAdminScope(auth(Authorities.SCOPE_READ))).isFalse();
    assertThat(gate.hasAdminScope(auth(Authorities.SCOPE_WRITE))).isFalse();
    assertThat(gate.hasAdminScope(auth(Authorities.SCOPE_ADMIN))).isTrue();
    assertThat(gate.hasAdminScope(auth(Authorities.SCOPE_SYSTEM))).isTrue();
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
