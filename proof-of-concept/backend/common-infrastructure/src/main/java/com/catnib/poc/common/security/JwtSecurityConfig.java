package com.catnib.poc.common.security;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.rls.TenantContextFilter;
import com.catnib.poc.common.web.UserRateLimitFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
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
    JwtGrantedAuthoritiesConverter grantedAuthoritiesConverter =
        new JwtGrantedAuthoritiesConverter();
    // Map authorities from "scope" or "scp" claims (standard behavior)
    grantedAuthoritiesConverter.setAuthoritiesClaimName("scope");
    grantedAuthoritiesConverter.setAuthorityPrefix("SCOPE_");

    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(grantedAuthoritiesConverter);
    // Use "user_id" claim as the principal name instead of "sub"
    // This prevents NPE in WebSocket registry if "sub" is missing
    converter.setPrincipalClaimName(JwtClaims.USER_ID);
    return converter;
  }

  @Bean
  public SecurityFilterChain filterChain(
      HttpSecurity http,
      PrincipalContext principalContext,
      ObjectMapper objectMapper,
      UserRateLimitFilter userRateLimitFilter)
      throws Exception {
    AuthErrorResponseWriter errorWriter = new AuthErrorResponseWriter(objectMapper);

    return http.csrf(csrf -> csrf.disable()) // TODO(auth): Re-evaluate CSRF for production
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
                            errorWriter.writeAuthenticationError(response, authException))
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) ->
                            errorWriter.writeAccessDeniedError(response, accessDeniedException))
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
        // ✅ CRITICAL: Add TenantContextFilter AFTER anonymous auth filter
        // This ensures TenantContext is set for every authenticated request
        .addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
        // OpenAPI requests must run with system context to avoid RLS failures
        .addFilterAfter(new OpenApiSystemContextFilter(principalContext), TenantContextFilter.class)
        // Always-on user rate limiting for authenticated REST requests
        .addFilterAfter(userRateLimitFilter, OpenApiSystemContextFilter.class)
        .build();
  }
}
