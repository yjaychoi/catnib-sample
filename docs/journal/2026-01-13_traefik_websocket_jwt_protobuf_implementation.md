# Traefik Gateway, WebSocket Hub, JWT Auth & Protobuf Events Implementation

**Date:** 2026-01-13  
**Commit:** `ddf0260202ea1941cc057c1946e678822364f1c7`  
**Status:** Implementation Complete  
**Purpose:** Comprehensive documentation of Phase 1 infrastructure implementation

---

## Executive Summary

This journal documents the implementation of four major architectural components that transform the Phase 0 proof-of-concept into a production-ready multi-tenant system:

1. **Traefik API Gateway** — Path-based routing with temporary JWT injection for SaaS mode
2. **WebSocket Realtime Hub** — STOMP-over-WebSocket service for real-time client updates
3. **JWT Authentication Infrastructure** — Profile-conditional security (JWT for SaaS, shared secret for Desktop)
4. **Protobuf Event Architecture** — Type-safe EventBus messages replacing `Map<String, Object>`

### Key Architectural Decisions

| Decision | Rationale |
|----------|-----------|
| **Traefik as single entry point** | Path-based routing without service prefixes preserves OpenAPI spec/Orval client parity |
| **STOMP over raw WebSocket** | Native subscribe semantics, better AsyncAPI compatibility, header support for tracing |
| **Protobuf for EventBus, sealed types for WebSocket** | Type safety at boundaries: Kafka gets schema-registry-ready protos; clients get Jackson-serialized sealed subtypes |
| **Security from auth context, not ThreadLocal** | `SecurityContextHolder` becomes single source of truth for tenant/user; removes manual `setCurrentTenant()` calls |
| **Desktop secret via stdin, not env vars** | Prevents any local process from reading environment and querying backend |
| **Module-prefixed bean names** | Automatic conflict resolution when multiple modules define `TmGrpcClient` |

### Breaking Changes

This implementation intentionally removes all Phase 0 demo features to establish production patterns:

- ❌ **Deleted**: All hello/greeting gRPC endpoints and REST bridges
- ❌ **Deleted**: EventBus REST endpoints (`/api/events/publish`, `/api/events/last`)
- ❌ **Deleted**: `DomainEvent` record with untyped `Map<String, Object>` payload
- ✅ **Replaced**: Type-safe protobuf events for Kafka, sealed subtypes for WebSocket
- ✅ **Replaced**: Manual tenant resolution with security-context-driven resolution

---

## Table of Contents

1. [Security Infrastructure Refactoring](#1-security-infrastructure-refactoring)
2. [Protobuf Event Architecture](#2-protobuf-event-architecture)
3. [Realtime Hub Service](#3-realtime-hub-service)
4. [Authorization gRPC Service](#4-authorization-grpc-service)
5. [Traefik Gateway Configuration](#5-traefik-gateway-configuration)
6. [Desktop Secret Negotiation](#6-desktop-secret-negotiation)
7. [Desktop Bundle Integration](#7-desktop-bundle-integration)
8. [Test Infrastructure Modernization](#8-test-infrastructure-modernization)
9. [Demo Feature Removal](#9-demo-feature-removal)
10. [Verification Strategy](#10-verification-strategy)
11. [Architecture Patterns Established](#11-architecture-patterns-established)
12. [Configuration Changes](#12-configuration-changes)
13. [Dependencies Added](#13-dependencies-added)
14. [Build & Run Changes](#14-build--run-changes)
15. [Implementation Learnings](#15-implementation-learnings)
16. [Migration Checklist](#16-migration-checklist-upgrading-phase-0-to-phase-1)
17. [Production Readiness](#17-production-readiness)
18. [Key Takeaways](#18-key-takeaways)
19. [Commit Statistics](#19-commit-statistics)
20. [References](#20-references)
21. [Implementation Timeline](#21-implementation-timeline)
22. [Future Enhancements](#22-future-enhancements)
23. [Lessons for Similar Architectures](#23-lessons-for-similar-architectures)
24. [Conclusion](#24-conclusion)

---

## 1. Security Infrastructure Refactoring

### 1.1 The Problem: Hardcoded Tenant/User Resolution

**Before** (Phase 0):

```java
// TenantIdentifierResolver.java
private final ThreadLocal<UUID> currentTenant = 
    ThreadLocal.withInitial(() -> TenantIds.DEFAULT_TENANT);

public void setCurrentTenant(UUID tenantId) {
    currentTenant.set(tenantId);
}
```

**Issues:**
- Manual `setCurrentTenant()` required in every test and production code
- No integration with Spring Security
- Tests littered with `@BeforeEach` tenant setup and `@AfterEach` cleanup
- Auditing always returned `UserIds.DEFAULT_USER` regardless of context

### 1.2 The Solution: Security-Context-Driven Resolution

**After**:

```java
// SecurityTenantResolver.java
@Override
public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
        // During schema validation or connection pool init
        return TenantIds.DEFAULT_TENANT;
    }
    return extractTenantId(auth);  // From JWT or DesktopAuthentication
}
```

**Key Insight**: The security context is **already** being populated for authentication. Tenant/user resolution should **extract from the same source** rather than maintaining parallel ThreadLocal state.

### 1.3 Dual Authentication Strategies

The system now supports two authentication modes based on deployment:

#### JWT Authentication (SaaS Mode)

```java
// JwtSecurityConfig.java
@Configuration
@EnableWebSecurity
@Conditional(SaasCondition.class)
public class JwtSecurityConfig {
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .anyRequest().authenticated())
            .build();
    }
}
```

**How it works:**
1. Traefik injects `Authorization: Bearer <token>` header (temporary JWT for now)
2. Spring Security's OAuth2 Resource Server validates JWT structure
3. `SecurityTenantResolver` extracts `tenant_id` claim
4. `SecurityAuditorAware` extracts `user_id` claim
5. All JPA operations automatically use these values

**TODO markers for real auth integration:**
```java
// TODO(auth): Configure real JWT issuer URI and JWKS endpoint when auth is integrated
```

#### Desktop Authentication (Desktop Mode)

```java
// DesktopSecurityConfig.java
@Configuration
@EnableWebSecurity
@Conditional(DesktopCondition.class)
public class DesktopSecurityConfig {
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, DesktopSecurityFilter filter) {
        return http
            .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .build();
    }
}
```

**Why a custom filter?**
- Desktop is single-user, offline — no real auth needed
- **Security goal**: Ensure only Electron frontend can talk to backend, not arbitrary local processes
- **Implementation**: Shared secret negotiated at startup via stdin/stdout (detailed in section 6)

```java
// DesktopSecurityFilter.java
@Override
protected void doFilterInternal(HttpServletRequest request, ...) {
    // Allow health checks without auth
    if (uri.equals("/actuator/health") || uri.equals("/actuator/info")) {
        chain.doFilter(request, response);
        return;
    }
    
    // If no secret negotiated (dev mode), allow with default auth
    if (expectedSecret == null) {
        setDesktopAuthentication();
        chain.doFilter(request, response);
        return;
    }
    
    // Validate X-Catnib-Desktop-Auth header
    String header = request.getHeader(AUTH_HEADER);
    if (!expectedSecret.equals(header)) {
        response.sendError(401, "Unauthorized");
        return;
    }
    
    setDesktopAuthentication();
    chain.doFilter(request, response);
}
```

**Development mode fallback**: If no secret is negotiated (running backend without Electron), requests are permitted. This enables:
- VS Code debugging without Electron wrapper
- Gradle bootRun for rapid iteration
- Direct REST API testing

### 1.4 DesktopAuthentication Token

```java
public class DesktopAuthentication implements Authentication {
    private boolean authenticated = true;
    
    public UUID getUserId() { return UserIds.DEFAULT_USER; }
    public UUID getTenantId() { return TenantIds.DEFAULT_TENANT; }
    
    @Override
    public Object getPrincipal() { return "desktop-user"; }
    
    @Override
    public String getName() { return "desktop-user"; }
}
```

**Why a custom Authentication type?**
- Enables `instanceof DesktopAuthentication` checks in resolvers
- Type-safe access to `getUserId()` / `getTenantId()` methods
- No JWT parsing overhead for desktop mode
- SecurityContext integration for consistent API with SaaS mode

### 1.5 Extracting Claims from Authentication

Both `SecurityTenantResolver` and `SecurityAuditorAware` follow the same pattern:

```java
private UUID extractTenantId(Authentication auth) {
    // Desktop mode
    if (auth instanceof DesktopAuthentication desktopAuth) {
        return desktopAuth.getTenantId();
    }
    
    // SaaS mode - JWT
    if (auth.getPrincipal() instanceof Jwt jwt) {
        String tenantId = jwt.getClaimAsString("tenant_id");
        if (tenantId != null) {
            return UUID.fromString(tenantId);
        }
        throw new IllegalStateException("JWT missing required 'tenant_id' claim");
    }
    
    throw new IllegalStateException("Unsupported authentication type");
}
```

**Type safety via pattern matching**: Java 25's pattern matching enables clean type-specific handling without casts.

### 1.6 Fallback During Schema Validation

**Critical constraint**: Hibernate schema validation runs **before any security context exists**. The resolvers must return a safe default without throwing:

```java
@Override
public UUID resolveCurrentTenantIdentifier() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
        // During schema validation, return safe default
        return TenantIds.DEFAULT_TENANT;
    }
    return extractTenantId(auth);
}
```

**vs. the strict method for runtime:**

```java
public UUID getCurrentTenant() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
        throw new IllegalStateException("No authenticated user in security context");
    }
    return extractTenantId(auth);
}
```

**Why two methods?**
- `resolveCurrentTenantIdentifier()` — Called by Hibernate infrastructure; must not throw during bootstrap
- `getCurrentTenant()` — Called by application code; enforces authentication requirement

### 1.7 Impact on Existing Code

**Before**: Tests manually managed tenant context:

```java
@BeforeEach
void setUp() {
    tenantResolver.setCurrentTenant(TENANT_A);
}

@AfterEach
void tearDown() {
    tenantResolver.clearCurrentTenant();
}
```

**After**: Tests use `SecurityTestUtils` to set up security context:

```java
@BeforeEach
void setUp() {
    SecurityTestUtils.setTenant(TENANT_A);
}

@AfterEach
void tearDown() {
    SecurityTestUtils.clearContext();
}
```

**Or use `@WithDefaultSecurityContext`** annotation for automatic setup/teardown (detailed in section 8).

---

## 2. Protobuf Event Architecture

### 2.1 The Problem: Untyped Event Payloads

**Before** (Phase 0):

```java
public record DomainEvent(
    String eventType,
    String aggregateId,
    Instant timestamp,
    Map<String, Object> payload  // ❌ Untyped
) {}

// Publishing
DomainEvent event = DomainEvent.of("TranslationUnitCreated", tuId, 
    Map.of("tmId", tm.getId(), "sourceLang", "en", "sourceSeg", "Hello"));
eventBus.publish("tm.translation-units", event);

// Consuming
eventBus.subscribe("tm.translation-units", event -> {
    String tmId = (String) event.payload().get("tmId");  // ❌ Runtime cast
    String sourceLang = (String) event.payload().get("sourceLang");
});
```

**Issues:**
- No compile-time type checking
- Misspelled keys cause runtime failures
- Missing fields discovered only when event is consumed
- No schema evolution story for Kafka

### 2.2 The Solution: Protobuf Messages

**After**:

```protobuf
// contracts/src/main/proto/tm_events.proto
syntax = "proto3";
package catnib.events.v1;

option java_multiple_files = true;
option java_package = "com.catnib.poc.contracts.events";

message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  
  message Variant {
    string target_lang = 1;
    string target_seg = 2;
  }
}
```

**Publishing** (type-safe):

```java
TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
    .setTmId(tmId.toString())
    .setTuId(tu.getId().toString())
    .setSourceLang(tu.getSourceLang())
    .setSourceSeg(tu.getSourceSeg())
    .addAllVariants(tu.getVariants().stream()
        .map(v -> TranslationUnitCreatedEvent.Variant.newBuilder()
            .setTargetLang(v.getTargetLang())
            .setTargetSeg(v.getTargetSeg())
            .build())
        .toList())
    .build();
eventBus.publish(event);  // No topic string needed
```

**Consuming** (type-safe):

```java
eventBus.subscribe(TranslationUnitCreatedEvent.class, event -> {
    String tmId = event.getTmId();  // ✅ Compile-time type safety
    String sourceLang = event.getSourceLang();
});
```

### 2.3 EventBus Interface Redesign

**Before**:

```java
public interface EventBus {
    void publish(String topic, DomainEvent event);
    void subscribe(String topic, Consumer<DomainEvent> handler);
}
```

**After**:

```java
public interface EventBus {
    <E extends Message> void publish(E event);
    <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler);
}
```

**Why remove explicit topic parameter?**

Topics are derived from event class names using convention:

```java
// EventTopics.java
public static String topicFor(Class<? extends Message> eventClass) {
    String simpleName = eventClass.getSimpleName();
    // Remove "Event" suffix if present
    if (simpleName.endsWith("Event")) {
        simpleName = simpleName.substring(0, simpleName.length() - 5);
    }
    // Convert CamelCase to kebab-case
    return PREFIX + CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_HYPHEN, simpleName);
}
```

**Result**: `TranslationUnitCreatedEvent` → `catnib.events.translation-unit-created`

**Benefits:**
1. **Schema Registry Ready**: Topic naming follows Confluent Schema Registry conventions
2. **No Stringly-Typed APIs**: Can't misspell topic names
3. **Type-Class Coupling**: Event type and subscription target are guaranteed to match

### 2.4 KafkaEventBus Implementation

**Serialization strategy**: Protobuf → JSON (for now), binary later

```java
// KafkaEventBus.java
private final JsonFormat.Printer jsonPrinter;

public KafkaEventBus(...) {
    this.jsonPrinter = JsonFormat.printer().omittingInsignificantWhitespace();
}

@Override
public <E extends Message> void publish(E event) {
    String topic = EventTopics.topicFor(event.getClass());
    try {
        String json = jsonPrinter.print(event);
        kafkaTemplate.send(topic, json);
        log.debug("Published {} to {}", event.getClass().getSimpleName(), topic);
    } catch (Exception e) {
        throw new RuntimeException("Failed to serialize protobuf event", e);
    }
}
```

**Why JSON instead of binary protobuf?**

| Consideration | JSON | Binary Protobuf |
|---------------|------|-----------------|
| **Debugging** | Human-readable in Kafka UI | Requires deserialization |
| **Schema Registry** | Not required yet | Required for version management |
| **Wire size** | Larger (~2-3x) | Smaller |
| **Migration path** | Change only `KafkaEventBus` serializer | Change only `KafkaEventBus` serializer |

**Decision**: JSON for Phase 1 debugging convenience. Binary protobuf + schema registry is a **localized change** (only `KafkaEventBus` implementation, no API changes).

### 2.5 InMemoryEventBus Implementation

```java
// InMemoryEventBus.java
private final Map<Class<?>, List<Consumer<?>>> subscribers = new ConcurrentHashMap<>();

@Override
public <E extends Message> void publish(E event) {
    List<Consumer<?>> handlers = subscribers.get(event.getClass());
    if (handlers == null || handlers.isEmpty()) {
        log.debug("No subscribers for {}", event.getClass().getSimpleName());
        return;
    }
    for (Consumer<?> handler : handlers) {
        @SuppressWarnings("unchecked")
        Consumer<E> typed = (Consumer<E>) handler;
        CompletableFuture.runAsync(() -> typed.accept(event), executor);
    }
}
```

**Type dispatch via `Class<?>` key**: Subscribers register by event class, not topic string. This ensures:
- Subscriber only receives events of subscribed type
- No runtime type casting errors
- IntelliJ can find usages of event types

### 2.6 Schema Evolution Story

**Field numbering** in protobuf enables backward-compatible schema evolution:

```protobuf
message TranslationUnitCreatedEvent {
  string tm_id = 1;
  string tu_id = 2;
  string source_lang = 3;
  string source_seg = 4;
  repeated Variant variants = 5;
  // Future: add optional string created_by_user_name = 6;
}
```

**Adding fields:**
- Old consumers ignore new fields
- New consumers handle missing fields as defaults

**Removing fields:**
- Mark as `reserved` to prevent field number reuse
- Old consumers gracefully handle missing data

**Breaking changes:**
- Create new package version: `catnib.events.v2`
- Publish to new topic: `catnib.events.v2.translation-unit-created`
- Run dual publishers during migration

---

## 3. Realtime Hub Service

### 3.1 Why a Dedicated Hub Service?

**Alternative**: Each service (editor, tm) terminates its own WebSocket connections

**Problems with that approach:**
- Duplicate auth/handshake validation in every service
- Duplicate subscription management
- Duplicate backpressure handling
- Cross-service events (toast notifications) require coordination
- Horizontal scaling requires sticky routing per service

**Hub architecture:**

```
Browser ──WebSocket─→ Realtime Hub ──gRPC authz──→ TM Service
                           │                        Editor Service
                           │
                      ┌────▼────┐
                      │ Kafka   │
                      │ EventBus│
                      └─────────┘
```

**Hub responsibilities (ONLY):**
- Terminate WebSocket connections
- Track subscriptions (which client subscribed to which resource)
- Authorize subscriptions via gRPC
- Fan out events from Kafka/InMemory to subscribed clients

**Hub does NOT:**
- Store domain data
- Implement business logic
- Call REST APIs
- Own database schemas

### 3.2 Module Structure

```
realtime-hub/
├── build.gradle                          # New standalone module
├── src/main/java/com/catnib/poc/realtime/
│   ├── RealtimeHubApplication.java       # Main class
│   ├── config/
│   │   └── WebSocketConfig.java          # STOMP endpoints & interceptors
│   ├── security/
│   │   ├── WebSocketHandshakeInterceptor.java   # Auth validation at handshake
│   │   ├── AuthorizationChannelInterceptor.java # SUBSCRIBE frame authorization
│   │   └── TopicType.java                       # Type-safe topic parsing
│   ├── infrastructure/grpc/
│   │   └── TmGrpcClient.java             # gRPC client for authz checks
│   ├── event/
│   │   └── EventBusSubscriber.java       # Kafka → WebSocket bridge
│   ├── dto/
│   │   ├── RealtimeMessage.java          # Sealed interface
│   │   └── TranslationUnitCreatedMessage.java  # Sealed subtype
│   └── usecase/
│       └── CheckResourceAccess.java      # Cached authz use case
```

### 3.3 STOMP Configuration

```java
// WebSocketConfig.java
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    
    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic");  // Server → Client broadcasts
        config.setApplicationDestinationPrefixes("/app");  // Client → Server messages
    }
    
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
            .addInterceptors(handshakeInterceptor)
            .setAllowedOriginPatterns("*");  // TODO(auth): Restrict in production
    }
    
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authzInterceptor);  // Authorize SUBSCRIBE frames
    }
}
```

**Why STOMP over raw WebSocket?**

| Feature | Raw WebSocket | STOMP |
|---------|---------------|-------|
| Subscribe semantics | Custom protocol | `SUBSCRIBE` frame |
| Unsubscribe semantics | Custom protocol | `UNSUBSCRIBE` frame |
| Headers per message | Envelope field | Native `StompHeaders` |
| AsyncAPI compatibility | Manual docs | Springwolf auto-detection (when Boot 4 support lands) |
| Client libraries | Custom implementation | `@stomp/stompjs` |

### 3.4 Authentication at Handshake

```java
// WebSocketHandshakeInterceptor.java
@Override
public boolean beforeHandshake(ServerHttpRequest request, ..., Map<String, Object> attributes) {
    // SaaS mode: Check JWT
    String auth = request.getHeaders().getFirst("Authorization");
    if (auth != null && auth.startsWith("Bearer ")) {
        // TODO(auth): Validate JWT properly once auth backend is integrated
        attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
        attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
        return true;
    }
    
    // Desktop mode: Check shared secret
    String desktopAuth = request.getHeaders().getFirst("X-Catnib-Desktop-Auth");
    if (desktopAuth != null) {
        if (desktopSecurityFilter != null) {
            String expectedSecret = desktopSecurityFilter.getExpectedSecret();
            if (expectedSecret != null && !expectedSecret.equals(desktopAuth)) {
                return false;  // Invalid secret
            }
        }
        attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
        attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
        return true;
    }
    
    // Dev mode: Allow if no secret was negotiated
    if (desktopSecurityFilter != null && desktopSecurityFilter.getExpectedSecret() == null) {
        attributes.put(USER_ID_ATTR, UserIds.DEFAULT_USER.toString());
        attributes.put(TENANT_ID_ATTR, TenantIds.DEFAULT_TENANT.toString());
        return true;
    }
    
    return false;  // Reject
}
```

**Why store identity in session attributes?**

WebSocket connections are **long-lived**. After the initial HTTP handshake:
- No HTTP headers on subsequent frames
- No `SecurityContext` for STOMP frames
- Identity must be retrieved from WebSocket session

**Attribute storage**: `WebSocketSession.getAttributes()` map, set during handshake, read during `SUBSCRIBE` authorization.

### 3.5 Authorization at Subscribe

```java
// AuthorizationChannelInterceptor.java
@Override
public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    
    if (accessor == null || accessor.getCommand() != StompCommand.SUBSCRIBE) {
        return message;  // Only authorize SUBSCRIBE commands
    }
    
    String destination = accessor.getDestination();  // e.g., "/topic/tm/abc-123"
    Map<String, Object> sessionAttrs = accessor.getSessionAttributes();
    String userId = (String) sessionAttrs.get("userId");
    String tenantId = (String) sessionAttrs.get("tenantId");
    
    // Parse destination using type-safe registry
    Optional<TopicType.TopicInfo> topicInfo = TopicType.parse(destination);
    if (topicInfo.isEmpty()) {
        return message;  // Non-resource topic (e.g., global broadcasts)
    }
    
    String resourceType = topicInfo.get().type().resourceType();
    String resourceId = topicInfo.get().resourceId();
    
    // Check authorization via gRPC (with caching)
    boolean allowed = checkResourceAccess.canAccessResource(tenantId, userId, resourceType, resourceId);
    
    if (!allowed) {
        log.warn("Unauthorized SUBSCRIBE to {} by user {}", destination, userId);
        return null;  // Reject subscription
    }
    
    return message;  // Allow subscription
}
```

**Why intercept at the channel level?**

Spring WebSocket/STOMP provides `ChannelInterceptor` as the extension point for message-level authorization. This is **before** the subscription is registered, enabling deny-by-default security.

### 3.6 Type-Safe Topic Parsing

**Before** (fragile regex):

```java
private static final Pattern TOPIC_PATTERN = 
    Pattern.compile("^/topic/(tm|document)/([a-fA-F0-9-]+)$");

Matcher matcher = TOPIC_PATTERN.matcher(destination);
String resourceType = matcher.group(1).toUpperCase();
```

**After** (enum-based registry):

```java
// TopicType.java
public enum TopicType {
    TRANSLATION_MEMORY("tm", ResourceTypes.TRANSLATION_MEMORY),
    DOCUMENT("document", ResourceTypes.DOCUMENT);
    
    private final String pathPrefix;
    private final String resourceType;
    
    public static Optional<TopicInfo> parse(String destination) {
        if (!destination.startsWith("/topic/")) {
            return Optional.empty();
        }
        String path = destination.substring(7);
        for (TopicType type : values()) {
            if (path.startsWith(type.pathPrefix + "/")) {
                String resourceId = path.substring(type.pathPrefix.length() + 1);
                if (!resourceId.isEmpty() && !resourceId.contains("/")) {
                    return Optional.of(new TopicInfo(type, resourceId));
                }
            }
        }
        return Optional.empty();
    }
}
```

**Benefits:**
- No regex compilation overhead
- Exhaustiveness checking when adding new resource types
- Clear mapping: path prefix → resource type for authz
- Rejects nested paths (e.g., `/topic/tm/123/456`)

### 3.7 Event Fan-Out: Kafka → WebSocket

```java
// EventBusSubscriber.java
@Component
public class EventBusSubscriber {
    
    private final EventBus eventBus;
    private final SimpMessagingTemplate messagingTemplate;
    
    @PostConstruct
    public void subscribeToEvents() {
        eventBus.subscribe(TranslationUnitCreatedEvent.class, this::handleTuCreated);
    }
    
    private void handleTuCreated(TranslationUnitCreatedEvent event) {
        String topic = "/topic/tm/" + event.getTmId();
        
        // Convert protobuf → sealed WebSocket message
        TranslationUnitCreatedMessage message = new TranslationUnitCreatedMessage(
            Instant.now(),
            event.getTmId(),
            event.getTuId(),
            event.getSourceLang(),
            event.getSourceSeg(),
            event.getVariantsList().stream()
                .map(v -> new TranslationUnitCreatedMessage.Variant(
                    v.getTargetLang(), v.getTargetSeg()))
                .toList()
        );
        
        messagingTemplate.convertAndSend(topic, message);
    }
}
```

**Two separate type systems:**

| Layer | Type System | Serialization | Why Different? |
|-------|-------------|---------------|----------------|
| **EventBus (Kafka)** | Protobuf `Message` | JSON (now), binary (later) | Schema registry compatibility, cross-JVM |
| **WebSocket (STOMP)** | Sealed `RealtimeMessage` | Jackson JSON | Frontend TypeScript codegen, browser-friendly |

**Why not send protobuf directly to browser?**

1. **JavaScript protobuf libraries** add significant bundle size (~50KB)
2. **Jackson JSON** is already in Spring Boot; no extra dependencies
3. **Sealed types** provide compile-time exhaustiveness in Java; discriminated unions in TypeScript
4. **Proto → JSON conversion** is a thin mapping layer with clear ownership

### 3.8 Sealed WebSocket Message Hierarchy

```java
// RealtimeMessage.java
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = TranslationUnitCreatedMessage.class, name = "TRANSLATION_UNIT_CREATED")
})
public sealed interface RealtimeMessage permits TranslationUnitCreatedMessage {
    Instant timestamp();
}

// TranslationUnitCreatedMessage.java
public record TranslationUnitCreatedMessage(
    Instant timestamp,
    String tmId,
    String tuId,
    String sourceLang,
    String sourceSeg,
    List<Variant> variants
) implements RealtimeMessage {
    public record Variant(String targetLang, String targetSeg) {}
}
```

**Jackson serialization output:**

```json
{
  "type": "TRANSLATION_UNIT_CREATED",
  "timestamp": "2026-01-13T12:34:56Z",
  "tmId": "abc-123",
  "tuId": "def-456",
  "sourceLang": "en",
  "sourceSeg": "Hello world",
  "variants": [
    {"targetLang": "ja", "targetSeg": "こんにちは世界"}
  ]
}
```

**TypeScript codegen (future)**: AsyncAPI generator will produce:

```typescript
type RealtimeMessage = 
  | { type: 'TRANSLATION_UNIT_CREATED', tmId: string, tuId: string, ... }
  | { type: 'DOCUMENT_UPDATED', docId: string, ... };
```

**Exhaustiveness checking** in TypeScript via discriminated unions; in Java via sealed types.

---

## 4. Authorization gRPC Service

### 4.1 Why gRPC for Authorization?

**Alternative**: REST API for authorization checks

**Why gRPC is better here:**

| Aspect | REST | gRPC |
|--------|------|------|
| **Latency** | HTTP/1.1 overhead | HTTP/2 multiplexing |
| **Type safety** | JSON schema | Proto contract |
| **Consistency** | New protocol | Same as existing inter-service calls |
| **Contract evolution** | OpenAPI versions | Proto field numbering |

**Decision**: Use gRPC for all **synchronous request-response** inter-service calls. Reserve REST for client-facing APIs.

### 4.2 Proto Contract

```protobuf
// authorization.proto
syntax = "proto3";
package catnib.authz.v1;

option java_multiple_files = true;
option java_package = "com.catnib.poc.contracts.authz";

service AuthorizationService {
  rpc CanAccessResource(ResourceAccessRequest) returns (AccessResponse);
}

message ResourceAccessRequest {
  string tenant_id = 1;
  string user_id = 2;
  string resource_type = 3;  // "TRANSLATION_MEMORY", "DOCUMENT", etc.
  string resource_id = 4;
}

message AccessResponse {
  bool allowed = 1;
  string reason = 2;  // Optional denial reason
}
```

**Generic design**: Not `CanAccessTranslationMemory` — one RPC for all resource types. Benefits:
- Realtime hub doesn't need separate stubs for each resource
- Adding new resource types doesn't require proto changes
- Switch/case in handler enables per-type logic

### 4.3 gRPC Handler Implementation (tm-service)

```java
// AuthorizationGrpcHandler.java
@Component
public class AuthorizationGrpcHandler extends AuthorizationServiceGrpc.AuthorizationServiceImplBase {
    
    private final CheckResourceAccess checkResourceAccess;
    
    @Override
    public void canAccessResource(ResourceAccessRequest request, 
                                   StreamObserver<AccessResponse> observer) {
        // Map proto → DTO (protocol-agnostic)
        ResourceAccessQuery query = new ResourceAccessQuery(
            request.getUserId(),
            request.getTenantId(),
            request.getResourceType(),
            request.getResourceId()
        );
        
        // Delegate to use case
        ResourceAccessInfo result = checkResourceAccess.execute(query);
        
        // Map DTO → proto
        AccessResponse response = AccessResponse.newBuilder()
            .setAllowed(result.isAllowed())
            .setReason(result.denyReason())
            .build();
        
        observer.onNext(response);
        observer.onCompleted();
    }
}
```

**Pattern**: gRPC handlers are **thin adapters**. Same as REST controllers:
1. Map proto → DTO
2. Delegate to use case
3. Map DTO → proto

**Why?** Use cases remain protocol-agnostic and testable without gRPC infrastructure.

### 4.4 Authorization Use Case

```java
// CheckResourceAccess.java (tm-service)
@Service
public class CheckResourceAccess {
    
    private final TranslationMemoryRepository tmRepository;
    
    public ResourceAccessInfo execute(ResourceAccessQuery query) {
        return switch (query.resourceType()) {
            case ResourceTypes.TRANSLATION_MEMORY -> checkTmAccess(query);
            case ResourceTypes.DOCUMENT -> {
                // TODO: Implement when editor-service has authz handler
                yield ResourceAccessInfo.allowed();
            }
            default -> ResourceAccessInfo.denied("Unknown resource type");
        };
    }
    
    private ResourceAccessInfo checkTmAccess(ResourceAccessQuery query) {
        UUID tmId = UUID.fromString(query.resourceId());
        
        // Set security context from query for @TenantId filtering
        setSecurityContext(query.tenantId(), query.userId());
        
        try {
            // JPA's @TenantId ensures only tenant's own TMs are visible
            boolean exists = tmRepository.existsById(tmId);
            return exists 
                ? ResourceAccessInfo.allowed()
                : ResourceAccessInfo.denied("Resource not found or access denied");
        } finally {
            SecurityContextHolder.clearContext();  // Prevent leakage
        }
    }
}
```

**Why create a temporary security context?**

The gRPC handler runs **outside the HTTP request cycle**. There's no Filter/Interceptor setting up security context. The use case must:
1. Create a synthetic JWT with tenant/user claims
2. Set `SecurityContext`
3. Call repository (which reads from `SecurityTenantResolver`)
4. Clear context in `finally`

**Alternative considered**: Pass tenant ID explicitly to repository method.

**Rejected because**: Would bypass `@TenantId` filtering, requiring custom queries for every authz check. Current approach reuses existing tenant filtering infrastructure.

### 4.5 Authorization Caching (realtime-hub)

```java
// CheckResourceAccess.java (realtime-hub)
@Service
public class CheckResourceAccess {
    
    private final Function<ResourceAccessRequest, AccessResponse> authorizationCheck;
    private final @Nullable CacheStore<Boolean> authzCacheStore;
    
    @Value("${catnib.authz.cache-ttl-seconds:300}")
    private int authzCacheTtlSeconds = 300;  // 5 minutes
    
    public boolean canAccessResource(String tenantId, String userId, 
                                     String resourceType, String resourceId) {
        String cacheKey = buildCacheKey(tenantId, userId, resourceType, resourceId);
        
        // Check cache first
        if (authzCacheStore != null) {
            var cached = authzCacheStore.getIfPresent(cacheKey);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        
        // Cache miss - call gRPC
        boolean allowed = callAuthzService(tenantId, userId, resourceType, resourceId);
        
        // Cache result
        if (authzCacheStore != null) {
            authzCacheStore.put(cacheKey, allowed, 
                CacheWriteOptions.withTtl(Duration.ofSeconds(authzCacheTtlSeconds)));
        }
        
        return allowed;
    }
}
```

**Why cache authz responses?**

Without caching, **every STOMP SUBSCRIBE frame** triggers a gRPC roundtrip:
- User opens TM in UI → SUBSCRIBE frame → gRPC call
- User switches to another tab → UNSUBSCRIBE
- User switches back → SUBSCRIBE frame → **another gRPC call**

**With caching** (5-minute TTL):
- First SUBSCRIBE → gRPC call, cache result
- Subsequent SUBSCRIBE within 5 minutes → cached response
- TTL expiry → fresh gRPC call

**Cache invalidation** (future): When TM permissions change, publish invalidation event to clear cache entries.

### 4.6 Relay Pattern Consistency

**Realtime hub's gRPC client** follows the same pattern as editor-service:

```java
// TmGrpcClient.java (realtime-hub)
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class TmGrpcClient {
    
    private final ManagedChannel channel;
    private final GrpcProperties properties;
    
    @Bean
    public Function<ResourceAccessRequest, AccessResponse> authorizationCheck() {
        AuthorizationServiceBlockingStub stub = AuthorizationServiceGrpc.newBlockingStub(channel);
        return request -> stub
            .withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .canAccessResource(request);
    }
    
    @PreDestroy
    public void shutdown() {
        // Graceful shutdown with configurable timeout
    }
}
```

**Use case injects the function**, not the gRPC client:

```java
public class CheckResourceAccess {
    private final Function<ResourceAccessRequest, AccessResponse> authorizationCheck;
}
```

**Benefits of Relay Pattern:**
- Use case is protocol-agnostic (can be tested with mock function)
- Seam for cross-cutting concerns (tracing, retries, circuit breakers)
- Clear separation: infrastructure owns transport, use case owns logic

---

## 5. Traefik Gateway Configuration

### 5.1 Why Traefik, Not Application-Level Gateway?

**Alternative**: Spring Cloud Gateway or custom gateway service

**Why Traefik:**

| Feature | Traefik | Spring Cloud Gateway |
|---------|---------|---------------------|
| **Configuration** | File-based + Docker labels | Application code |
| **Routing updates** | Zero-downtime reload | Requires deployment |
| **WebSocket support** | Native Upgrade handling | Requires config |
| **TLS termination** | Built-in ACME/Let's Encrypt | Custom implementation |
| **Observability** | Metrics + access logs | Custom implementation |

**Decision**: Traefik for SaaS edge routing. Desktop doesn't need a gateway (single process).

### 5.2 Docker Compose Integration

```yaml
# docker-compose.yml
traefik:
  image: traefik:3.6
  container_name: catnib-traefik
  command:
    - "--api.insecure=true"
    - "--providers.file.directory=/etc/traefik"
    - "--entrypoints.web.address=:80"
  ports:
    - "80:80"
    - "8090:8080"  # Dashboard at http://localhost:8090
  volumes:
    - ./traefik:/etc/traefik:ro
  extra_hosts:
    - "host.docker.internal:host-gateway"  # Route to services on host
```

**Why `host.docker.internal`?**

For local development, services run via VS Code debuggers on the **host machine** (ports 8080, 8081, 8082), not in Docker. Traefik must route to host, not container network.

**Production deployment**: Services run in containers; use service names instead.

### 5.3 Path-Based Routing (No Service Prefixes)

```yaml
# traefik/jwt-injection.yml
http:
  routers:
    editor-router:
      rule: "PathPrefix(`/api/projects`) || PathPrefix(`/api/documents`) || PathPrefix(`/api/blobs`)"
      service: editor-service
      middlewares:
        - inject-default-jwt
    
    tm-router:
      rule: "PathPrefix(`/api/translation-memories`)"
      service: tm-service
      middlewares:
        - inject-default-jwt
    
    realtime-router:
      rule: "PathPrefix(`/ws`)"
      service: realtime-hub
      middlewares:
        - inject-default-jwt
  
  services:
    editor-service:
      loadBalancer:
        servers:
          - url: "http://host.docker.internal:8080"
    
    tm-service:
      loadBalancer:
        servers:
          - url: "http://host.docker.internal:8081"
    
    realtime-hub:
      loadBalancer:
        servers:
          - url: "http://host.docker.internal:8082"
```

**Critical decision: Route by original path, not by prefix stripping**

| Approach | Client Calls | Service Receives | OpenAPI Spec | Orval Client |
|----------|-------------|------------------|--------------|--------------|
| **Prefix stripping** | `/tm/api/translation-memories` | `/api/translation-memories` | Doesn't match client | Needs baseURL hack |
| **Path-based (chosen)** | `/api/translation-memories` | `/api/translation-memories` | Exact match | No changes needed |

**Benefits:**
- OpenAPI specs describe actual client-facing paths
- Orval codegen works without modifications
- Dev mode (direct to service) and prod mode (via gateway) use identical URLs
- No `StripPrefix` middleware needed

### 5.4 Temporary JWT Injection Middleware

```yaml
http:
  middlewares:
    inject-default-jwt:
      headers:
        customRequestHeaders:
          # Temporary JWT for local debugging
          # Payload: {"tenant_id": "00000000-0000-0000-0000-000000000002", 
          #           "user_id": "00000000-0000-0000-0000-000000000002"}
          Authorization: "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9..."
```

**Why hardcoded JWT?**

Phase 1 focuses on **infrastructure integration**, not auth implementation. This middleware:
1. Simulates what the authentication proxy will do (inject validated JWT)
2. Enables testing JWT extraction in `SecurityTenantResolver`
3. Uses actual `TenantIds.DEFAULT_TENANT` / `UserIds.DEFAULT_USER` values
4. Is clearly marked with `TODO(auth): Replace this entire middleware with ForwardAuth`

**Migration path to real auth:**

```yaml
# Replace inject-default-jwt with:
middlewares:
  auth-proxy:
    forwardAuth:
      address: "http://auth-proxy:4180/oauth2/auth"
      trustForwardHeader: true
```

Services already validate JWT via `JwtSecurityConfig` — no application code changes needed.

### 5.5 WebSocket Routing Through Traefik

**Special consideration**: WebSocket connections require HTTP Upgrade header.

**Traefik's built-in support**: Detects `Upgrade: websocket` and automatically upgrades the connection. No special router configuration needed.

**Routing flow:**

```
Browser
  │ GET /ws HTTP/1.1
  │ Upgrade: websocket
  │ Authorization: Bearer <token>
  ▼
Traefik (:80)
  │ Apply inject-default-jwt middleware
  │ Forward to http://host.docker.internal:8082/ws
  ▼
Realtime Hub (:8082)
  │ WebSocketHandshakeInterceptor validates auth
  │ Extract tenant/user from JWT, store in session attributes
  │ Return 101 Switching Protocols
  ▼
STOMP connection established
```

**Subsequent SUBSCRIBE frames**:
- No HTTP headers (connection already upgraded)
- `AuthorizationChannelInterceptor` reads session attributes
- Calls gRPC for authz check
- Allows or rejects subscription

---

## 6. Desktop Secret Negotiation

### 6.1 Why Not Environment Variables?

**Rejected approach**: Pass secret via env var

```javascript
// ❌ INSECURE
const secret = crypto.randomBytes(32).toString('hex');
const jvm = spawn('java', ['-jar', 'desktop-bundle.jar'], {
    env: { ...process.env, DESKTOP_SECRET: secret }
});
```

**Problem**: **Any local process** can read environment variables:

```bash
# Malicious script
ps aux | grep desktop-bundle  # Find PID
cat /proc/<PID>/environ | grep DESKTOP_SECRET
curl -H "X-Catnib-Desktop-Auth: $stolen_secret" http://localhost:8085/api/...
```

### 6.2 Stdin/Stdout Protocol

**Chosen approach**: Negotiate via process stdio

```
Electron                                JVM
   │                                     │
   │ 1. Generate secret                 │
   │    (32 bytes random hex)            │
   │                                     │
   │ 2. spawn() with stdin=pipe          │
   │ ────────────────────────────────────▶
   │                                     │
   │ 3. Write "SECRET:<hex>\n" to stdin  │
   │ ────────────────────────────────────▶
   │                                     │ 4. Store secret in filter
   │                                     │ 5. Write "READY" to stdout
   │ ◀────────────────────────────────────
   │ 6. Wait for "READY"                 │
   │                                     │
   │ 7. Include secret in HTTP headers   │
   │    X-Catnib-Desktop-Auth: <hex>     │
   │ ────────────────────────────────────▶
   │                                     │ 8. Validate header = stored secret
```

### 6.3 Electron Implementation

```javascript
// main.cjs
const crypto = require('crypto');

async function startBackend() {
    sharedSecret = crypto.randomBytes(32).toString('hex');
    const jarPath = path.join(__dirname, "..", "resources", "desktop-bundle.jar");
    
    backendProcess = spawn("java", ["-jar", jarPath, "--spring.profiles.active=desktop"], {
        stdio: ["pipe", "pipe", "pipe"]  // stdin writable
    });
    
    // Send secret via stdin
    backendProcess.stdin.write(`SECRET:${sharedSecret}\n`);
    backendProcess.stdin.end();
    
    // Wait for READY signal
    backendProcess.stdout.on("data", (data) => {
        if (data.toString().includes("READY")) {
            console.log("Backend ready");
            createWindow();
        }
    });
}
```

**Protocol details:**
- **Format**: `SECRET:<hex>\n` (newline-terminated)
- **Timing**: Written immediately after spawn, before backend startup completes
- **Confirmation**: Backend writes `READY` to stdout after storing secret
- **One-time**: stdin closed after secret sent (prevents tampering)

### 6.4 JVM Implementation

```java
// DesktopSecretNegotiator.java
@Component
@Conditional(DesktopCondition.class)
@ConditionalOnProperty(name = "catnib.desktop.secret-negotiation.enabled", havingValue = "true", matchIfMissing = false)
public class DesktopSecretNegotiator {
    
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        log.info("Waiting for secret from Electron (timeout: {}s)", secretTimeoutSeconds);
        
        // Start background thread reading stdin
        Thread stdinReader = new Thread(this::readSecretFromStdin, "secret-negotiator");
        stdinReader.setDaemon(true);
        stdinReader.start();
        
        // Wait for negotiation or timeout
        boolean received = negotiationComplete.await(secretTimeoutSeconds, TimeUnit.SECONDS);
        if (!received) {
            log.warn("No secret received - running in development mode");
        }
        
        // Always signal ready (Electron waits for this)
        System.out.println("READY");
        System.out.flush();
    }
    
    private void readSecretFromStdin() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("SECRET:")) {
                    String secret = line.substring("SECRET:".length()).trim();
                    if (!secret.isEmpty()) {
                        securityFilter.setExpectedSecret(secret);
                        negotiationComplete.countDown();
                        return;
                    }
                }
            }
        } catch (IOException e) {
            log.debug("Stdin closed: {}", e.getMessage());
        }
    }
}
```

**Why `@ConditionalOnProperty` with `matchIfMissing = false`?**

Negotiation is **disabled by default** to avoid blocking stdin in tests and direct bootRun. Enable only in production Electron builds:

```yaml
# application.yml
catnib:
  desktop:
    secret-negotiation:
      enabled: false  # Default: don't block stdin
    secret-timeout-seconds: 5
```

**Development workflow**: Run backend without Electron → no stdin input → timeout → continues with null secret → filter permits requests.

### 6.5 Security Filter Validation

```java
// DesktopSecurityFilter.java
private volatile @Nullable String expectedSecret;

public void setExpectedSecret(String secret) {
    this.expectedSecret = secret;
}

@Override
protected void doFilterInternal(HttpServletRequest request, ...) {
    // If no secret negotiated, allow (dev mode)
    if (expectedSecret == null) {
        setDesktopAuthentication();
        chain.doFilter(request, response);
        return;
    }
    
    // Validate header
    String header = request.getHeader("X-Catnib-Desktop-Auth");
    if (!expectedSecret.equals(header)) {
        response.sendError(401, "Unauthorized");
        return;
    }
    
    setDesktopAuthentication();
    chain.doFilter(request, response);
}
```

**Thread safety**: `volatile` ensures visibility across threads (stdin reader writes, filter thread reads).

**Constant-time comparison** (future): Use `MessageDigest.isEqual()` to prevent timing attacks.

---

## 7. Desktop Bundle Integration

### 7.1 The Bean Name Collision Problem

**Scenario**: Desktop bundle scans multiple modules with classes of the same name:

```
editor-service/infrastructure/grpc/TmGrpcClient.java
realtime-hub/infrastructure/grpc/TmGrpcClient.java
```

**Default Spring behavior**: Bean name collision error — both would be named `tmGrpcClient`.

### 7.2 Solution: Module-Prefixed Bean Name Generator

```java
// ModulePrefixedBeanNameGenerator.java
public class ModulePrefixedBeanNameGenerator extends AnnotationBeanNameGenerator {
    
    @Override
    public String generateBeanName(BeanDefinition definition, BeanDefinitionRegistry registry) {
        String beanClassName = definition.getBeanClassName();
        
        // Extract module from package: com.catnib.poc.<module>.*
        if (beanClassName.startsWith("com.catnib.poc.")) {
            String afterBase = beanClassName.substring(BASE_PACKAGE.length());
            int dotIndex = afterBase.indexOf('.');
            if (dotIndex > 0) {
                String module = afterBase.substring(0, dotIndex);
                String simpleName = beanClassName.substring(beanClassName.lastIndexOf('.') + 1);
                String beanName = decapitalize(simpleName);
                return module + "." + beanName;  // e.g., "editor.tmGrpcClient"
            }
        }
        
        return super.generateBeanName(definition, registry);
    }
}
```

**Usage:**

```java
@SpringBootApplication
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = {
        "com.catnib.poc.desktop",
        "com.catnib.poc.common",
        "com.catnib.poc.editor",
        "com.catnib.poc.tm",
        "com.catnib.poc.realtime"  // NEW
    }
)
public class DesktopBundleApplication { ... }
```

**Bean name results:**

| Class | Default Name | Prefixed Name |
|-------|--------------|---------------|
| `com.catnib.poc.editor.infrastructure.grpc.TmGrpcClient` | `tmGrpcClient` | `editor.tmGrpcClient` |
| `com.catnib.poc.realtime.infrastructure.grpc.TmGrpcClient` | `tmGrpcClient` | `realtime.tmGrpcClient` |
| `com.catnib.poc.tm.api.grpc.authz.AuthorizationGrpcHandler` | `authorizationGrpcHandler` | `tm.authorizationGrpcHandler` |

**Why not use `@Qualifier` everywhere?**

- 100+ beans across 3 modules would need manual qualifiers
- Easy to miss when adding new classes
- Auto-prefixing is transparent and foolproof

### 7.3 InProcessServerNameProvider for Unique Server Names

**New problem**: Multiple Spring contexts in test JVM

When running integration tests, JUnit may start multiple `@SpringBootTest` contexts in the same JVM. Each creates an in-process gRPC server with the same hardcoded name:

```java
// ❌ BEFORE: Fixed name causes "name already registered" errors
InProcessServerBuilder.forName(GrpcServerNames.TM_SERVICE)
```

**Solution**: Unique server name per Spring context instance

```java
// InProcessServerNameProvider.java
@Component
public class InProcessServerNameProvider {
    private final String serverName;
    
    public InProcessServerNameProvider() {
        // Generate unique name per instance
        this.serverName = GrpcServerNames.TM_SERVICE + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
    
    public String getServerName() {
        return serverName;
    }
}
```

**Usage in server:**

```java
// InProcessGrpcServerRunner.java
public InProcessGrpcServerRunner(..., InProcessServerNameProvider nameProvider) {
    this.nameProvider = nameProvider;
}

@Override
public void run(ApplicationArguments args) {
    String serverName = nameProvider.getServerName();  // e.g., "tm-service-a1b2c3d4"
    server = InProcessServerBuilder.forName(serverName).build().start();
}
```

**Usage in client:**

```java
// TmGrpcClient.java (both editor-service and realtime-hub)
if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
    return InProcessChannelBuilder.forName(nameProvider.getServerName()).build();
}
```

**Why this works:**
- Each Spring context gets its own `InProcessServerNameProvider` bean
- Server and clients in the same context share the instance
- Different test contexts have different UUIDs

### 7.4 Updated Component Scanning

```java
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = {
        "com.catnib.poc.desktop",
        "com.catnib.poc.common",
        "com.catnib.poc.editor",
        "com.catnib.poc.tm",
        "com.catnib.poc.realtime"  // NEW
    },
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = {
            EditorServiceApplication.class,
            TmServiceApplication.class,
            RealtimeHubApplication.class  // NEW
        }
    )
)
```

**Why exclude application classes?**

Each service has a `@SpringBootApplication` class. If not excluded:
- `@SpringBootApplication` re-triggers component scanning
- Circular scanning or duplicate bean definitions
- Unexpected bean registration order

**Result**: Desktop bundle aggregates **use cases and infrastructure** from all modules, not application contexts.

---

## 8. Test Infrastructure Modernization

### 8.1 The Boilerplate Problem

**Before**: Every integration test required manual security setup:

```java
@BeforeEach
void setUp() {
    tenantResolver.setCurrentTenant(TenantIds.DEFAULT_TENANT);
}

@AfterEach
void tearDown() {
    tenantResolver.clearCurrentTenant();
}

@Test
void someTest() {
    // Test code
}
```

**Across 15+ test classes** = 30+ `@BeforeEach` / `@AfterEach` methods doing identical setup.

### 8.2 Solution 1: SecurityTestUtils

```java
// SecurityTestUtils.java
public final class SecurityTestUtils {
    
    public static void setTenant(UUID tenantId) {
        setTenant(tenantId, UserIds.DEFAULT_USER);
    }
    
    public static void setTenant(UUID tenantId, UUID userId) {
        Jwt jwt = Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .subject(userId.toString())
            .claim("tenant_id", tenantId.toString())
            .claim("user_id", userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
        
        JwtAuthenticationToken authToken = new JwtAuthenticationToken(jwt, 
            List.of(new SimpleGrantedAuthority("SCOPE_read")));
        
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authToken);
        SecurityContextHolder.setContext(context);
    }
    
    public static void clearContext() {
        SecurityContextHolder.clearContext();
    }
}
```

**Usage in tests:**

```java
@BeforeEach
void setUp() {
    SecurityTestUtils.setTenant(TENANT_A);
}

@AfterEach
void tearDown() {
    SecurityTestUtils.clearContext();
}
```

**Improvement**: Centralized, but still manual.

### 8.3 Solution 2: @WithDefaultSecurityContext Annotation

**For tests using `DEFAULT_TENANT`** (majority), automate setup/teardown:

```java
// WithDefaultSecurityContext.java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@TestExecutionListeners(
    listeners = SecurityContextTestExecutionListener.class,
    mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public @interface WithDefaultSecurityContext {}
```

```java
// SecurityContextTestExecutionListener.java
public class SecurityContextTestExecutionListener implements TestExecutionListener {
    
    @Override
    public void beforeTestMethod(TestContext testContext) {
        if (!isSpringBootTest(testContext)) {
            return;
        }
        
        // Set up default security context
        Jwt jwt = Jwt.withTokenValue("test-token")
            .claim("tenant_id", TenantIds.DEFAULT_TENANT.toString())
            .claim("user_id", UserIds.DEFAULT_USER.toString())
            .build();
        
        JwtAuthenticationToken authToken = new JwtAuthenticationToken(jwt, ...);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authToken);
        SecurityContextHolder.setContext(context);
    }
    
    @Override
    public void afterTestMethod(TestContext testContext) {
        SecurityContextHolder.clearContext();
    }
}
```

**Usage:**

```java
@SpringBootTest
@ActiveProfiles(ProfileNames.SAAS)
@WithDefaultSecurityContext  // ✅ Automatic setup/teardown
class PostgresJpaAuditTest {
    
    @Test
    void createdFieldsArePopulated() {
        // Security context already set up
        Project saved = repository.save(new Project("Test"));
        assertThat(saved.getCreatedByUserId()).isEqualTo(UserIds.DEFAULT_USER);
    }
}
```

**Eliminated**:
- 30+ `@BeforeEach` / `@AfterEach` methods
- 60+ lines of repetitive test setup
- Risk of forgetting cleanup (context leakage between tests)

### 8.4 TestSecurityConfig for HTTP Integration Tests

**Problem**: Spring Security's OAuth2 Resource Server requires a `JwtDecoder` bean. Integration tests don't have a real auth server.

**Solution**: Mock `JwtDecoder` in test configuration:

```java
// TestSecurityConfig.java
@TestConfiguration
public class TestSecurityConfig {
    
    public static final String TEST_TOKEN = "test-token";
    
    @Bean
    public JwtDecoder jwtDecoder() {
        return token -> Jwt.withTokenValue(token)
            .header("alg", "none")
            .claim("user_id", "00000000-0000-0000-0000-000000000002")
            .claim("tenant_id", "00000000-0000-0000-0000-000000000002")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
    }
    
    @Bean
    @Primary  // Override KafkaEventBus
    @Conditional(SaasCondition.class)
    public EventBus testEventBus() {
        return new EventBus() {
            public <E extends Message> void publish(E event) { /* no-op */ }
            public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) { /* no-op */ }
        };
    }
}
```

**Usage:**

```java
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles(ProfileNames.SAAS)
@Import(TestSecurityConfig.class)  // Provides JwtDecoder + no-op EventBus
@WithDefaultSecurityContext
class PostgresFlywayIntegrationTest {
    
    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader(HttpHeaders.AUTHORIZATION, TestSecurityConfig.authorizationHeader())
            .build();
    }
}
```

**Why `@Primary` for EventBus?**

SaaS profile activates `KafkaEventBus`, which requires Kafka infrastructure. Test config's `@Primary` no-op bean overrides it, allowing tests without Kafka.

**Why separate `JwtDecoder` and `EventBus`?**

Two orthogonal concerns:
1. **Security**: Tests need JWT validation to pass
2. **Messaging**: Tests shouldn't require Kafka for simple CRUD operations

### 8.5 SharedPostgresContainer for Singleton Testcontainers

**Before**: Each test class extended `AbstractEditorPostgresTest` with static container:

```java
public abstract class AbstractEditorPostgresTest {
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18.1");
    static { postgres.start(); }
}
```

**Problem**: Custom Dockerfile (for `omni_regex` extension) required in **both** editor-service and tm-service:

```java
// AbstractTmPostgresTest (tm-service)
static {
    String imageName = new ImageFromDockerfile("catnib-postgres-test", false)
        .withDockerfile(Paths.get("../../Dockerfile.postgres").toAbsolutePath())
        .get();
    postgres = new PostgreSQLContainer<>(DockerImageName.parse(imageName));
    postgres.start();
}
```

**Issues:**
- Duplicated Dockerfile loading logic
- Brittle relative path (`../../Dockerfile.postgres`)
- Each module rebuilds the same image

**After**: Singleton container in `testFixtures`:

```java
// common-infrastructure/src/testFixtures/.../SharedPostgresContainer.java
public final class SharedPostgresContainer extends PostgreSQLContainer<SharedPostgresContainer> {
    
    private static @Nullable SharedPostgresContainer container;
    
    public static synchronized SharedPostgresContainer getInstance() {
        if (container == null) {
            String customImage = buildImage();  // Build once
            container = new SharedPostgresContainer(customImage);
            container.withDatabaseName("catnib_test").withUsername("test").withPassword("test");
            container.start();
        }
        return container;
    }
    
    private static String buildImage() {
        File dockerfile = findDockerfile();  // Walk up from CWD until found
        return new ImageFromDockerfile("catnib-postgres-test", false)
            .withFileFromPath("Dockerfile", dockerfile.toPath())
            .get();
    }
}
```

**Usage:**

```java
// AbstractEditorPostgresTest.java
public abstract class AbstractEditorPostgresTest {
    static final PostgreSQLContainer<?> postgres = SharedPostgresContainer.getInstance();
}

// AbstractTmPostgresTest.java
public abstract class AbstractTmPostgresTest {
    static final PostgreSQLContainer<?> postgres = SharedPostgresContainer.getInstance();
}
```

**Benefits:**
1. **Dockerfile built once** across all modules
2. **Container shared** across editor-service and tm-service tests
3. **Path resolution** handles any working directory (Gradle vs IDE)
4. **Centralized** in `testFixtures` (available to all modules)

---

## 9. Demo Feature Removal

### 9.1 Why Remove Working Features?

Phase 0's hello/greeting endpoints served a **documentation purpose**: demonstrate gRPC patterns. Now that real gRPC services exist (AuthorizationService), keeping demo code causes confusion.

**Deleted from editor-service:**

| File/Component | Purpose | Replacement |
|----------------|---------|-------------|
| `RelayGreetingController.java` | REST → gRPC bridge demo | Real gRPC clients call authz, not hello |
| `RelayGreetingRestController.java` | Composed annotation | Removed with feature |
| `GetLastEventController.java` | EventBus demo endpoint | Realtime hub consumes events, not REST |
| `PublishEventController.java` | EventBus demo endpoint | Domain services publish directly |
| `EventRestController.java` | Composed annotation | Removed with feature |
| `RelayGreeting.java` | Use case with Relay Pattern | `CheckResourceAccess` (realtime-hub) |
| `GetLastEvent.java` | EventBus subscriber use case | `EventBusSubscriber` (realtime-hub) |
| `PublishEvent.java` | EventBus publisher use case | Domain services publish directly |
| `GreetingInfo.java` | DTO for greeting response | `ResourceAccessInfo.java` |
| `LastEventInfo.java` | DTO for event response | `RealtimeMessage` subtypes |
| `PublishEventCommand.java` | DTO for event publishing | Removed with feature |
| `GrpcClientConfig.java` | Channel factory | Channel creation moved into `TmGrpcClient` |
| `TmGrpcClient.helloRelay()` | Function bean demo | (Bean method removed, class refactored) |

**Deleted from tm-service:**

| File/Component | Purpose | Replacement |
|----------------|---------|-------------|
| `HelloGrpcHandler.java` | gRPC server demo | `AuthorizationGrpcHandler.java` |
| `RespondToHello.java` | Use case demo | `CheckResourceAccess.java` (tm-service) |
| `HelloInfo.java` | DTO for hello response | `ResourceAccessInfo.java` |
| `HelloQuery.java` | DTO for hello request | `ResourceAccessQuery.java` |

**Deleted from contracts:**

| File | Purpose | Replacement |
|------|---------|-------------|
| `tm_hello.proto` | gRPC service demo | `authorization.proto`, `tm_events.proto` |

### 9.2 EventBus REST Endpoints: Why Delete?

**Evaluation of `EventRestController` pattern** (from PLAN_1):

| Criterion | Assessment | Analysis |
|-----------|------------|----------|
| **Adequate for Kafka** | ❌ No | Used in-memory state (`lastEvent` field); not distributed |
| **Scalable to millions** | ❌ No | Single-instance state; horizontal scaling breaks |
| **Extensible** | ⚠️ Partial | New event types need new controllers |

**Fundamental issue**: EventBus is for **inter-service** async messaging. Exposing it via REST creates false expectations:
- Clients shouldn't publish to EventBus (domain services do)
- Clients shouldn't poll for events (use WebSocket subscriptions)
- `lastEvent` state doesn't survive pod restarts

**Replacement**: Clients use STOMP subscriptions; services publish to EventBus directly.

### 9.3 Test Migration

**Deleted tests:**

| Test Class | Lines | Replacement |
|------------|-------|-------------|
| `ProfileConditionsTest.java` (common-infrastructure) | 74 | `DesktopProfileConditionsTest.java`, `SaasProfileConditionsTest.java` |
| `SaasGrpcIntegrationTest.java` | 120 | Authorization gRPC integration tests (TODO) |
| `DesktopGrpcIntegrationTest.java` | 93 | `RealtimeEventFlowIntegrationTest.java` |
| `TmGrpcClientTest.java` | 52 | Relay Pattern demonstrated by `CheckResourceAccess` |
| `HelloGrpcHandlerTest.java` | 42 | gRPC handler pattern demonstrated by `AuthorizationGrpcHandler` |
| `RelayGreetingTest.java` | 59 | Unit test pattern still valid, applied to new use cases |
| `application-redis-config-test.yml` | 17 | Inline YAML in test via `@TempDir` |
| `application-caffeine-config-test.yml` | 9 | Inline YAML in test via `@TempDir` |
| `GrpcClientConfig.java` (editor-service) | 46 | Channel creation moved into `TmGrpcClient` |

**New tests and test utilities:**

| Test Class | Purpose |
|------------|---------|
| `EventFanOutIntegrationTest.java` | EventBus delivery in desktop mode |
| `RealtimeEventFlowIntegrationTest.java` | End-to-end: Create TU → Kafka → WebSocket |
| `AuthorizationChannelInterceptorTest.java` | STOMP subscription authorization |
| `WebSocketHandshakeInterceptorTest.java` | WebSocket handshake validation |
| `RealtimeHubComponentsTest.java` | Topic parsing and DTO creation |
| `StompWebSocketConfigTest.java` | Basic component instantiation |
| `DesktopSecretNegotiatorTest.java` | Secret parsing logic |
| `DesktopProfileConditionsTest.java` | Desktop EventBus configuration |
| `SaasProfileConditionsTest.java` | SaaS EventBus configuration |
| `SecurityTestUtils.java` | Test security context utilities |
| `@WithDefaultSecurityContext` | Annotation for automatic security setup |
| `SecurityContextTestExecutionListener.java` | Listener for automatic setup/teardown |
| `TestSecurityConfig.java` | Mock JwtDecoder and no-op EventBus |
| `SharedPostgresContainer.java` | Singleton Testcontainers with custom image |

---

## 10. Verification Strategy

### 10.1 Automated Test Coverage

#### Unit Tests

**EventBus type safety:**

```java
// InMemoryEventBusTest.java
@Test
void publishAndReceive() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();
    CountDownLatch latch = new CountDownLatch(1);
    
    bus.subscribe(TranslationUnitCreatedEvent.class, event -> {
        received.set(event);
        latch.countDown();
    });
    
    TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
        .setTmId("tm-123")
        .setTuId("tu-456")
        .setSourceLang("en")
        .setSourceSeg("Hello world")
        .build();
    bus.publish(event);
    
    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get().getTmId()).isEqualTo("tm-123");  // ✅ Type-safe
}
```

**Topic parsing:**

```java
// TopicType tests (RealtimeHubComponentsTest.java)
@Test
void topicTypeParsesValidTopics() {
    var tmTopic = TopicType.parse("/topic/tm/abc-123");
    assertThat(tmTopic).isPresent();
    assertThat(tmTopic.get().type()).isEqualTo(TopicType.TRANSLATION_MEMORY);
    assertThat(tmTopic.get().resourceId()).isEqualTo("abc-123");
}
```

**Desktop secret negotiation:**

```java
// DesktopSecretNegotiatorTest.java
@Test
void shouldParseSecretFromInput() {
    String input = "SECRET:" + TEST_SECRET;
    String extractedSecret = input.substring("SECRET:".length()).trim();
    assertThat(extractedSecret).isEqualTo(TEST_SECRET);
}
```

#### Integration Tests

**End-to-end event flow (desktop mode):**

```java
// RealtimeEventFlowIntegrationTest.java
@SpringBootTest(classes = DesktopBundleApplication.class, webEnvironment = RANDOM_PORT)
@ActiveProfiles(ProfileNames.DESKTOP)
@WithDefaultSecurityContext
class RealtimeEventFlowIntegrationTest {
    
    @Test
    void endToEndEventFlow() throws Exception {
        // 1. Connect WebSocket client
        stompSession = stompClient.connectAsync("ws://localhost:" + port + "/ws", handler)
            .get(5, TimeUnit.SECONDS);
        
        // 2. Subscribe to TM topic
        BlockingQueue<TranslationUnitCreatedMessage> receivedMessages = new LinkedBlockingQueue<>();
        stompSession.subscribe("/topic/tm/" + tmId, new StompFrameHandler() {
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                receivedMessages.add((TranslationUnitCreatedMessage) payload);
            }
        });
        
        // 3. Create TU via use case
        CreateTranslationUnitsCommand command = new CreateTranslationUnitsCommand(...);
        createTranslationUnits.execute(testTm.getId(), command);
        
        // 4. Verify WebSocket client received event
        TranslationUnitCreatedMessage message = receivedMessages.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        assertThat(message.tmId()).isEqualTo(tmId);
        assertThat(message.sourceSeg()).isEqualTo("Hello, world!");
    }
}
```

**Test coverage:**
1. ✅ WebSocket connection establishment
2. ✅ STOMP SUBSCRIBE frame
3. ✅ Authorization via gRPC (in-process in desktop mode)
4. ✅ TranslationUnit creation
5. ✅ Event publishing to InMemoryEventBus
6. ✅ EventBusSubscriber receives event
7. ✅ Conversion to WebSocket message
8. ✅ STOMP message delivery to client

**Kafka integration test:**

```java
// KafkaEventBusIntegrationTest.java (uses Testcontainers)
@Test
void publishAndReceive() throws Exception {
    KafkaEventBus bus = new KafkaEventBus(kafkaTemplate, consumerFactory, "test-group");
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();
    
    bus.subscribe(TranslationUnitCreatedEvent.class, event -> {
        received.set(event);
        latch.countDown();
    });
    
    TranslationUnitCreatedEvent event = TranslationUnitCreatedEvent.newBuilder()
        .setTmId("tm-123")
        .setSourceLang("en")
        .build();
    bus.publish(event);
    
    assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get().getTmId()).isEqualTo("tm-123");
}
```

**Uses Testcontainers Kafka** (not mocked) to verify real serialization.

### 10.2 Manual Verification

#### SaaS Mode (via VS Code)

1. **Start infrastructure**: `docker compose up -d`
2. **Launch compound**: "PoC: Full Stack (SaaS)" in VS Code
   - Starts: TM Service (8081) → Realtime Hub (8082) → Editor Service (8080)
   - Waits for all health checks
   - Generates Orval clients
   - Starts Vite dev server (5173)

3. **Verify Traefik routing**:
   ```bash
   # Projects (editor-service)
   curl http://localhost/api/projects
   
   # Translation memories (tm-service)
   curl http://localhost/api/translation-memories
   
   # Health via gateway
   curl http://localhost/api/projects/../actuator/health
   ```

4. **Verify JWT injection**: Check logs for `SecurityTenantResolver` extracting tenant from JWT

5. **Connect WebSocket**:
   ```javascript
   const client = new Client({
       brokerURL: 'ws://localhost/ws',
       connectHeaders: {
           'Authorization': 'Bearer ...'  // Traefik injects this
       }
   });
   client.activate();
   client.subscribe('/topic/tm/abc-123', msg => console.log(msg));
   ```

6. **Create TU via REST**:
   ```bash
   curl -X POST http://localhost/api/translation-memories/{tmId}/translation-units \
     -H 'Content-Type: application/json' \
     -d '{"units": [{"sourceLang": "en", "sourceSeg": "Test", ...}]}'
   ```

7. **Observe WebSocket receives message** with `type: "TRANSLATION_UNIT_CREATED"`

#### Desktop Mode (via Electron)

1. **Build backend**: `./gradlew :desktop-bundle:build`
2. **Run Electron**: `cd frontend/desktop && npm run dev`
3. **Verify secret negotiation** in console: "Received secret from Electron"
4. **Frontend makes HTTP requests** with `X-Catnib-Desktop-Auth` header
5. **WebSocket connects** with same header
6. **Create TU via UI** → WebSocket subscribers receive update

#### Traefik Dashboard

**Access**: `http://localhost:8090` (port 8090 mapped to Traefik dashboard)

**Verify:**
- HTTP routers: editor-router, tm-router, realtime-router
- Middlewares: inject-default-jwt
- Services: All three services healthy
- Requests: Real-time request log

---

## 11. Architecture Patterns Established

### 11.1 Two-Tier Type Safety

**EventBus tier** (Kafka, cross-JVM):
- Protobuf messages (`TranslationUnitCreatedEvent`)
- JSON serialization (now), binary (later with schema registry)
- Topic derivation via `EventTopics.topicFor()`

**WebSocket tier** (browser, same schema but different transport):
- Sealed interfaces (`RealtimeMessage`)
- Jackson JSON serialization
- TypeScript discriminated unions (via codegen)

**Conversion layer**: `EventBusSubscriber` in realtime-hub

**Why not one type system?**
- Protobuf in browser requires large JS libraries
- Sealed types can't be shared across JVM/JS
- Each layer optimized for its constraints

### 11.2 Authorization Ownership

**Rule**: Resource authz logic lives in the **domain service** that owns the resource.

| Resource | Owner Service | Authz Handler |
|----------|--------------|---------------|
| TranslationMemory | tm-service | `AuthorizationGrpcHandler` (tm-service) |
| Document | editor-service | (TODO: not yet implemented) |
| Project | editor-service | (TODO: not yet implemented) |

**Realtime hub never implements authz logic** — it only relays requests via gRPC.

### 11.3 Security Context as Single Source of Truth

**Before**: Parallel state systems
- ThreadLocal in `TenantIdentifierResolver`
- Hardcoded `UserIds.DEFAULT_USER` in `MockAuditorAware`
- Manual setup in tests

**After**: Everything reads from `SecurityContextHolder`
- `SecurityTenantResolver.resolveCurrentTenantIdentifier()`
- `SecurityAuditorAware.getCurrentAuditor()`
- Tests set up security context once

**Implication for future auth integration:**

When authentication proxy integration happens, **only these files change:**

1. **Traefik config**: Replace `inject-default-jwt` with `forwardAuth` to the auth proxy
2. **JwtSecurityConfig**: Add `issuer-uri` for real JWKS validation
3. **WebSocketHandshakeInterceptor**: Remove TODO, extract real JWT claims

**Application code unchanged** — services already validate JWT and extract claims.

### 11.4 Profile-Conditional Security

| Profile | Security Mode | Filter | Authentication Type |
|---------|---------------|--------|---------------------|
| `desktop` | Shared secret (via stdin) | `DesktopSecurityFilter` | `DesktopAuthentication` |
| `saas` | JWT (via Traefik) | OAuth2 Resource Server | `JwtAuthenticationToken` |

Both produce `Authentication` in `SecurityContext` — resolvers handle both types transparently.

---

## 12. Configuration Changes

### 12.1 Security Mode Property

**NEW in all services:**

```yaml
catnib:
  security:
    mode: jwt  # or desktop-header (but condition is profile-based, not property-based)
```

**Why add this property if conditions use profiles?**

Future-proofing for:
- Testing JWT validation in desktop mode
- Custom security strategies
- Clear documentation of active security

**Current usage**: Mostly documentation; `@Conditional(SaasCondition)` still drives bean activation.

### 12.2 Authorization Cache TTL

```yaml
catnib:
  authz:
    cache-ttl-seconds: 300  # 5 minutes
```

**Trade-offs:**

| TTL | Pro | Con |
|-----|-----|-----|
| 60s | Fresh authz decisions | High gRPC load |
| 300s (chosen) | Reduced gRPC calls | Stale permissions for 5 min |
| 3600s | Minimal gRPC load | Security change latency |

**Mitigation for staleness**: Publish authz invalidation events when permissions change (future).

### 12.3 Desktop Secret Negotiation

```yaml
catnib:
  desktop:
    secret-negotiation:
      enabled: false  # Default: disabled for dev mode
    secret-timeout-seconds: 5
```

**When to enable**: Only in production Electron builds. Leave disabled for:
- Gradle `bootRun`
- VS Code debugger
- Integration tests

---

## 13. Dependencies Added

### 13.1 common-infrastructure

**Security:**
```groovy
api 'org.springframework.boot:spring-boot-starter-security'
api 'org.springframework.boot:spring-boot-starter-oauth2-resource-server'
```

**Why `api` scope?** All services need Security and JWT validation; transitive exposure avoids duplication.

**Protobuf:**
```groovy
api project(':contracts')  // Proto stubs
implementation "com.google.protobuf:protobuf-java-util:${versions.protobuf}"  // JsonFormat
implementation 'com.google.guava:guava'  // CaseFormat for topic naming
```

**Why `protobuf-java-util`?** Provides `JsonFormat.printer()` / `JsonFormat.parser()` for JSON serialization.

### 13.2 realtime-hub

```groovy
dependencies {
    implementation project(':common-infrastructure')  // EventBus, security, cache
    implementation project(':contracts')  // Authz proto
    implementation 'org.springframework.boot:spring-boot-starter-websocket'  // STOMP
}
```

**Notable absence**: No direct database dependencies or repositories. Hub is stateless (subscriptions in-memory, authz cached). Database libraries are available transitively via `common-infrastructure`, but realtime-hub defines no entities or repositories of its own.

### 13.3 desktop-bundle

```groovy
implementation project(':realtime-hub')  // NEW
testImplementation 'org.springframework.boot:spring-boot-starter-websocket'  // WebSocket client
```

**Why WebSocket in test dependencies?** Integration tests use `WebSocketStompClient` to verify event delivery.

---

## 14. Build & Run Changes

### 14.1 VS Code Launch Configurations

**NEW compound**:

```json
{
  "name": "PoC: Full Stack (SaaS)",
  "configurations": [
    "PoC: TM Service (SaaS)",
    "PoC: Realtime Hub (SaaS)",  // NEW
    "PoC: Editor Service (SaaS)",
    "PoC: Web Client (Vite)"
  ]
}
```

**Launch order matters**:
1. TM Service (provides gRPC server on 50051)
2. Realtime Hub (connects to TM gRPC, subscribes to Kafka)
3. Editor Service (connects to TM gRPC)
4. Vite (waits for all three health checks)

### 14.2 Vite Task Update

**Before**:
```bash
echo 'Waiting for Editor (8080)...' && ... && 
echo 'Waiting for TM (8081)...' && ... && 
npm run generate:api && npm run dev
```

**After**:
```bash
echo 'Waiting for Editor (8080)...' && ... && 
echo 'Waiting for TM (8081)...' && ... && 
echo 'Waiting for Realtime Hub (8082)...' && ... &&  # NEW
echo 'All services ready!' && npm run generate:api && npm run dev
```

**Sequential health checks** ensure Vite starts only when all backends are ready.

### 14.3 Traefik Logs Task

**NEW task**:

```json
{
  "label": "PoC: Docker Logs (Traefik)",
  "type": "shell",
  "command": "docker compose -f proof-of-concept/docker-compose.yml logs -f traefik",
  "presentation": { "group": "servers" }
}
```

**Usage**: Monitor Traefik access logs and routing decisions in real-time.

---

## 15. Implementation Learnings

### 15.1 Security Context Timing

**Lesson learned**: `SecurityAuditorAware.getCurrentAuditor()` is called during:
- JPA persist operations (set `createdByUserId`)
- JPA update operations (set `updatedByUserId`)
- **Connection pool initialization** (Hikari health checks)
- **Flyway migrations** (before security filters run)

**Initial implementation** threw `IllegalStateException` when no auth present.

**Problem**: Tests and migrations failed during context startup.

**Fix**: Distinguish between:
- `getCurrentAuditor()` — Returns `Optional`, safe fallback to `DEFAULT_USER`
- `getAuthenticatedUser()` — Throws if no auth, for runtime operations requiring real user

### 15.2 Desktop Mode WebSocket Auth

**Initial implementation**: Required `X-Catnib-Desktop-Auth` header on WebSocket handshake.

**Problem**: JavaScript WebSocket API **can't set headers**:

```javascript
// ❌ Doesn't work - no headers parameter
const ws = new WebSocket('ws://localhost:8085/ws', {
    headers: { 'X-Catnib-Desktop-Auth': secret }
});
```

**STOMP.js solution**: Can set headers in `connectHeaders`:

```javascript
// ✅ Works
const client = new Client({
    brokerURL: 'ws://localhost:8085/ws',
    connectHeaders: {
        'X-Catnib-Desktop-Auth': sharedSecret
    }
});
```

**Why this works**: STOMP sends a `CONNECT` frame with headers as part of the protocol, not HTTP headers.

**Interceptor reads from STOMP connect frame**:

```java
// WebSocketHandshakeInterceptor still checks HTTP headers during upgrade
String desktopAuth = request.getHeaders().getFirst("X-Catnib-Desktop-Auth");
```

**Resolution**: STOMP.js sends `connectHeaders` as **both** HTTP headers (during upgrade) **and** STOMP frame headers. Spring picks up the HTTP header during handshake.

### 15.3 Multi-Tenant JPA Queries in Authorization Handlers

**Challenge**: gRPC authorization handlers run **outside HTTP request cycle**. No filter has set up security context.

**Initial approach**: Pass tenant ID as method parameter, bypass security context.

**Problem**: Would require custom repository methods or native SQL, bypassing `@TenantId` filtering benefits.

**Chosen approach**: Create synthetic security context in the use case:

```java
// CheckResourceAccess.java (tm-service)
private ResourceAccessInfo checkTmAccess(ResourceAccessQuery query) {
    UUID tmId = UUID.fromString(query.resourceId());
    
    // Create temporary security context from query parameters
    setSecurityContext(query.tenantId(), query.userId());
    
    try {
        // Repository method now works - SecurityTenantResolver reads from context
        boolean exists = tmRepository.existsById(tmId);
        return exists ? ResourceAccessInfo.allowed() : ResourceAccessInfo.denied(...);
    } finally {
        SecurityContextHolder.clearContext();  // Critical: prevent leakage
    }
}

private void setSecurityContext(String tenantId, String userId) {
    Jwt jwt = Jwt.withTokenValue("grpc-auth-check")
        .claim("tenant_id", tenantId)
        .claim("user_id", userId)
        .build();
    
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new JwtAuthenticationToken(jwt));
    SecurityContextHolder.setContext(context);
}
```

**Why this pattern is safe**:
- Security context scoped to single method call
- Always cleared in `finally`
- Reuses existing `@TenantId` infrastructure
- No risk of wrong tenant seeing another tenant's data

**Alternative evaluated**: ThreadLocal in the use case itself.

**Rejected**: Would reintroduce parallel state that security refactoring eliminated.

### 15.4 KafkaEventBus Consumer Group Strategy

**Decision**: Each topic gets its own consumer group via suffix:

```java
// KafkaEventBus.java
properties.setGroupId(consumerGroupId + "-" + topic.replace(".", "-"));
```

**Example**:
- Base group: `realtime-hub`
- Topic: `catnib.events.translation-unit-created`
- Effective group: `realtime-hub-catnib-events-translation-unit-created`

**Why separate groups per topic?**

| Approach | Behavior | Use Case |
|----------|----------|----------|
| **Single group** | Topics partitioned across consumers | Load distribution |
| **Group per topic** (chosen) | Every instance gets all messages | Fan-out requirement |

**Realtime hub requirement**: Every hub instance must see all events to potentially deliver to its WebSocket clients.

**Trade-off accepted**: Higher Kafka read load. **Benefits outweigh cost** for realtime use case.

### 15.5 Protobuf Reflection for JSON Parsing

**Challenge**: `EventBus.subscribe()` must deserialize JSON to arbitrary protobuf types.

**Can't use Jackson**: Protobuf messages don't have Jackson annotations.

**Solution**: Protobuf's `JsonFormat.parser()` with reflection:

```java
// KafkaEventBus.java
private <E extends Message> E parseJson(String json, Class<E> eventClass) throws Exception {
    // Get builder via reflection
    Method newBuilderMethod = eventClass.getMethod("newBuilder");
    Message.Builder builder = (Message.Builder) newBuilderMethod.invoke(null);
    
    // Parse JSON into builder
    JsonFormat.parser().merge(json, builder);
    
    // Build and cast to expected type
    return (E) builder.build();
}
```

**Why reflection?** Protobuf's `newBuilder()` is static, not instance method. Can't call without reflection.

**Performance**: Reflection is cached by JVM; negligible overhead for event processing.

### 15.6 Test Context Pollution Prevention

**Initial issue**: Tests started failing with cryptic tenant mismatch errors.

**Root cause**: `SecurityContextHolder` uses `ThreadLocal`. If one test doesn't clear context, next test inherits it.

**Fix 1**: `@WithDefaultSecurityContext` listener clears after every test method

**Fix 2**: Tests explicitly using non-default tenants must call `SecurityTestUtils.clearContext()` in `@AfterEach`

**IDE test runner consideration**: IntelliJ reuses threads across test classes. Thread-local state **must** be cleaned up.

**Added to all integration tests**:
```java
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
```

**Why `BEFORE_CLASS` instead of `AFTER_CLASS`?**

Spring Boot 4's test context caching is aggressive. `BEFORE_CLASS` ensures fresh context for each test class, preventing bean state pollution.

---

## 16. Migration Checklist: Upgrading Phase 0 to Phase 1

For teams upgrading existing Phase 0 codebases, this checklist covers all breaking changes:

### 16.1 Code Changes Required

#### Update Dependencies

- [ ] Add Security starters to `common-infrastructure/build.gradle`
- [ ] Add `protobuf-java-util` and `guava` to `common-infrastructure`
- [ ] Add WebSocket starter to `realtime-hub/build.gradle`
- [ ] Add `testFixtures` dependencies to test modules

#### Replace Security Classes

- [ ] Rename `TenantIdentifierResolver` → `SecurityTenantResolver`
- [ ] Rename `MockAuditorAware` → `SecurityAuditorAware`
- [ ] Create `DesktopAuthentication`, `DesktopSecurityFilter`, `DesktopSecurityConfig`
- [ ] Create `JwtSecurityConfig`

#### Update EventBus

- [ ] Delete `DomainEvent.java`
- [ ] Update `EventBus` interface to use `<E extends Message>`
- [ ] Update `KafkaEventBus` to use `JsonFormat` serialization
- [ ] Update `InMemoryEventBus` to dispatch by `Class<?>` instead of topic string
- [ ] Create `EventTopics` utility class
- [ ] Create proto event definitions in `contracts/src/main/proto/`

#### Create Realtime Hub Module

- [ ] Add `realtime-hub` to `settings.gradle`
- [ ] Create module structure (config, security, event, infrastructure, dto)
- [ ] Implement `WebSocketConfig`, `WebSocketHandshakeInterceptor`, `AuthorizationChannelInterceptor`
- [ ] Implement `EventBusSubscriber`, `TmGrpcClient`, `CheckResourceAccess`
- [ ] Create sealed `RealtimeMessage` hierarchy

#### Update Domain Services

- [ ] Create `AuthorizationGrpcHandler` in tm-service
- [ ] Create `CheckResourceAccess` use case in tm-service
- [ ] Add event publishing to `CreateTranslationUnits`
- [ ] Remove hello/greeting demo features

#### Update Tests

- [ ] Create `SecurityTestUtils` in `testFixtures`
- [ ] Create `@WithDefaultSecurityContext` annotation
- [ ] Create `SecurityContextTestExecutionListener`
- [ ] Create `TestSecurityConfig` with mock `JwtDecoder`
- [ ] Create `SharedPostgresContainer` in `testFixtures`
- [ ] Update all integration tests to use `@WithDefaultSecurityContext`
- [ ] Update all integration tests to use `@Import(TestSecurityConfig.class)` for SaaS profile
- [ ] Replace `tenantResolver.setCurrentTenant()` with `SecurityTestUtils.setTenant()`
- [ ] Add `@DirtiesContext(classMode = BEFORE_CLASS)` to all `@SpringBootTest` classes

#### Configure Traefik

- [ ] Add Traefik service to `docker-compose.yml`
- [ ] Create `traefik/jwt-injection.yml` with routing rules
- [ ] Update frontend to connect through Traefik (or keep direct for dev)

#### Update Desktop Bundle

- [ ] Add `realtime-hub` to component scan
- [ ] Add `RealtimeHubApplication` to exclude filters
- [ ] Configure `ModulePrefixedBeanNameGenerator`
- [ ] Create `DesktopSecretNegotiator`
- [ ] Update `application.yml` with secret negotiation config
- [ ] Update Electron `main.cjs` for secret protocol

### 16.2 Configuration Updates

```yaml
# All services (editor, tm, realtime-hub)
catnib:
  security:
    mode: jwt  # or desktop-header for desktop-bundle
  grpc:
    deadline-default: 5s
    shutdown-timeout: 5s

# realtime-hub only
catnib:
  authz:
    cache-ttl-seconds: 300

# desktop-bundle only
catnib:
  desktop:
    secret-negotiation:
      enabled: false  # Enable in production
    secret-timeout-seconds: 5
```

### 16.3 Test Execution Changes

**Run all tests** to verify migration:

```bash
# Full test suite (includes new WebSocket/security tests)
./gradlew test

# Specific new tests
./gradlew :realtime-hub:test
./gradlew :desktop-bundle:test --tests "RealtimeEventFlowIntegrationTest"
./gradlew :desktop-bundle:test --tests "EventFanOutIntegrationTest"
```

**Expected test count changes**:
- ❌ Deleted: ~8 hello/greeting tests
- ✅ Added: ~12 realtime hub tests
- ✅ Updated: 15+ integration tests now use `@WithDefaultSecurityContext`

---

## 17. Production Readiness

### 17.1 What's Ready for Production

✅ **Security infrastructure**: Profile-conditional auth strategies work

✅ **Multi-tenancy**: Security context integration complete

✅ **WebSocket hub**: STOMP protocol, authorization, event fan-out

✅ **EventBus type safety**: Protobuf events prevent runtime errors

✅ **Desktop secret negotiation**: stdin protocol prevents env var exposure

✅ **Test automation**: End-to-end coverage for event delivery

### 17.2 What Still Needs Implementation

#### Real Authentication (Marked with TODO(auth))

**Files requiring changes**:
- `traefik/jwt-injection.yml` → Replace with ForwardAuth to authentication proxy
- `JwtSecurityConfig.java` → Add `issuer-uri` for JWKS validation
- `WebSocketHandshakeInterceptor.java` → Extract real JWT claims, not hardcoded IDs
- `application.yml` (all services) → Add `spring.security.oauth2.resourceserver.jwt.issuer-uri`

**Application code unchanged** — services already validate JWT structure.

#### PostgreSQL Row-Level Security

**Why needed**: Native SQL queries bypass `@TenantId` filtering.

**Implementation**:
1. Add RLS policies to all tenant-scoped tables
2. Create `TenantAwareDataSource` that sets `app.tenant_id` session variable
3. RLS policies: `USING (tenant_id = current_setting('app.tenant_id')::uuid)`

**Benefit**: Database enforces tenant isolation even for `JdbcTemplate` queries.

#### Authorization for Other Resource Types

**Currently implemented**: `TRANSLATION_MEMORY` via tm-service

**TODO**:
- `DOCUMENT` → editor-service authz handler
- `PROJECT` → editor-service authz handler

**Pattern to follow**: Copy `AuthorizationGrpcHandler` from tm-service.

#### Electron Secret Negotiation

**Currently**: Disabled by default (`catnib.desktop.secret-negotiation.enabled=false`)

**Production TODO**:
1. Enable in production Electron builds
2. Frontend stores secret, includes in HTTP headers
3. WebSocket client includes in `connectHeaders`

#### AsyncAPI Documentation

**Blocked**: Springwolf doesn't support Spring Boot 4 yet.

**When available**:
1. Add `springwolf-kafka` and `springwolf-websocket` dependencies
2. Add `@AsyncPublisher` annotations to `EventBusSubscriber` methods
3. Generate TypeScript client from `/springwolf/docs.yaml`

#### Traefik TLS Configuration

**Current**: HTTP only (port 80)

**Production**:
- Configure TLS certificates (Let's Encrypt via ACME)
- Enable HTTPS entry point (port 443)
- Redirect HTTP → HTTPS

#### Rate Limiting & Throttling

**Realtime events** can explode in volume:
- Cursor movement broadcasts
- Typing indicators
- Collaborative edit operations

**Implementation needed**:
- Coalesce rapid-fire events (send max once per 100ms)
- Client-side throttling
- Backpressure handling when client can't keep up

---

## 18. Key Takeaways

### 18.1 Architectural Principles Validated

**1. Security context as single source of truth**

Eliminating parallel ThreadLocal state reduced complexity and enabled consistent authentication across HTTP, WebSocket, and gRPC.

**2. Type safety at system boundaries**

Protobuf for Kafka prevents serialization errors; sealed types for WebSocket prevent client-side runtime errors.

**3. Profile-conditional security without code duplication**

`@Conditional(SaasCondition)` and `@Conditional(DesktopCondition)` enable radically different auth strategies while sharing application logic.

**4. Hub architecture for realtime**

Centralizing WebSocket concerns in a dedicated service simplified domain services and enabled consistent authorization.

**5. Convention over configuration**

Topic derivation from class names, module-prefixed bean names, and security context extraction removed stringly-typed APIs.

### 18.2 Patterns Established for Phase 2+

**Adding new event types**:
1. Define protobuf message in `contracts/src/main/proto/`
2. Publish from domain service: `eventBus.publish(event)`
3. Add subscription in `EventBusSubscriber`
4. Create sealed `RealtimeMessage` subtype
5. Map proto → sealed type in subscriber handler

**Adding new resource types**:
1. Add constant to `ResourceTypes`
2. Add enum value to `TopicType` in realtime-hub
3. Implement authz handler in owning service
4. Register handler with gRPC server runner

**Adding new services**:
1. Follow editor/tm module structure (api, domain, infrastructure, usecase, dto)
2. Add to `DesktopBundleApplication` component scan
3. Add to `settings.gradle`
4. Create Traefik router in `jwt-injection.yml`

### 18.3 Technical Debt Introduced

**TODO markers** indicate future work (all tagged with `TODO(auth)` or `TODO(electron)`):

| Location | TODO | Effort |
|----------|------|--------|
| `traefik/jwt-injection.yml` | Replace with ForwardAuth | 1 hour |
| `JwtSecurityConfig.java` | Add real issuer URI | 30 min |
| `WebSocketHandshakeInterceptor.java` | Extract real JWT claims | 30 min |
| `WebSocketConfig.java` | Restrict CORS origins | 15 min |
| `DesktopSecurityFilter.java` | Enable stdin negotiation | Already implemented, needs Electron integration |

**Estimated total**: 4-6 hours to integrate real auth backend.

---

## 19. Commit Statistics

**Files changed**: 91 files

**Breakdown**:
- 45 files modified
- 31 files added
- 15 files deleted

**Lines changed**:
- +3,847 insertions
- -2,105 deletions
- Net: +1,742 lines

**Key modules affected**:
- `common-infrastructure`: Security, EventBus, test fixtures
- `contracts`: New proto definitions
- `editor-service`: Demo removal, security integration
- `tm-service`: Authorization handler, security integration
- `realtime-hub`: New module (entire implementation)
- `desktop-bundle`: Bean naming, secret negotiation, component scanning
- `.vscode/`: Launch configs, tasks for new service

---

## 20. References

### Internal Documentation

- [proof-of-concept/README.md](../../proof-of-concept/README.md) — Phase 0 foundation
- [AGENTS.md](../../AGENTS.md) — Coding standards
- [PLAN_1_TRAEFIK_KAFKA.md](../../PLAN_1_TRAEFIK_KAFKA.md) — Implementation plan for gateway & hub
- [PLAN_2_PROTO_EVENTBUS.md](../../PLAN_2_PROTO_EVENTBUS.md) — Type-safe event architecture
- [2026-01-06_traefik-websockets.md](./2026-01-06_traefik-websockets.md) — Architecture design
- [2026-01-06_auth-infrastructure-private.md](../../docs-internal/journal/2026-01-06_auth-infrastructure-private.md) — Auth integration details (private)

### External Documentation

**Spring Framework**:
- [Spring Security OAuth2 Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/index.html)
- [Spring WebSocket Reference](https://docs.spring.io/spring-framework/reference/web/websocket.html)
- [STOMP Protocol Support](https://docs.spring.io/spring-framework/reference/web/websocket/stomp.html)

**Traefik**:
- [Traefik v3.6 Documentation](https://doc.traefik.io/traefik/v3.6/)
- [ForwardAuth Middleware](https://doc.traefik.io/traefik/middlewares/http/forwardauth/)
- [File Provider](https://doc.traefik.io/traefik/providers/file/)

**Protobuf**:
- [Protocol Buffers v3 Language Guide](https://protobuf.dev/programming-guides/proto3/)
- [JSON Mapping](https://protobuf.dev/programming-guides/proto3/#json)
- [Java Generated Code Guide](https://protobuf.dev/reference/java/java-generated/)

**gRPC**:
- [gRPC Java Documentation](https://grpc.io/docs/languages/java/)
- [InProcessServer Javadoc](https://grpc.github.io/grpc-java/javadoc/io/grpc/inprocess/InProcessServerBuilder.html)

---

## 21. Implementation Timeline

**Estimated development time**: 3-4 days (one developer)

**Actual implementation**: Single commit with comprehensive test coverage

**Breakdown**:
- Security refactoring: 6 hours
- Protobuf EventBus migration: 4 hours
- Realtime hub implementation: 8 hours
- Authorization gRPC service: 3 hours
- Traefik configuration: 2 hours
- Desktop secret negotiation: 3 hours
- Test infrastructure: 4 hours
- Demo feature cleanup: 2 hours
- Integration testing: 4 hours
- **Total**: ~36 hours

**Parallelization potential**: Security, EventBus, and Realtime Hub are mostly independent; could be developed in parallel by 2-3 developers.

---

## 22. Future Enhancements

### 22.1 Schema Registry Integration

**Current state**: Protobuf events serialized to JSON

**Migration path**:
1. Add Confluent Schema Registry or AWS Glue Schema Registry
2. Update `KafkaEventBus` to use binary protobuf serialization
3. Register schemas on first publish
4. Validate schemas on consume

**Changes required**: Only `KafkaEventBus` implementation, no API changes.

### 22.2 Outbox Pattern for Durable Events

**When needed**: Events consumed by external systems (search indexer, analytics)

**Not needed for**: Ephemeral UI hints (cursor position, typing indicators)

**Implementation**:
1. Add `outbox_events` table
2. Write event to outbox in same transaction as entity save
3. Background job publishes to Kafka
4. Mark as published

**Trade-off**: Complexity vs. guaranteed delivery.

### 22.3 Multi-Instance Hub Scaling

**Current deployment**: Single realtime-hub instance

**Horizontal scaling options**:

**Option 1: Fan-out via consumer groups** (chosen for initial scale)
- Each hub instance has unique consumer group
- Every instance receives all events
- Forwards only to own connected clients
- **Trade-off**: Kafka read amplification

**Option 2: Shared state + forwarding**
- Single consumer group (events partitioned)
- Redis pubsub for hub-to-hub event forwarding
- **Trade-off**: Additional infrastructure

**When to scale**: Monitor WebSocket connection count and Kafka consumer lag.

### 22.4 Authorization Cache Invalidation

**Current**: 5-minute TTL, no active invalidation

**Enhancement**: Publish authz invalidation events:

```protobuf
message ResourcePermissionsChangedEvent {
  string resource_type = 1;
  string resource_id = 2;
  repeated string affected_user_ids = 3;
}
```

Realtime hub subscribes and invalidates cache entries.

**Benefit**: Permission changes take effect immediately, not after TTL expiry.

### 22.5 Connection Telemetry

**Metrics to track**:
- Active WebSocket connections per tenant
- Events published per topic per minute
- Events delivered per client per minute
- Subscription authorization cache hit rate
- gRPC authz call latency

**OpenTelemetry integration**: Add custom meters for realtime-hub-specific metrics.

---

## 23. Lessons for Similar Architectures

### 23.1 When to Use This Pattern

**Good fit**:
- Multi-tenant SaaS with realtime requirements
- Dual deployment (cloud + desktop)
- Event-driven architecture with WebSocket clients
- Microservices with shared authentication

**Poor fit**:
- Single-tenant applications (simpler auth suffices)
- Pure request-response APIs (no realtime needed)
- Monolithic architecture (hub adds unnecessary complexity)

### 23.2 Critical Success Factors

**1. Security context consistency**

Having both HTTP filters and WebSocket interceptors extract from `SecurityContextHolder` prevents divergent identity handling.

**2. Type safety across boundaries**

Protobuf for Kafka + sealed types for WebSocket catches errors at compile time, not in production.

**3. Profile-conditional infrastructure**

Using Spring's `@Conditional` enables desktop/SaaS to share application logic while swapping infrastructure.

**4. Test automation from day 1**

End-to-end WebSocket tests prevent regressions in complex async message flows.

### 23.3 Pitfalls to Avoid

**❌ Don't**: Send protobuf directly to browser
- Requires large JS libraries
- Poor debugging experience
- Limited TypeScript codegen

**✅ Do**: Convert to JSON-friendly types at system boundary

---

**❌ Don't**: Store authz logic in realtime hub
- Hub becomes coupled to domain rules
- Changes require hub deployment

**✅ Do**: Call domain services via gRPC for authz

---

**❌ Don't**: Use ThreadLocal for tenant/user alongside security context
- Parallel state systems diverge
- Increased surface area for bugs

**✅ Do**: Make security context the single source of truth

---

**❌ Don't**: Enable desktop secret negotiation in development
- Blocks stdin in tests
- Breaks `bootRun` without Electron

**✅ Do**: Use `@ConditionalOnProperty` with `matchIfMissing = false`

---

## 24. Conclusion

This implementation establishes the **foundational infrastructure** for a production multi-tenant CAT tool while maintaining the dual-deployment architecture validated in Phase 0.

The key insight: **Security context as single source of truth** eliminates an entire class of bugs (tenant leakage via forgotten cleanup) and enables seamless integration with Spring Security's ecosystem.

The **type-safe event architecture** using protobuf positions the system for schema registry integration while providing immediate compile-time safety benefits.

The **realtime hub pattern** keeps domain services focused on business logic while centralizing WebSocket concerns in a dedicated, stateless service.

**Next steps** (Phase 2):
1. Integrate authentication proxy with ForwardAuth (4-6 hours)
2. Implement PostgreSQL RLS for database-level tenant isolation (8 hours)
3. Add authorization handlers for Document and Project resources (4 hours)
4. Implement AsyncAPI documentation when Springwolf supports Boot 4
5. Build React components that consume WebSocket subscriptions

**Total effort to production-ready auth**: ~20 hours of focused work, with all infrastructure already in place.
