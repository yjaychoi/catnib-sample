package com.catnib.poc.platform.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.pattern.PathPattern;

/** Resolves stable low-cardinality REST route keys for authenticated rate limiting. */
@Component
public class UserRateLimitRouteKeyResolver {

  public String resolve(HttpServletRequest request, Object handler) {
    String method = request.getMethod();
    String bestMatchingPattern = bestMatchingPattern(request);
    if (StringUtils.hasText(bestMatchingPattern)) {
      return method + ":" + bestMatchingPattern;
    }
    if (handler instanceof HandlerMethod handlerMethod) {
      return method
          + ":"
          + handlerMethod.getBeanType().getSimpleName()
          + "#"
          + handlerMethod.getMethod().getName();
    }
    return method + ":" + handler.getClass().getSimpleName();
  }

  private String bestMatchingPattern(HttpServletRequest request) {
    Object attribute = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    if (attribute instanceof String pattern && StringUtils.hasText(pattern)) {
      return pattern;
    }
    if (attribute instanceof PathPattern pathPattern) {
      return pathPattern.getPatternString();
    }
    return "";
  }
}
