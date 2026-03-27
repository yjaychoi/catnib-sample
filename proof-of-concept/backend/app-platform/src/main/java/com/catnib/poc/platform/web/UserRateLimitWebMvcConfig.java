package com.catnib.poc.platform.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** MVC wiring for authenticated REST rate limiting after handler resolution. */
@Configuration(proxyBeanMethods = false)
public class UserRateLimitWebMvcConfig implements WebMvcConfigurer {

  private final UserRateLimitInterceptor userRateLimitInterceptor;

  public UserRateLimitWebMvcConfig(UserRateLimitInterceptor userRateLimitInterceptor) {
    this.userRateLimitInterceptor = userRateLimitInterceptor;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(userRateLimitInterceptor)
        .addPathPatterns("/**")
        .excludePathPatterns(
            "/actuator/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html");
  }
}
