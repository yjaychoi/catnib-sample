package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.realtime.usecase.AuthzResult;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

/**
 * Unit tests for AuthorizationChannelInterceptor.
 *
 * <p>Tests STOMP subscription authorization via gRPC.
 */
@SuppressWarnings("NullAway.Init") // Mockito initializes mock fields
class AuthorizationChannelInterceptorTest {

  private AuthorizationChannelInterceptor interceptor;
  private CheckResourceAccess checkResourceAccess;
  private MessageChannel channel;

  @BeforeEach
  void setUp() {
    checkResourceAccess = mock(CheckResourceAccess.class);
    interceptor = new AuthorizationChannelInterceptor(checkResourceAccess);
    channel = mock(MessageChannel.class);
  }

  @Nested
  class PreSend {

    @Test
    void allowsNonSubscribeMessages() {
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
      accessor.setDestination("/topic/something");
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNotNull();
    }

    @Test
    void rejectsSubscriptionToUnknownTopicPatterns() {
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/broadcast");
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("userId", "user-123");
      sessionAttrs.put("tenantId", "tenant-456");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      // Unknown topics should be rejected by default for security
      assertThat(result).isNull();
    }

    @Test
    void allowsAuthorizedTmSubscription() {
      String tmId = "11111111-1111-1111-1111-111111111111";
      when(checkResourceAccess.canAccessResource(
              eq("tenant-456"), eq("user-123"), eq("TRANSLATION_MEMORY"), eq(tmId)))
          .thenReturn(AuthzResult.allow());

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/tm/" + tmId);
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("userId", "user-123");
      sessionAttrs.put("tenantId", "tenant-456");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNotNull();
    }

    @Test
    void rejectsUnauthorizedTmSubscription() {
      String tmId = "22222222-2222-2222-2222-222222222222";
      when(checkResourceAccess.canAccessResource(
              eq("tenant-456"), eq("user-123"), eq("TRANSLATION_MEMORY"), eq(tmId)))
          .thenReturn(AuthzResult.deny("User not owner"));

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/tm/" + tmId);
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("userId", "user-123");
      sessionAttrs.put("tenantId", "tenant-456");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNotNull(); // ERROR message returned, not null
      // Verify it's an ERROR frame
      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor).isNotNull();
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Access denied");
    }

    @Test
    void rejectsSubscriptionWithNoSessionAttributes() {
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/tm/test-id");
      accessor.setSessionAttributes(null);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNull();
    }

    @Test
    void rejectsSubscriptionWithMissingUserId() {
      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/tm/test-id");
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("tenantId", "tenant-456");
      // Missing userId
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNull();
    }

    @Test
    void allowsDocumentSubscription() {
      String docId = "33333333-3333-3333-3333-333333333333";
      when(checkResourceAccess.canAccessResource(
              eq("tenant-456"), eq("user-123"), eq("DOCUMENT"), eq(docId)))
          .thenReturn(AuthzResult.allow());

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/document/" + docId);
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("userId", "user-123");
      sessionAttrs.put("tenantId", "tenant-456");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNotNull();
    }

    @Test
    void sendsErrorMessageOnGrpcServiceFailure() {
      String tmId = "44444444-4444-4444-4444-444444444444";
      when(checkResourceAccess.canAccessResource(
              eq("tenant-456"), eq("user-123"), eq("TRANSLATION_MEMORY"), eq(tmId)))
          .thenReturn(AuthzResult.error("Authorization service unavailable"));

      StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
      accessor.setDestination("/topic/tm/" + tmId);
      accessor.setSessionId("session-123");
      Map<String, Object> sessionAttrs = new HashMap<>();
      sessionAttrs.put("userId", "user-123");
      sessionAttrs.put("tenantId", "tenant-456");
      accessor.setSessionAttributes(sessionAttrs);
      Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

      Message<?> result = interceptor.preSend(message, channel);

      assertThat(result).isNotNull();
      StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(Objects.requireNonNull(result));
      assertThat(resultAccessor).isNotNull();
      assertThat(resultAccessor.getCommand()).isEqualTo(StompCommand.ERROR);
      assertThat(resultAccessor.getMessage()).contains("Service temporarily unavailable");
    }
  }
}
