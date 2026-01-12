package com.catnib.poc.common.security;

import com.catnib.poc.common.SaasCondition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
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

  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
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
