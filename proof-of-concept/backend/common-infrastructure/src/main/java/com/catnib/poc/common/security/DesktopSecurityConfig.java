package com.catnib.poc.common.security;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.rls.TenantContextFilter;
import com.catnib.poc.common.web.UserRateLimitFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Security configuration for desktop mode.
 *
 * <p>Desktop request authentication is enforced by {@link DesktopSecurityFilter}. Runtime defaults
 * are strict and fail closed unless tooling opts into {@link DesktopAuthMode#PERMISSIVE} explicitly
 * for local development.
 *
 * <p>Injects {@link DesktopSecurityFilter} to populate the SecurityContext with a {@link
 * DesktopAuthentication} principal for each request.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@Conditional(DesktopCondition.class)
public class DesktopSecurityConfig {

  @Bean
  public SecurityFilterChain filterChain(
      HttpSecurity http,
      DesktopSecurityFilter filter,
      PrincipalContext principalContext,
      UserRateLimitFilter userRateLimitFilter)
      throws Exception {
    return http.csrf(csrf -> csrf.disable())
        .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
        // ✅ CRITICAL: Add TenantContextFilter AFTER anonymous auth filter
        // This ensures TenantContext is set for every authenticated request
        .addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
        // OpenAPI requests must run with system context to avoid RLS failures
        .addFilterAfter(new OpenApiSystemContextFilter(principalContext), TenantContextFilter.class)
        // Always-on user rate limiting for authenticated REST requests
        .addFilterAfter(userRateLimitFilter, OpenApiSystemContextFilter.class)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
        .build();
  }
}
