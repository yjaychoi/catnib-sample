package com.catnib.poc.common.security;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.rls.TenantContextFilter;
import com.catnib.poc.common.web.UserRateLimitFilter;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Security configuration for JWT-based authentication (SaaS mode).
 *
 * <p>TODO(auth): Configure real JWT issuer URI and JWKS endpoint when auth is integrated. Currently
 * accepts the temporary JWT injected by Traefik middleware.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@Conditional(SaasCondition.class)
public class JwtSecurityConfig {

  /**
   * Temporary JWT decoder for local development.
   *
   * <p>TODO(auth): Replace with proper JWKS endpoint validation in production. This decoder
   * validates JWTs signed with a static secret key matching the Traefik-injected token (configured
   * in traefik/local-dev.yml).
   */
  @Bean
  public JwtDecoder jwtDecoder() {
    // Temporary secret key for local development (matches Traefik local-dev.yml)
    String secret = "temporary-signature-for-local-development-only-do-not-use-in-production";
    SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();

    OAuth2TokenValidator<org.springframework.security.oauth2.jwt.Jwt> validator =
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefault(), new RequiredJwtClaimsValidator());
    decoder.setJwtValidator(validator);

    return decoder;
  }

  @Bean
  public JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(
        jwt -> AuthorityMappings.toGrantedAuthorities(AuthorityMappings.fromJwtClaims(jwt)));
    // Use "user_id" claim as the principal name instead of "sub"
    // This prevents NPE in WebSocket registry if "sub" is missing
    converter.setPrincipalClaimName(JwtClaims.USER_ID);
    return converter;
  }

  @Bean
  public SecurityFilterChain filterChain(
      HttpSecurity http,
      AuthErrorResponseWriter authErrorResponseWriter,
      UserRateLimitFilter userRateLimitFilter)
      throws Exception {
    return http.csrf(
            csrf ->
                // SaaS REST remains bearer-token-only at the service boundary in this runtime.
                // Cookie-backed auth is limited to the WebSocket handshake path.
                csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers("/actuator/health", "/actuator/info")
                    .permitAll()
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(
            oauth2 ->
                oauth2
                    .authenticationEntryPoint(
                        (request, response, authException) ->
                            authErrorResponseWriter.writeAuthenticationError(
                                response, authException))
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) ->
                            authErrorResponseWriter.writeAccessDeniedError(
                                response, accessDeniedException))
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
        .addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
        .addFilterAfter(userRateLimitFilter, TenantContextFilter.class)
        .build();
  }
}
