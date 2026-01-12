package com.catnib.poc.realtime.security;

import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Intercepts STOMP SUBSCRIBE commands to authorize resource access.
 *
 * <p>Topic patterns supported (via {@link TopicType}):
 *
 * <ul>
 *   <li>{@code /topic/tm/{tmId}} - Translation Memory events
 *   <li>{@code /topic/document/{documentId}} - Document events
 * </ul>
 *
 * <p>For each subscription, calls the tm-service AuthorizationService via gRPC to verify the user
 * has access to the requested resource.
 */
@Component
public class AuthorizationChannelInterceptor implements ChannelInterceptor {

  private static final Logger log = LoggerFactory.getLogger(AuthorizationChannelInterceptor.class);

  private final CheckResourceAccess checkResourceAccess;

  public AuthorizationChannelInterceptor(CheckResourceAccess checkResourceAccess) {
    this.checkResourceAccess = checkResourceAccess;
  }

  @Override
  public @Nullable Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

    if (accessor == null || accessor.getCommand() != StompCommand.SUBSCRIBE) {
      return message;
    }

    String destination = accessor.getDestination();
    if (destination == null) {
      log.warn("SUBSCRIBE without destination");
      return null; // Reject
    }

    // Extract session attributes (set during handshake)
    Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
    if (sessionAttributes == null) {
      log.warn("No session attributes for SUBSCRIBE to {}", destination);
      return null;
    }

    String userId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.USER_ID_ATTR);
    String tenantId = (String) sessionAttributes.get(WebSocketHandshakeInterceptor.TENANT_ID_ATTR);

    if (userId == null || tenantId == null) {
      log.warn("Missing user/tenant in session for SUBSCRIBE to {}", destination);
      return null;
    }

    // Parse the topic using type-safe registry
    Optional<TopicType.TopicInfo> topicInfo = TopicType.parse(destination);
    if (topicInfo.isEmpty()) {
      // Unknown topic pattern - allow (might be a general broadcast topic)
      log.debug("Non-resource topic subscription: {}", destination);
      return message;
    }

    String resourceType = topicInfo.get().type().resourceType();
    String resourceId = topicInfo.get().resourceId();

    // Check authorization via gRPC
    boolean allowed =
        checkResourceAccess.canAccessResource(tenantId, userId, resourceType, resourceId);

    if (!allowed) {
      log.warn("Unauthorized SUBSCRIBE to {} by user {} tenant {}", destination, userId, tenantId);
      return null; // Reject the subscription
    }

    log.debug("Authorized SUBSCRIBE to {} by user {}", destination, userId);
    return message;
  }
}
