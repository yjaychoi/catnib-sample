package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompCommand;

/** Unit tests for {@link RealtimeRouteRegistry}. */
class RealtimeRouteRegistryTest {

  private final RealtimeRouteRegistry registry = new RealtimeRouteRegistry();

  @Test
  void matchesCurrentSubscribeRoutes() {
    var tmRoute =
        registry.match(StompCommand.SUBSCRIBE, "/topic/tm/11111111-1111-1111-1111-111111111111");
    var projectRoute =
        registry.match(
            StompCommand.SUBSCRIBE, "/topic/project/22222222-2222-2222-2222-222222222222");
    var documentRoute =
        registry.match(
            StompCommand.SUBSCRIBE, "/topic/document/33333333-3333-3333-3333-333333333333");

    assertThat(tmRoute).isPresent();
    assertThat(tmRoute.get().routeKey()).isEqualTo("topic-type:TRANSLATION_MEMORY");
    assertThat(tmRoute.get().topicType()).isEqualTo(TopicType.TRANSLATION_MEMORY);
    assertThat(tmRoute.get().resourceType()).isEqualTo(ResourceType.TRANSLATION_MEMORY);
    assertThat(tmRoute.get().resourceAction()).isEqualTo(ResourceAction.SUBSCRIBE);

    assertThat(projectRoute).isPresent();
    assertThat(projectRoute.get().routeKey()).isEqualTo("topic-type:PROJECT");
    assertThat(projectRoute.get().topicType()).isEqualTo(TopicType.PROJECT);

    assertThat(documentRoute).isPresent();
    assertThat(documentRoute.get().routeKey()).isEqualTo("topic-type:DOCUMENT");
    assertThat(documentRoute.get().topicType()).isEqualTo(TopicType.DOCUMENT);
  }

  @Test
  void unknownRoutesReturnEmpty() {
    assertThat(registry.match(StompCommand.SUBSCRIBE, "/unknown/path")).isEmpty();
    assertThat(registry.match(StompCommand.SUBSCRIBE, "/topic/invalid/123")).isEmpty();
    assertThat(registry.match(StompCommand.SEND, "/app/ping")).isEmpty();
  }

  @Test
  void supportsNestedTemplates() {
    RealtimeRouteRegistry nestedRegistry =
        new RealtimeRouteRegistry(
            List.of(
                RealtimeRouteRegistry.route(
                    StompCommand.SUBSCRIBE,
                    "topic-type:PROJECT_DOCUMENT",
                    TopicType.DOCUMENT,
                    ResourceType.DOCUMENT,
                    "documentId",
                    ResourceAction.SUBSCRIBE,
                    RealtimeRouteRegistry.literal("topic"),
                    RealtimeRouteRegistry.literal("project"),
                    RealtimeRouteRegistry.uuidVariable("projectId"),
                    RealtimeRouteRegistry.literal("document"),
                    RealtimeRouteRegistry.uuidVariable("documentId"))));

    var match =
        nestedRegistry.match(
            StompCommand.SUBSCRIBE,
            "/topic/project/11111111-1111-1111-1111-111111111111/document/22222222-2222-2222-2222-222222222222");

    assertThat(match).isPresent();
    assertThat(match.get().resourceId()).isEqualTo("22222222-2222-2222-2222-222222222222");
    assertThat(match.get().routeKey()).isEqualTo("topic-type:PROJECT_DOCUMENT");
  }

  @Test
  void supportsNonUuidVariableDefinitions() {
    RealtimeRouteRegistry routeRegistry =
        new RealtimeRouteRegistry(
            List.of(
                RealtimeRouteRegistry.route(
                    StompCommand.SEND,
                    "send-route:WORKBENCH",
                    null,
                    ResourceType.PROJECT,
                    "paneId",
                    ResourceAction.WRITE,
                    RealtimeRouteRegistry.literal("app"),
                    RealtimeRouteRegistry.literal("workbench"),
                    RealtimeRouteRegistry.variable(
                        "paneId", RealtimeRouteRegistry.SegmentValidator.NON_EMPTY))));

    var match = routeRegistry.match(StompCommand.SEND, "/app/workbench/pane-alpha");

    assertThat(match).isPresent();
    assertThat(match.get().resourceId()).isEqualTo("pane-alpha");
    assertThat(match.get().routeKey()).isEqualTo("send-route:WORKBENCH");
    assertThat(match.get().resourceAction()).isEqualTo(ResourceAction.WRITE);
  }
}
