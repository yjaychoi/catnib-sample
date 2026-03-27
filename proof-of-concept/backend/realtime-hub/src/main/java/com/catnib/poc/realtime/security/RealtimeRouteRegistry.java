package com.catnib.poc.realtime.security;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Registry-owned matcher for protected realtime routes.
 *
 * <p>Routing is intentionally additive and definition-based. Protected destinations must be
 * registered here before the websocket control plane will authorize them.
 */
@Component
public class RealtimeRouteRegistry {

  private static final String SUBSCRIBE_UNKNOWN_ROUTE_KEY = "topic-type:UNKNOWN";
  private static final String SEND_UNKNOWN_ROUTE_KEY = "send-route:UNKNOWN";

  private final List<RouteDefinition> routes;

  public RealtimeRouteRegistry() {
    this(defaultRoutes());
  }

  RealtimeRouteRegistry(List<RouteDefinition> routes) {
    this.routes = List.copyOf(routes);
  }

  public Optional<RealtimeRouteMatch> match(StompCommand command, @Nullable String destination) {
    List<String> pathSegments = tokenize(destination);
    if (pathSegments.isEmpty()) {
      return Optional.empty();
    }
    for (RouteDefinition route : routes) {
      if (route.command() != command || route.segments().size() != pathSegments.size()) {
        continue;
      }
      Optional<RealtimeRouteMatch> match = route.match(pathSegments);
      if (match.isPresent()) {
        return match;
      }
    }
    return Optional.empty();
  }

  public String routeKeyOrUnknown(StompCommand command, @Nullable String destination) {
    return match(command, destination)
        .map(RealtimeRouteMatch::routeKey)
        .orElse(unknownRouteKey(command));
  }

  public String unknownRouteKey(StompCommand command) {
    return command == StompCommand.SEND ? SEND_UNKNOWN_ROUTE_KEY : SUBSCRIBE_UNKNOWN_ROUTE_KEY;
  }

  public static RouteDefinition route(
      StompCommand command,
      String routeKey,
      @Nullable TopicType topicType,
      ResourceType resourceType,
      String resourceIdVariable,
      ResourceAction resourceAction,
      RouteSegment... segments) {
    return new RouteDefinition(
        command,
        routeKey,
        topicType,
        resourceType,
        resourceIdVariable,
        resourceAction,
        List.of(segments));
  }

  public static LiteralSegment literal(String value) {
    return new LiteralSegment(value);
  }

  public static VariableSegment uuidVariable(String name) {
    return variable(name, SegmentValidator.UUID);
  }

  public static VariableSegment variable(String name, SegmentValidator validator) {
    return new VariableSegment(name, validator);
  }

  private static List<RouteDefinition> defaultRoutes() {
    return List.of(
        route(
            StompCommand.SUBSCRIBE,
            "topic-type:" + TopicType.TRANSLATION_MEMORY.name(),
            TopicType.TRANSLATION_MEMORY,
            ResourceType.TRANSLATION_MEMORY,
            "tmId",
            ResourceAction.SUBSCRIBE,
            literal("topic"),
            literal(TopicType.TRANSLATION_MEMORY.pathPrefix()),
            uuidVariable("tmId")),
        route(
            StompCommand.SUBSCRIBE,
            "topic-type:" + TopicType.PROJECT.name(),
            TopicType.PROJECT,
            ResourceType.PROJECT,
            "projectId",
            ResourceAction.SUBSCRIBE,
            literal("topic"),
            literal(TopicType.PROJECT.pathPrefix()),
            uuidVariable("projectId")),
        route(
            StompCommand.SUBSCRIBE,
            "topic-type:" + TopicType.DOCUMENT.name(),
            TopicType.DOCUMENT,
            ResourceType.DOCUMENT,
            "documentId",
            ResourceAction.SUBSCRIBE,
            literal("topic"),
            literal(TopicType.DOCUMENT.pathPrefix()),
            uuidVariable("documentId")));
  }

  private List<String> tokenize(@Nullable String destination) {
    if (!StringUtils.hasText(destination) || destination == null || !destination.startsWith("/")) {
      return List.of();
    }
    String trimmed = destination.substring(1);
    if (!StringUtils.hasText(trimmed) || trimmed.contains("//")) {
      return List.of();
    }
    List<String> segments = Arrays.asList(trimmed.split("/", -1));
    return segments.stream().allMatch(StringUtils::hasText) ? segments : List.of();
  }

  public record RealtimeRouteMatch(
      String routeKey,
      @Nullable TopicType topicType,
      ResourceType resourceType,
      String resourceId,
      ResourceAction resourceAction) {}

  public record RouteDefinition(
      StompCommand command,
      String routeKey,
      @Nullable TopicType topicType,
      ResourceType resourceType,
      String resourceIdVariable,
      ResourceAction resourceAction,
      List<RouteSegment> segments) {

    public RouteDefinition {
      Objects.requireNonNull(command, "command");
      Objects.requireNonNull(routeKey, "routeKey");
      Objects.requireNonNull(resourceType, "resourceType");
      Objects.requireNonNull(resourceIdVariable, "resourceIdVariable");
      Objects.requireNonNull(resourceAction, "resourceAction");
      segments = List.copyOf(segments);
      boolean hasResourceIdVariable =
          segments.stream()
              .filter(VariableSegment.class::isInstance)
              .map(VariableSegment.class::cast)
              .anyMatch(segment -> segment.name().equals(resourceIdVariable));
      if (!hasResourceIdVariable) {
        throw new IllegalArgumentException(
            "Route must declare resourceId variable: " + resourceIdVariable);
      }
    }

    private Optional<RealtimeRouteMatch> match(List<String> pathSegments) {
      Map<String, String> capturedVariables = new LinkedHashMap<>();
      for (int i = 0; i < segments.size(); i++) {
        RouteSegment segment = segments.get(i);
        String value = pathSegments.get(i);
        if (!segment.matches(value, capturedVariables)) {
          return Optional.empty();
        }
      }
      String resourceId = capturedVariables.get(resourceIdVariable);
      if (!StringUtils.hasText(resourceId)) {
        return Optional.empty();
      }
      return Optional.of(
          new RealtimeRouteMatch(routeKey, topicType, resourceType, resourceId, resourceAction));
    }
  }

  public sealed interface RouteSegment permits LiteralSegment, VariableSegment {
    boolean matches(String value, Map<String, String> capturedVariables);
  }

  public record LiteralSegment(String expectedValue) implements RouteSegment {
    public LiteralSegment {
      Objects.requireNonNull(expectedValue, "expectedValue");
    }

    @Override
    public boolean matches(String value, Map<String, String> capturedVariables) {
      return expectedValue.equals(value);
    }
  }

  public record VariableSegment(String name, SegmentValidator validator) implements RouteSegment {
    public VariableSegment {
      Objects.requireNonNull(name, "name");
      Objects.requireNonNull(validator, "validator");
    }

    @Override
    public boolean matches(String value, Map<String, String> capturedVariables) {
      if (!StringUtils.hasText(value) || !validator.isValid(value)) {
        return false;
      }
      capturedVariables.put(name, value);
      return true;
    }
  }

  @FunctionalInterface
  public interface SegmentValidator {
    SegmentValidator NON_EMPTY = value -> StringUtils.hasText(value);
    SegmentValidator UUID =
        value -> {
          try {
            java.util.UUID.fromString(value);
            return true;
          } catch (IllegalArgumentException e) {
            return false;
          }
        };

    boolean isValid(String value);
  }
}
