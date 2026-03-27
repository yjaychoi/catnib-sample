package com.catnib.poc.platform.test;

import com.catnib.poc.platform.rls.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Test-only probe wiring for public OpenAPI request context assertions. */
@TestConfiguration
public class OpenApiProbeTestConfiguration {

  @org.springframework.context.annotation.Bean
  public OpenApiRequestContextProbe openApiRequestContextProbe() {
    return new OpenApiRequestContextProbe();
  }

  @org.springframework.context.annotation.Bean
  @Order(Ordered.LOWEST_PRECEDENCE)
  public OncePerRequestFilter openApiRequestContextProbeFilter(OpenApiRequestContextProbe probe) {
    return new OncePerRequestFilter() {
      @Override
      protected void doFilterInternal(
          HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
          throws ServletException, IOException {
        if (request.getRequestURI().startsWith("/v3/api-docs")) {
          probe.record(
              request.getRequestURI(),
              SecurityContextHolder.getContext().getAuthentication(),
              TenantContext.get() != null);
        }
        filterChain.doFilter(request, response);
      }
    };
  }
}
