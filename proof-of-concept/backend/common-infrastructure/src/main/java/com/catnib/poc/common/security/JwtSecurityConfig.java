package com.catnib.poc.common.security;

import com.catnib.poc.common.SaasCondition;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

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
   * validates JWTs signed with a static secret key matching the Traefik-injected token.
   */
  @Bean
  @Primary
  public JwtDecoder jwtDecoder() {
    // Temporary secret key for local development (matches Traefik jwt-injection.yml)
    String secret = "temporary-signature-for-local-development-only-do-not-use-in-production";
    SecretKey key = new SecretKeySpec(secret.getBytes(), "HmacSHA256");
    return NimbusJwtDecoder.withSecretKey(key).build();
  }

  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    return http.csrf(csrf -> csrf.disable()) // TODO(auth): Re-evaluate CSRF for production
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers("/actuator/health", "/actuator/info")
                    .permitAll()
                    .requestMatchers(
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        // Traefik routes with service prefixes (stripped before reaching service)
                        "/editor/v3/api-docs/**",
                        "/editor/swagger-ui/**",
                        "/tm/v3/api-docs/**",
                        "/tm/swagger-ui/**",
                        "/realtime/v3/api-docs/**",
                        "/realtime/swagger-ui/**")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(
                        (request, response, authException) -> {
                          response.sendError(401, "Unauthorized");
                        })
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) -> {
                          response.sendError(403, "Forbidden");
                        }))
        .build();
  }
}
