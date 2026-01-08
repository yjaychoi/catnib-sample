# OpenTelemetry Observability Strategy with Traefik & WebSocket Hub

**Date:** 2026-01-08  
**Purpose:** Comprehensive observability implementation guide for the full Phase 1 architecture  
**Status:** Architecture Design Complete - Ready for Implementation

---

## Executive Summary

This document provides a complete OpenTelemetry observability strategy for Catnib **updated for the Phase 1 architecture** that includes:

1. **Traefik API Gateway** — Single edge entry point for SaaS mode
2. **WebSocket Hub Service** — Dedicated realtime gateway for collaborative updates
3. **Backend Services** — Editor-service, TM-service communicating via gRPC and Kafka
4. **React Frontend** — Browser SPA (SaaS) and Electron renderer (Desktop)

### Why OpenTelemetry?

OpenTelemetry (OTel) is a CNCF project providing vendor-neutral observability instrumentation. Unlike traditional approaches that use separate tools for each concern (ELK for logs, Jaeger for traces, Prometheus for metrics), OTel provides a **unified SDK and data model** for all three signal types.

| Traditional Approach | OpenTelemetry Approach |
|---------------------|------------------------|
| Filebeat → Logstash → Elasticsearch | OTel Agent → OTel Collector → Any Backend |
| Jaeger client for traces | Same OTel Agent handles traces |
| Micrometer → Prometheus | Same OTel Agent handles metrics |
| No built-in correlation | Automatic trace/log correlation via MDC |
| Vendor lock-in per tool | Vendor-neutral, switch backends freely |

**Key Architectural Insight:** Trace context must propagate across **five distinct boundaries**:

| Boundary | Propagation Mechanism | Challenge |
|----------|----------------------|-----------|
| Browser → Traefik | W3C `traceparent` header via HTTP | CORS must allow custom headers |
| Traefik → Backend Services | Traefik continues trace via `traceparent` | None (automatic) |
| Service A → Service B (gRPC) | gRPC metadata (auto-instrumented) | None (automatic) |
| Service → Kafka | Kafka record headers | Verify auto-instrumentation works |
| Kafka → WebSocket Hub → Clients | **Span Links** (not parent-child) | Custom implementation required |

### Critical Architectural Decision: Span Links for Async Fan-Out

Kafka/WebSocket fan-out represents **async causality**, not synchronous parent-child relationships. Using parent-child relations would create misleading trace trees where:

- A response appears to have children that happen *after* it completed
- Other users' UI updates appear as "work done by" the originating request

**Span Links** correctly represent: "This work was *caused by* that other work" without implying a synchronous call chain. This is the recommended OTel pattern for async pipelines and is well-supported in modern trace UIs like Grafana Tempo and Jaeger.

---

## Table of Contents

1. [OpenTelemetry Fundamentals](#1-opentelemetry-fundamentals)
2. [Phase 1 Architectural Context](#2-phase-1-architectural-context)
3. [The Complete Trace Flow](#3-the-complete-trace-flow)
4. [Backend Module Structure](#4-backend-module-structure)
5. [Traefik Gateway Observability](#5-traefik-gateway-observability)
6. [Backend Services Instrumentation](#6-backend-services-instrumentation)
7. [Kafka Context Propagation](#7-kafka-context-propagation)
8. [WebSocket Hub Tracing](#8-websocket-hub-tracing)
9. [React Frontend Instrumentation](#9-react-frontend-instrumentation)
10. [Desktop Mode Strategy](#10-desktop-mode-strategy)
11. [Logging Architecture](#11-logging-architecture)
12. [Configuration Reference](#12-configuration-reference)
13. [Local Verification Setup](#13-local-verification-setup)
14. [Production Considerations](#14-production-considerations)
15. [Implementation Roadmap](#15-implementation-roadmap)
16. [Known Caveats & Gotchas](#16-known-caveats--gotchas)
17. [Issue Resolution Summary](#17-issue-resolution-summary)

---

## 1. OpenTelemetry Fundamentals

### 1.1 The Three Telemetry Signals

OpenTelemetry collects three signal types through a unified SDK:

| Signal | Purpose | Examples |
|--------|---------|----------|
| **Traces** | End-to-end request paths across distributed services, broken into "spans" per operation | HTTP request → service call → database query |
| **Metrics** | Quantitative measurements: counters, gauges, histograms | Request rate, latency percentiles, memory usage |
| **Logs** | Timestamped text records with structured context, **correlated to traces via TraceID/SpanID** | Error messages, audit entries, debug output |

### 1.2 The Java Agent Approach

The **OpenTelemetry Java Agent** is a JAR file that attaches to any Java 8+ application at startup. It performs bytecode manipulation to **automatically instrument** common frameworks with zero code changes:

| Category | Examples |
|----------|----------|
| **HTTP** | Spring MVC, Servlet, RestTemplate, WebClient |
| **Database** | JDBC, Hibernate, JPA |
| **gRPC** | Client and server interceptors |
| **Messaging** | Kafka, RabbitMQ |
| **Logging** | Logback, Log4j2 (injects trace_id, span_id into MDC) |

**Key advantage:** Zero code changes required for most instrumentation.

### 1.3 Data Flow Architecture

```
┌──────────────────┐     ┌─────────────────────┐     ┌─────────────────────┐
│   Application    │     │  OTel Collector     │     │  Observability      │
│   (instrumented) │────▶│  (receives, procs,  │────▶│  Backend            │
│                  │     │   exports)          │     │  (Jaeger, Grafana,  │
│  - Java Agent    │     │                     │     │   Tempo, Elastic)   │
│  - Browser SDK   │     │  - Batching         │     │                     │
│  - Node.js SDK   │     │  - Sampling         │     │                     │
└──────────────────┘     └─────────────────────┘     └─────────────────────┘
```

### 1.4 Comparison: OpenTelemetry vs ELK Stack

| Aspect | ELK Stack | OpenTelemetry |
|--------|-----------|---------------|
| **Signal types** | Logs only (traces via APM add-on) | Traces, metrics, logs unified |
| **Instrumentation** | Filebeat agents + app changes | Java Agent (zero-code) |
| **Vendor lock-in** | Elastic-specific | Vendor-neutral (swap backends) |
| **Trace/log correlation** | Manual effort | Automatic MDC injection |
| **Setup complexity** | 3+ components (Filebeat, Logstash, ES) | 1 Collector |
| **Maturity** | Very mature | Rapidly maturing (CNCF graduated) |

**Hybrid option:** OTel can export to Elasticsearch, giving you OTel instrumentation with Elastic search/visualization.

---

## 2. Phase 1 Architectural Context

### 2.1 SaaS Runtime Topology

```
Browser/Electron (SaaS)
   │
   │  HTTPS/WSS
   ▼
Traefik (edge routing + TLS + OTel spans)
   │
   │  ForwardAuth + JWT passthrough
   ├──► editor-service (REST)  ──► PostgreSQL (schema: catnib_editor)
   │         │
   │         │ gRPC (trace context in metadata)
   │         ▼
   ├──► tm-service     (REST)  ──► PostgreSQL (schema: catnib_tm)
   │
   └──► realtime-hub   (WS)    ──► (no DB)
              │
              │ Consumes Kafka events
              ▼
            Kafka ◄─────── Services publish RoutableEvent
```

### 2.2 Desktop Runtime Topology

```
Electron Renderer (React + OTel SDK)
   │
   │  HTTP (localhost:8085)
   ▼
desktop-bundle (single JVM)
   ├── editor components
   ├── tm components
   ├── realtime-hub components
   ├── InMemoryEventBus (replaces Kafka)
   └── OTel Java Agent (exporter=none, MDC only)
              │
              ▼
        Logback → ~/.catnib-poc/logs/
```

### 2.3 New Components Requiring Instrumentation

| Component | Technology | OTel Instrumentation | Notes |
|-----------|------------|---------------------|-------|
| **Traefik** | Go | Native OTel integration (built-in) | Just enable in config |
| **Realtime Hub** | Spring Boot (Java 25) | Java Agent auto-instrumentation | Like other services |
| **WebSocket Protocol** | Raw WS + JSON | **Custom context propagation** | Hub must manually handle |
| **Kafka** | Apache Kafka 4.1.1 | Java Agent auto-instrumentation | **Verify early** — edge cases exist |
| **Redis** | Redis 8.4 | Java Agent auto-instrumentation | For rate limiting/caching |

### 2.4 Deployment Mode Differences

| Aspect | SaaS Mode | Desktop Mode |
|--------|-----------|--------------|
| **Entry Point** | Traefik (creates ingress spans) | Direct to backend (no gateway spans) |
| **Trace Export** | OTLP to Collector → Backend | Disabled (`exporter=none`) |
| **Log Correlation** | MDC + optional OTLP log export | MDC + Logback file output |
| **Kafka** | Real Kafka with header propagation | InMemoryEventBus (trace context in payload) |
| **WS Hub** | Separate service | Embedded in desktop-bundle |
| **Collector** | Required (cloud-hosted) | **Not required** (no export) |

---

## 3. The Complete Trace Flow

### 3.1 Why Understanding the Flow Matters

Before implementing, you need a clear mental model of how a single user action propagates through all system layers. This example traces a **document save** operation end-to-end.

### 3.2 Example: User Saves Document

> [!WARNING]
> This is a **hypothetical example** to illustrate trace propagation concepts. The APIs shown here do not exist and must not be implemented. The actual document save operation in Catnib will look entirely different.

```
1. Frontend (Browser)
   └── User clicks "Save"
       └── Create span: "Save Document" (traceId: abc123)
           └── fetch('/api/documents/123', { headers: { traceparent: 'abc123...' } })

2. Traefik Gateway
   └── Receives request with traceparent header
       └── Creates ingress span (child of abc123): "POST /api/documents/123"
           └── ForwardAuth to auth-proxy (validates JWT)
           └── Forwards to editor-service with traceparent preserved

3. Editor Service
   └── OTel Java Agent extracts traceparent from HTTP headers
       └── Creates server span: "EditorService.saveDocument"
           └── Database write span: "INSERT INTO documents"
           └── gRPC call to TM service for lookup
               └── Client span: "TmService.lookupMatches"
                   └── trace context injected into gRPC metadata

4. TM Service
   └── OTel Java Agent extracts trace context from gRPC metadata
       └── Server span: "TmService.lookupMatches"
           └── Database query span: "SELECT ... FROM translation_units"
           └── Returns matches

5. Editor Service (continued)
   └── Transaction complete
       └── Publishes RoutableEvent to Kafka topic 'realtime.doc'
           └── Producer span: "Kafka.produce topic=realtime.doc"
               └── Trace context injected into Kafka headers
       └── Returns REST response to Traefik

6. Traefik Gateway
   └── Forwards response to browser
       └── Ingress span ends

7. Frontend (Browser)
   └── Receives response
       └── "Save Document" span ends
       └── UI updates optimistically

8. Realtime Hub (async, separate trace linkage)
   └── Consumer span: "Kafka.consume topic=realtime.doc"
       └── Extracts trace context from Kafka headers
       └── Creates NEW span: "WebSocket.fanout"
           └── **LINK** to original trace abc123 (not parent-child!)
           └── For each subscribed connection:
               └── WS message includes { originTraceId: 'abc123', ... }

9. Other Frontend Clients
   └── Receive WS message with originTraceId
       └── Create span: "Apply Remote Update"
           └── **LINK** to originTraceId
```

### 3.3 The "One Trace" Mental Model Breaks at Two Places

Your flow has two boundaries where a "single synchronous trace tree" stops being a clean fit:

#### 3.3.1 Kafka Publish/Consume is Async

The Kafka publish happens *during* the request, but the consume and fan-out happen *after* the HTTP response has been sent. If you make the consumer span a child of the producer span, you create a misleading timeline where work continues after the request "completed."

**Solution:** Use either:
- **Child spans** if the work is truly part of the same causal chain and happens before the response
- **Span Links** if the work happens asynchronously after the response (recommended for fan-out)

#### 3.3.2 WebSocket Fan-Out to Other Clients

Those other frontends didn't cause the original request. Their UI update spans should not appear as "children" of the originating user's action — that's semantically wrong.

**Solution:** The hub's fan-out spans **link** to the original trace (causality) but start their own trace (independence).

### 3.4 Result: Full-Stack Correlation Without Lying About Causality

With links properly implemented, you can query a trace backend for trace `abc123` and see:
- The REST request path (Traefik → Editor → TM)
- The Kafka publication that triggered the update
- The hub fanout work **linked** to the same trace
- UI update spans on other clients **linked** to the same trace

This is "full-stack observability" that accurately represents what happened.

---

## 4. Backend Module Structure

Understanding the module structure is essential for determining where to add instrumentation.

### 4.1 Gradle Multi-Module Hierarchy

```
backend/
├── build.gradle                    # Root build config (plugins, versions)
├── settings.gradle                 # Module includes
├── common-infrastructure/          # Shared utilities (no service dependencies)
├── contracts/                      # gRPC protobuf definitions
├── editor-service/                 # User-facing REST API + gRPC client
├── tm-service/                     # Translation Memory CRUD + gRPC server
└── desktop-bundle/                 # Combines all for single-JAR desktop mode
```

### 4.2 Module Dependency Rules (Enforced by ArchUnit)

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              desktop-bundle                                 │
│  (Combines all modules for single-process desktop deployment)               │
│  Can import: common, contracts, editor, tm                                  │
└─────────────────────────────────────────────────────────────────────────────┘
                  │                                    │
                  ▼                                    ▼
┌─────────────────────────────────┐  ┌─────────────────────────────────────────┐
│         editor-service          │  │              tm-service                 │
│  User-facing REST endpoints     │  │  Translation memory CRUD                │
│  gRPC CLIENT to TM service      │  │  gRPC SERVER (TmHelloService)           │
│  Event publishing (Kafka/mem)   │  │  Database: PostgreSQL (SaaS) or SQLite  │
│  Can import: common, contracts  │  │  Can import: common, contracts          │
│  CANNOT import: tm, desktop     │  │  CANNOT import: editor, desktop         │
└─────────────────────────────────┘  └─────────────────────────────────────────┘
                  │                                    │
                  └──────────────────┬─────────────────┘
                                     ▼
┌─────────────────────────────────────────────────────────────────────────────┐
│                          common-infrastructure                              │
│  Shared utilities, auto-configured via Spring Boot starter pattern          │
│  Event bus abstraction, pagination, validation, exceptions                  │
│  CANNOT import: editor, tm, desktop, contracts                              │
└─────────────────────────────────────────────────────────────────────────────┘
                                     │
                                     ▼
┌─────────────────────────────────────────────────────────────────────────────┐
│                              contracts                                      │
│  gRPC protobuf definitions (.proto files)                                   │
│  Generated Java stubs (TmHelloServiceGrpc, etc.)                            │
└─────────────────────────────────────────────────────────────────────────────┘
```

### 4.3 Where OTel Instrumentation Goes

| Module | OTel Approach | Notes |
|--------|---------------|-------|
| `common-infrastructure` | Add `logback-spring.xml` here | Shared by all modules via classpath |
| `contracts` | **None needed** | Agent auto-instruments gRPC stubs |
| `editor-service` | Java Agent at runtime | Auto-instruments REST, gRPC, Kafka |
| `tm-service` | Java Agent at runtime | Auto-instruments REST, gRPC, JDBC |
| `desktop-bundle` | Java Agent with `exporter=none` | MDC injection only, no network export |

### 4.4 Key Insight: Single Logback Config

Since all modules depend on `common-infrastructure`, a **single `logback-spring.xml`** placed there applies to all deployments. Profile activation (`desktop` vs `saas`) controls which appenders are active.

---

## 5. Traefik Gateway Observability

### 5.1 Traefik's Role in the Trace

Traefik sits at the edge and should:
1. **Create an ingress span** for every request/handshake
2. **Continue an incoming trace** if the client already sent `traceparent`

This gives you:
- Browser root span → Traefik ingress span → service spans (REST)
- Or, if the browser didn't instrument, Traefik becomes the trace root

**Design principle:** Client starts trace when you want UX visibility; otherwise edge starts it.

### 5.2 Enabling OpenTelemetry in Traefik

Traefik has **built-in OpenTelemetry support**. Enable via static configuration:

```yaml
# traefik.yml (static config)
tracing:
  serviceName: traefik-gateway
  otlp:
    http:
      endpoint: http://otel-collector:4318/v1/traces

  # Propagator formats - standardize on W3C
  propagators:
    - tracecontext  # W3C traceparent/tracestate
    - baggage       # W3C baggage for higher-level context
```

> [!IMPORTANT]
> Ensure all components use the same propagators. Mixing with B3/Jaeger headers causes **silent context loss**.

### 5.3 What Traefik Creates Automatically

For each request:
- **Ingress span** starting when request is received
- **Middleware spans** (e.g., ForwardAuth, RateLimit)
- **Backend span** for the upstream service call
- Automatically continues incoming `traceparent` headers

### 5.4 WebSocket Considerations

- **Handshake**: Traefik creates a span for the initial HTTP upgrade request
- **After upgrade**: No per-message spans (WebSocket is a stateful connection)
- The WS Hub must handle context for incoming/outgoing messages

Auth happens at handshake time. After upgrade, you no longer have per-message HTTP auth — that's why the hub must attach identity to the WS session on connect.

### 5.5 CORS Headers for Trace Context ⚠️

**This is a common "everything works locally, prod silently breaks" failure mode.**

If the SPA is served from a different origin (or preflight is triggered), you **must** explicitly allow trace headers:

```yaml
# Traefik middleware
http:
  middlewares:
    cors-headers:
      headers:
        accessControlAllowHeaders:
          - traceparent
          - tracestate
          - baggage
          - Content-Type
          - Authorization
```

**Why this matters:** Adding custom headers (like `traceparent`) to a `fetch` request can trigger CORS preflight. If the server doesn't explicitly allow these headers, **the browser silently drops them** and trace correlation breaks.

The OTel demo documentation explicitly calls out CORS configuration for browser → collector scenarios; the same principle applies for browser → gateway.

---

## 6. Backend Services Instrumentation

### 6.1 OpenTelemetry Java Agent

Use the Java Agent for zero-code instrumentation of all services:

```bash
java -javaagent:opentelemetry-javaagent.jar \
     -Dotel.service.name=editor-service \
     -Dotel.exporter.otlp.endpoint=http://otel-collector:4318 \
     -Dotel.exporter.otlp.protocol=http/protobuf \
     -jar editor-service.jar
```

### 6.2 Auto-Instrumented Components

| Component | Auto-Instrumented | What It Creates |
|-----------|-------------------|-----------------|
| Spring MVC (REST) | ✅ | HTTP server spans with method, path, status, duration |
| Spring WebFlux | ✅ | Same as MVC, for reactive endpoints |
| gRPC Client | ✅ | Injects context into gRPC metadata automatically |
| gRPC Server | ✅ | Extracts context from gRPC metadata automatically |
| JDBC / JPA | ✅ | Query spans with SQL statement (sanitized) |
| Kafka Producer | ✅ | Injects context into record headers |
| Kafka Consumer | ✅ | Extracts context from record headers (**verify!**) |
| Redis (Lettuce) | ✅ | Command spans |
| Logback MDC | ✅ | `trace_id`, `span_id` automatically injected |

### 6.3 What the Java Agent Does NOT Provide

This is critical to understand — the agent is not magic:

| Need | Agent Provides | You Must Implement |
|------|---------------|-------------------|
| Log file output with rotation | ❌ | Logback RollingFileAppender |
| JSON log formatting | ❌ | Logback encoder (Logstash or custom) |
| Profile-based log levels | ❌ | Logback Spring profiles |
| Request/response body logging | ❌ | `CommonsRequestLoggingFilter` |
| WebSocket message tracing | ❌ | Custom spans in hub |
| Custom business metrics | ❌ | Manual Micrometer/OTel API |

### 6.4 Service-Specific Configuration

**Editor Service:**
```bash
-Dotel.service.name=editor-service
-Dotel.resource.attributes=deployment.environment=production,service.version=1.0.0
```

**TM Service:**
```bash
-Dotel.service.name=tm-service
-Dotel.resource.attributes=deployment.environment=production,service.version=1.0.0
```

**Realtime Hub:**
```bash
-Dotel.service.name=realtime-hub
-Dotel.resource.attributes=deployment.environment=production,service.version=1.0.0
```

### 6.5 gRPC Trace Propagation

gRPC auto-instrumentation handles context propagation automatically — no code needed:

```
editor-service                      tm-service
     │                                 │
     │ gRPC call with metadata:        │
     │   grpc-metadata-traceparent:... │
     │ ──────────────────────────────► │
     │                                 │
     │                           Extract context
     │                          Create child span
     │                                 │
     │ ◄────────────────────────────── │
```

The Java Agent instruments both `ManagedChannel` (client) and `ServerInterceptor` (server).

### 6.6 Custom Spans for Complex Operations

For operations not at auto-instrumented boundaries (e.g., complex search algorithms, batch processing), add manual spans:

```java
@Autowired
Tracer tracer;  // From io.opentelemetry.api.trace.Tracer

public SearchResult complexSearch(SearchQuery query) {
    Span span = tracer.spanBuilder("SearchMatchingTranslationUnits")
        .setAttribute("tm.id", query.tmId().toString())
        .setAttribute("search.mode", query.mode().name())
        .startSpan();
    
    try (Scope scope = span.makeCurrent()) {
        // ... complex search logic
        span.setAttribute("result.count", results.size());
        return results;
    } catch (Exception e) {
        span.setStatus(StatusCode.ERROR, e.getMessage());
        span.recordException(e);
        throw e;
    } finally {
        span.end();
    }
}
```

---

## 7. Kafka Context Propagation

### 7.1 Auto-Instrumentation Behavior

The OTel Java Agent instruments Kafka producer/consumer:

**Producer Side:**
- Creates `PRODUCER` span
- Injects `traceparent` into Kafka record headers

**Consumer Side:**
- Creates `CONSUMER` span
- Extracts context from record headers
- Links or parents consumer span to producer context

### 7.2 ⚠️ Verification Required

> [!CAUTION]
> Kafka context propagation is known to have edge cases with Spring Kafka + OTel agent combinations. **Verify early in development.**

There's a history of "producer adds context, consumer starts a new trace anyway" issues depending on:
- Library versions
- Spring Kafka wiring patterns
- Which instrumentation is actually active

**What can go wrong:**
- Context may not propagate if consumer uses unusual polling patterns
- Spring Kafka `@KafkaListener` with `ConcurrentKafkaListenerContainerFactory` may behave differently
- Consumer spans may start new traces instead of continuing producer trace

### 7.3 Verification Test

Run this early to confirm propagation works:

```java
@Test
void kafkaContextPropagation() {
    // Produce with explicit trace
    Span producerSpan = tracer.spanBuilder("test-produce").startSpan();
    try (Scope scope = producerSpan.makeCurrent()) {
        kafkaTemplate.send("test-topic", "message");
    }
    producerSpan.end();
    
    // Consume and verify
    @KafkaListener(topics = "test-topic")
    void consume(ConsumerRecord<String, String> record) {
        Span currentSpan = Span.current();
        // Verify: currentSpan.getSpanContext().getTraceId() == producerSpan traceId
        // Or: currentSpan has a link to producer span
    }
}
```

### 7.4 Manual Fallback: W3C Header Injection

If auto-instrumentation is unreliable, implement manual propagation:

**Producer Interceptor:**

```java
public class TraceContextProducerInterceptor implements ProducerInterceptor<String, byte[]> {
    
    private final TextMapPropagator propagator = 
        GlobalOpenTelemetry.getPropagators().getTextMapPropagator();
    
    @Override
    public ProducerRecord<String, byte[]> onSend(ProducerRecord<String, byte[]> record) {
        propagator.inject(Context.current(), record.headers(), (headers, key, value) -> 
            headers.add(key, value.getBytes(StandardCharsets.UTF_8)));
        return record;
    }
}
```

### 7.5 RoutableEvent Trace Context

Include trace context in the `RoutableEvent` envelope for downstream correlation:

```java
public record RoutableEvent(
    UUID tenantId,
    ScopeType scopeType,     // GLOBAL, DOCUMENT, TM
    String scopeId,          // docId / tmId / null
    String eventType,
    UUID aggregateId,
    Instant timestamp,
    Object payload,
    // Trace context for correlation
    @Nullable String originTraceId,
    @Nullable String originSpanId
) {
    public static RoutableEvent from(DomainEvent event, ScopeType scope, String scopeId) {
        Span currentSpan = Span.current();
        SpanContext ctx = currentSpan.getSpanContext();
        return new RoutableEvent(
            TenantContext.getCurrentTenantId(),
            scope,
            scopeId,
            event.eventType(),
            UUID.fromString(event.aggregateId()),
            event.timestamp(),
            event.payload(),
            ctx.isValid() ? ctx.getTraceId() : null,
            ctx.isValid() ? ctx.getSpanId() : null
        );
    }
}
```

---

## 8. WebSocket Hub Tracing

### 8.1 The WebSocket Header Limitation

> [!IMPORTANT]
> The browser WebSocket API does **not** allow setting custom headers on the initial handshake. You can only set cookies and `Sec-WebSocket-Protocol`.

This means you **cannot** just add `traceparent` to the WebSocket handshake like you do for `fetch`. You need a strategy.

### 8.2 Three Viable Strategies (Pick One)

#### Strategy A: Accept Traefik as Root (Simplest — Recommended)

- Let Traefik create a new trace for the WS handshake
- Don't try to link the WS session to any prior browser trace

**Pros:** Simplest, no protocol hacks, robust
**Cons:** WS session trace isn't linked to the browser action that opened the connection

**This is usually fine because:**
- The WS connection is long-lived
- Individual operations on the connection are what matter
- Linking the session to a specific prior request is rarely needed

#### Strategy B: First Message Carries Context

```javascript
ws.onopen = () => {
    ws.send(JSON.stringify({
        type: 'init',
        traceparent: getTraceparent()
    }));
};
```

**Pros:** Links WS session to browser trace
**Cons:** More complex, requires protocol extension

#### Strategy C: Query Parameter (Least Recommended)

```javascript
new WebSocket(`wss://app/ws?traceparent=${encodeURIComponent(traceparent)}`);
```

**Pros:** Simple
**Cons:** URL logging risks (trace context in logs), inventing conventions

### 8.3 Handshake Tracing

The WebSocket handshake is a standard HTTP request. Traefik creates an ingress span, and the hub receives trace context via `traceparent` header (if the request came from another service, not the browser).

```java
@Component
public class WsHandshakeInterceptor implements HandshakeInterceptor {
    
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ..., Map<String, Object> attributes) {
        // Extract trace context from handshake headers
        Context context = GlobalOpenTelemetry.getPropagators().getTextMapPropagator()
            .extract(Context.root(), request.getHeaders(), 
                (headers, key) -> headers.getFirst(key));
        
        // Store in session attributes for later use
        attributes.put("otel.context", context);
        
        return true;  // Allow handshake
    }
}
```

### 8.4 Per-Message Spans (Subscription/Unsubscription)

Client-originated WS messages (subscribe, unsub) should create spans:

```java
public void handleMessage(WebSocketSession session, TextMessage message) {
    WsProtocolMessage parsed = objectMapper.readValue(message.getPayload(), WsProtocolMessage.class);
    
    Span span = tracer.spanBuilder("ws." + parsed.type())
        .setAttribute("session.id", session.getId())
        .setAttribute("ws.message.type", parsed.type())
        .startSpan();
    
    try (Scope scope = span.makeCurrent()) {
        switch (parsed.type()) {
            case "sub" -> handleSubscribe(session, parsed);
            case "unsub" -> handleUnsubscribe(session, parsed);
        }
    } finally {
        span.end();
    }
}
```

### 8.5 Kafka → WS Fan-Out with Span Links

This is where Span Links shine. The hub consumes a Kafka event and fans out to clients:

```java
@KafkaListener(topics = "realtime.doc")
void onDocumentEvent(ConsumerRecord<String, RoutableEvent> record) {
    RoutableEvent event = record.value();
    
    // Create consumer span
    Span consumerSpan = tracer.spanBuilder("ws.hub.consume")
        .setAttribute("kafka.topic", record.topic())
        .setAttribute("event.type", event.eventType())
        .startSpan();
    
    try (Scope scope = consumerSpan.makeCurrent()) {
        Set<WebSocketSession> sessions = subscriptionRegistry.getSubscribers(
            event.scopeType(), event.scopeId());
        
        // Create fan-out span with LINK to origin (not parent)
        SpanContext originContext = createSpanContext(event.originTraceId(), event.originSpanId());
        
        Span fanoutSpan = tracer.spanBuilder("ws.hub.fanout")
            .addLink(originContext)  // Link, not parent!
            .setAttribute("fanout.count", sessions.size())
            .setAttribute("event.type", event.eventType())
            .startSpan();
        
        try (Scope fanoutScope = fanoutSpan.makeCurrent()) {
            WsMessage wsMessage = WsMessage.builder()
                .type("evt")
                .topic(event.scopeType().name().toLowerCase())
                .id(event.scopeId())
                .eventType(event.eventType())
                .eventId(UUID.randomUUID().toString())
                .payload(event.payload())
                .originTraceId(event.originTraceId())  // Include for client-side linking
                .build();
            
            String json = objectMapper.writeValueAsString(wsMessage);
            for (WebSocketSession session : sessions) {
                session.sendMessage(new TextMessage(json));
            }
        } finally {
            fanoutSpan.end();
        }
    } finally {
        consumerSpan.end();
    }
}

private SpanContext createSpanContext(String traceId, String spanId) {
    if (traceId == null || spanId == null) {
        return SpanContext.getInvalid();
    }
    return SpanContext.createFromRemoteParent(
        traceId.toLowerCase(),
        spanId.toLowerCase(),
        TraceFlags.getSampled(),
        TraceState.getDefault()
    );
}
```

---

## 9. React Frontend Instrumentation

### 9.1 OTel Browser SDK Setup

```typescript
// src/telemetry.ts
import { WebTracerProvider } from '@opentelemetry/sdk-trace-web';
import { BatchSpanProcessor, SimpleSpanProcessor } from '@opentelemetry/sdk-trace-base';
import { OTLPTraceExporter } from '@opentelemetry/exporter-trace-otlp-http';
import { ConsoleSpanExporter } from '@opentelemetry/sdk-trace-base';
import { registerInstrumentations } from '@opentelemetry/instrumentation';
import { getWebAutoInstrumentations } from '@opentelemetry/auto-instrumentations-web';
import { Resource } from '@opentelemetry/resources';
import { SemanticResourceAttributes } from '@opentelemetry/semantic-conventions';
import { ZoneContextManager } from '@opentelemetry/context-zone';
import { W3CTraceContextPropagator } from '@opentelemetry/core';

const isDesktop = typeof window !== 'undefined' && 'electronAPI' in window;
const isProduction = import.meta.env.PROD;

export function initTelemetry() {
    const resource = new Resource({
        [SemanticResourceAttributes.SERVICE_NAME]: 'web-client',
        [SemanticResourceAttributes.SERVICE_VERSION]: '1.0.0',
        'deployment.mode': isDesktop ? 'desktop' : 'saas',
    });

    const provider = new WebTracerProvider({ resource });

    // Context propagation for async operations
    provider.register({
        contextManager: new ZoneContextManager(),
        propagator: new W3CTraceContextPropagator(),
    });

    // Exporter selection based on deployment mode
    if (isDesktop) {
        // Desktop: No export (context propagation only)
        // Still enable SDK so traceparent headers are injected into fetch
        if (!isProduction) {
            provider.addSpanProcessor(new SimpleSpanProcessor(new ConsoleSpanExporter()));
        }
    } else {
        // SaaS: Export to collector via backend proxy
        const exporter = new OTLPTraceExporter({
            url: '/api/telemetry/v1/traces',  // Proxied by Vite/Traefik to collector
        });
        provider.addSpanProcessor(new BatchSpanProcessor(exporter));
    }

    // Auto-instrumentation for fetch, document load, etc.
    registerInstrumentations({
        instrumentations: [
            getWebAutoInstrumentations({
                '@opentelemetry/instrumentation-fetch': {
                    propagateTraceHeaderCorsUrls: [
                        /localhost/,
                        /api\./,
                        // Add production domain patterns
                    ],
                },
                '@opentelemetry/instrumentation-document-load': {},
                '@opentelemetry/instrumentation-user-interaction': {},
            }),
        ],
    });
}

// Call in main.tsx before rendering
initTelemetry();
```

### 9.2 CORS and Trace Header Propagation ⚠️

The browser SDK will only send `traceparent` headers if CORS allows:

1. **Traefik must include `traceparent`, `tracestate`, `baggage` in `Access-Control-Allow-Headers`**
2. **Configure `propagateTraceHeaderCorsUrls`** in fetch instrumentation to specify which URLs should receive trace headers

Without proper CORS config, trace context is silently dropped and your traces break at the browser→gateway boundary.

### 9.3 Custom Spans for User Actions

```typescript
import { trace, SpanStatusCode } from '@opentelemetry/api';

const tracer = trace.getTracer('web-client');

async function saveDocument(document: Document) {
    const span = tracer.startSpan('Save Document', {
        attributes: {
            'document.id': document.id,
            'document.title': document.title,
        },
    });

    return trace.with(trace.setSpan(trace.context.active(), span), async () => {
        try {
            const result = await api.saveDocument(document);
            span.setStatus({ code: SpanStatusCode.OK });
            return result;
        } catch (error) {
            span.setStatus({ code: SpanStatusCode.ERROR, message: error.message });
            span.recordException(error);
            throw error;
        } finally {
            span.end();
        }
    });
}
```

### 9.4 WebSocket Message Correlation

When receiving WS messages with `originTraceId`, create linked spans:

```typescript
ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    
    if (message.type === 'evt') {
        const span = tracer.startSpan('Apply Remote Update', {
            links: message.originTraceId ? [{
                context: {
                    traceId: message.originTraceId,
                    spanId: '0000000000000000',  // Unknown but required
                    traceFlags: 1,
                },
            }] : [],
            attributes: {
                'event.type': message.eventType,
                'origin.traceId': message.originTraceId || 'unknown',
            },
        });
        
        try {
            applyUpdate(message.payload);
            span.setStatus({ code: SpanStatusCode.OK });
        } finally {
            span.end();
        }
    }
};
```

---

## 10. Desktop Mode Strategy

### 10.1 Design Principle: No Collector on Desktop

The feedback to "run a local collector on desktop" was analyzed and **rejected**.

**Why not a local collector?**

| Factor | Impact |
|--------|--------|
| Memory footprint | OTel Collector uses 100-500MB at baseline |
| Desktop bundle already uses | JVM (200-400MB) + Electron (50-100MB) + Chromium (200+MB) |
| Result | 25-50% memory increase for minimal benefit |
| Benefit for single user | Almost none — trace visualization isn't needed locally |

For a single-user desktop application:
- ❌ **Trace visualization** — not needed (single user, no distributed debugging)
- ❌ **Metric aggregation** — not needed (no fleet-wide analysis)
- ✅ **Log correlation** — IS needed (for debugging when users share logs)

### 10.2 The Simpler Desktop Approach

```
┌─────────────────────────────────────────────────────────────────┐
│  Desktop Architecture (No Collector)                            │
├─────────────────────────────────────────────────────────────────┤
│                                                                 │
│  Java Backend (desktop-bundle.jar)                              │
│  ┌───────────────────────────────────────────────────────────┐  │
│  │  OpenTelemetry Java Agent                                 │  │
│  │  - Creates spans internally (for MDC injection)           │  │
│  │  - otel.traces.exporter=none (no network export)          │  │
│  │  - otel.logs.exporter=none                                │  │
│  └───────────────────────────────────────────────────────────┘  │
│                          │                                      │
│                          ▼                                      │
│  ┌───────────────────────────────────────────────────────────┐  │
│  │  Logback (logback-spring.xml)                             │  │
│  │  - %X{trace_id} %X{span_id} in log pattern                │  │
│  │  - RollingFileAppender → ~/.catnib-poc/logs/              │  │
│  └───────────────────────────────────────────────────────────┘  │
│                                                                 │
└─────────────────────────────────────────────────────────────────┘
```

**Benefits:**
- Zero additional memory overhead
- Trace correlation IDs in logs without network export
- Standard Logback file rotation (proven, lightweight)
- Users can share log files for debugging

### 10.3 Key Insight: `exporter=none` ≠ "Disable Tracing"

Setting `otel.traces.exporter=none` disables network export but **keeps instrumentation active**:

- ✅ Spans are still created internally
- ✅ MDC injection (`trace_id`, `span_id`) works
- ✅ Context propagation to downstream calls works
- ❌ No data sent over the network

**Configuration:**

```bash
java -javaagent:opentelemetry-javaagent.jar \
     -Dotel.service.name=desktop-bundle \
     -Dotel.traces.exporter=none \
     -Dotel.metrics.exporter=none \
     -Dotel.logs.exporter=none \
     -jar desktop-bundle.jar
```

### 10.4 Electron Launcher Configuration

Update `desktop/electron/main.cjs`:

```javascript
const agentJarPath = path.join(resourcesPath, 'opentelemetry-javaagent.jar');

const backendProcess = spawn(javaPath, [
    `-javaagent:${agentJarPath}`,
    '-Dotel.service.name=desktop-bundle',
    '-Dotel.traces.exporter=none',
    '-Dotel.metrics.exporter=none',
    '-Dotel.logs.exporter=none',
    '-Dspring.profiles.active=desktop',
    '-jar',
    path.join(resourcesPath, 'desktop-bundle.jar')
], { cwd: resourcesPath });
```

### 10.5 React in Electron

The OTel SDK should still be enabled for context propagation:

```typescript
// In telemetry.ts
if (isDesktop) {
    // Still enable SDK for context propagation
    // This ensures traceparent headers are sent to backend
    if (isDevelopment) {
        provider.addSpanProcessor(new SimpleSpanProcessor(new ConsoleSpanExporter()));
    }
    // In production: No span processor = no export, but context still propagated
}
```

### 10.6 InMemoryEventBus Trace Context

For desktop mode, the `InMemoryEventBus` replaces Kafka. Trace context must be preserved:

```java
@Override
public void publish(String topic, DomainEvent event) {
    Span currentSpan = Span.current();
    SpanContext ctx = currentSpan.getSpanContext();
    
    // Wrap event with trace context
    TracedEvent traced = new TracedEvent(event, 
        ctx.isValid() ? ctx.getTraceId() : null,
        ctx.isValid() ? ctx.getSpanId() : null);
    
    executor.submit(() -> {
        for (Consumer<DomainEvent> handler : subscribers.getOrDefault(topic, List.of())) {
            try {
                // Restore context for handler execution
                Span handlerSpan = tracer.spanBuilder("InMemoryEventBus.handle")
                    .addLink(createSpanContext(traced.traceId(), traced.spanId()))
                    .startSpan();
                try (Scope scope = handlerSpan.makeCurrent()) {
                    handler.accept(event);
                } finally {
                    handlerSpan.end();
                }
            } catch (Exception e) {
                log.error("Error in event handler for topic {}: {}", topic, e.getMessage(), e);
            }
        }
    });
}
```

---

## 11. Logging Architecture

### 11.1 Single Logback Configuration

Place in `common-infrastructure/src/main/resources/logback-spring.xml`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <springProperty scope="context" name="appName" source="spring.application.name"/>
    
    <!-- Pattern with OTel correlation IDs -->
    <!-- trace_id and span_id are populated by the Java Agent automatically -->
    <property name="LOG_PATTERN" 
        value="%d{ISO8601} [%thread] %-5level %logger{36} [${appName}] [trace=%X{trace_id:-none} span=%X{span_id:-none}] - %msg%n"/>
    
    <!-- Console Appender (all modes) -->
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>${LOG_PATTERN}</pattern>
        </encoder>
    </appender>
    
    <!-- File Appender (desktop mode only) -->
    <springProfile name="desktop">
        <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
            <file>${user.home}/.catnib-poc/logs/desktop-bundle.log</file>
            <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
                <fileNamePattern>${user.home}/.catnib-poc/logs/desktop-bundle.%d{yyyy-MM-dd}.%i.log</fileNamePattern>
                <maxFileSize>10MB</maxFileSize>
                <maxHistory>7</maxHistory>
                <totalSizeCap>100MB</totalSizeCap>
            </rollingPolicy>
            <encoder>
                <charset>UTF-8</charset>
                <pattern>${LOG_PATTERN}</pattern>
            </encoder>
        </appender>
        
        <root level="INFO">
            <appender-ref ref="CONSOLE"/>
            <appender-ref ref="FILE"/>
        </root>
    </springProfile>
    
    <!-- SaaS mode: Console only (container logs collected externally) -->
    <springProfile name="saas">
        <root level="INFO">
            <appender-ref ref="CONSOLE"/>
        </root>
    </springProfile>
</configuration>
```

### 11.2 JSON Logging for SaaS (Optional)

For structured log aggregation in Kubernetes/cloud environments:

```xml
<springProfile name="saas">
    <appender name="CONSOLE_JSON" class="ch.qos.logback.core.ConsoleAppender">
        <encoder class="net.logstash.logback.encoder.LogstashEncoder">
            <includeMdcKeyName>trace_id</includeMdcKeyName>
            <includeMdcKeyName>span_id</includeMdcKeyName>
        </encoder>
    </appender>
    
    <root level="INFO">
        <appender-ref ref="CONSOLE_JSON"/>
    </root>
</springProfile>
```

### 11.3 Request/Response Logging (Dev Only)

Issue #5 requires request/response body logging for debugging. **This is separate from OTel** — spans capture metadata (method, path, duration, status) but NOT bodies.

```java
@Bean
@Profile("dev")
CommonsRequestLoggingFilter requestLoggingFilter() {
    CommonsRequestLoggingFilter filter = new CommonsRequestLoggingFilter();
    filter.setIncludeQueryString(true);
    filter.setIncludePayload(true);
    filter.setMaxPayloadLength(10000);
    filter.setIncludeHeaders(true);
    filter.setAfterMessagePrefix("REQUEST DATA: ");
    return filter;
}
```

> [!WARNING]
> Request body logging should **NEVER** be enabled in production. It exposes PII, secrets, and dramatically increases log volume.

---

## 12. Configuration Reference

### 12.1 Environment Variables (SaaS)

| Variable | Service | Value |
|----------|---------|-------|
| `OTEL_SERVICE_NAME` | editor-service | `editor-service` |
| `OTEL_SERVICE_NAME` | tm-service | `tm-service` |
| `OTEL_SERVICE_NAME` | realtime-hub | `realtime-hub` |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | All | `http://otel-collector:4318` |
| `OTEL_EXPORTER_OTLP_PROTOCOL` | All | `http/protobuf` |
| `OTEL_TRACES_EXPORTER` | All | `otlp` |
| `OTEL_METRICS_EXPORTER` | All | `otlp` |
| `OTEL_LOGS_EXPORTER` | All | `none` (use Logback instead) |

### 12.2 JVM Properties (Desktop)

```bash
-Dotel.service.name=desktop-bundle
-Dotel.traces.exporter=none
-Dotel.metrics.exporter=none
-Dotel.logs.exporter=none
```

### 12.3 Traefik Static Config

```yaml
tracing:
  serviceName: traefik-gateway
  otlp:
    http:
      endpoint: http://otel-collector:4318/v1/traces
  propagators:
    - tracecontext
    - baggage
```

### 12.4 OTel Collector Configuration

```yaml
receivers:
  otlp:
    protocols:
      http:
        endpoint: 0.0.0.0:4318
      grpc:
        endpoint: 0.0.0.0:4317

processors:
  batch:
    timeout: 5s
    send_batch_size: 1024

exporters:
  # Choose your backend
  otlp/tempo:
    endpoint: tempo:4317
    tls:
      insecure: true
  otlp/jaeger:
    endpoint: jaeger:4317
    tls:
      insecure: true

service:
  pipelines:
    traces:
      receivers: [otlp]
      processors: [batch]
      exporters: [otlp/tempo]
    metrics:
      receivers: [otlp]
      processors: [batch]
      exporters: [prometheus]
```

---

## 13. Local Verification Setup

### 13.1 Why You Need Local Verification

Before deploying to production, verify traces locally. This catches:
- CORS misconfigurations
- Protocol mismatches (port 4317 vs 4318)
- Context propagation failures
- Missing instrumentation

### 13.2 Recommended: .NET Aspire Dashboard

Despite the name, this is a standalone, **cross-platform OTLP viewer** that accepts data from any OTel-instrumented app (Java, Node, Go, etc.). It excels over Jaeger because it shows **Traces + Metrics + Logs** in a single UI.

```bash
docker run --rm -d \
  --name local-otel-dashboard \
  -p 18888:18888 \
  -p 4317:18889 \
  -p 4318:18890 \
  -e ASPIRE_ALLOW_UNSECURED_TRANSPORT=true \
  -e DOTNET_DASHBOARD_UNSECURED_ALLOW_ANONYMOUS=true \
  mcr.microsoft.com/dotnet/nightly/aspire-dashboard:latest
```

- **UI URL:** http://localhost:18888
- **OTLP gRPC:** `localhost:4317` (mapped internally to 18889)
- **OTLP HTTP:** `localhost:4318` (mapped internally to 18890)

### 13.3 Configuring Services for Local Dashboard

Add these JVM arguments when running in "Dashboard Mode":

```bash
-Dotel.exporter.otlp.endpoint=http://localhost:4318
-Dotel.exporter.otlp.protocol=http/protobuf
-Dotel.traces.exporter=otlp
-Dotel.metrics.exporter=otlp
-Dotel.logs.exporter=otlp
```

### 13.4 Verification Workflow

1. Start the dashboard: `docker run ...`
2. Launch the backend service with OTel flags
3. Perform actions in the app (search, save, etc.)
4. Open http://localhost:18888 to see:
   - **Traces:** Full flame graphs of requests
   - **Metrics:** JVM metrics, connection pools
   - **Logs:** Structured logs correlated with traces

### 13.5 Alternative: Jaeger (Traces Only)

If you only need traces:

```bash
docker run --rm -d \
  --name jaeger \
  -p 16686:16686 \
  -p 4317:4317 \
  -p 4318:4318 \
  -e COLLECTOR_OTLP_ENABLED=true \
  jaegertracing/all-in-one:latest
```

- **UI:** http://localhost:16686
- **Cons:** No metrics, basic log support

### 13.6 What to Validate Early

Run these checks to prevent "weeks of confusion":

1. **REST propagation**
   - Confirm browser sends `traceparent` header
   - Confirm Traefik continues the trace (not starting a new root)
   - Confirm service span has the same trace ID

2. **gRPC propagation**
   - Confirm tm-service spans have the same trace ID as editor-service

3. **Kafka propagation**
   - Confirm consumer span links/continues from producer span
   - If hub starts a new unrelated trace ID, you need the manual fallback

---

## 14. Production Considerations

### 14.1 REST is Source of Truth (Events are Hints)

> [!IMPORTANT]
> WebSocket events are **optimistic hints**, not the source of truth. The REST API always returns authoritative state.

Design events as cache invalidation signals, not data payloads:

| Approach | Pattern | When to Use |
|----------|---------|-------------|
| **Events as hints** | WS message says "document changed", client refetches via REST | Most cases — simpler, always consistent |
| **Events as data** | WS message contains full updated document | Only for high-frequency, low-latency needs (e.g., cursor positions) |

**On reconnect:**
- Client refetches document/TM state via REST (full resync)
- Hub resumes subscriptions
- No "replay missed events" complexity needed

### 14.2 Outbox Pattern — When It Matters (and Doesn't)

The outbox pattern ensures events aren't lost if the app crashes after DB commit but before Kafka publish. But this complexity is **overkill for many realtime events**.

#### Events Where Outbox is Overkill

For **ephemeral UI hints** — cursor position, presence indicators, typing status, segment edit broadcasts — dropping an event causes momentary UI staleness that self-corrects:

- The next REST request retrieves the current state from the database
- The next user action triggers a new event
- No downstream system depends on these events to update its own persistent state

These events are "nice-to-have realtime hints," not the source of truth. **Skip the outbox for these.**

#### Events Where Outbox Matters

Use the outbox pattern when:

- **Downstream systems depend on events for their own persistent state** (e.g., search indexer, analytics pipeline)
- **Event-driven workflows**: a missed event means a workflow step is skipped
- **Audit logs**: if events form a compliance-critical audit trail
- **Cross-service synchronization**: service B updates its DB based on service A's events

**Rule of thumb:** If the event's only consumer is browser state that will be refetched anyway, outbox adds complexity without benefit.

### 14.3 Observability Metrics to Capture

Production realtime systems require visibility beyond traces. Instrument these metrics:

| Category | Metric | Purpose |
|----------|--------|---------|
| **Connections** | `ws.connections.active` | Per-tenant connection counts |
| **Fan-out** | `ws.fanout.events.total` | Events/sec delivered |
| **Drops** | `ws.fanout.drops.total` | Events that couldn't be delivered (backpressure) |
| **Subscriptions** | `ws.subscriptions.active` | Subscription registry size |
| **Kafka lag** | `kafka.consumer.lag` | Hub consumer falling behind |
| **Auth** | `ws.auth.failures` | Handshake auth failure rate |
| **Connection health** | `ws.ping.latency` | Ping/pong roundtrip time |

#### Correlation IDs Through the Stack

Ensure trace IDs propagate through:
```
Browser → Traefik → Services → Kafka → Hub → WS Message
```

This allows querying: "Show me all spans related to this user action, including the async fan-out."

### 14.4 Authorization Caching for Subscriptions

When a client subscribes to a document or TM, the hub must verify access. Calling the authorization service for every subscription creates latency.

**Caching Strategy:**

```java
@Component
public class AuthorizationCache {
    private final Cache<AuthzKey, Boolean> cache = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofSeconds(60))  // Short TTL
        .maximumSize(10_000)
        .build();
    
    public boolean canAccess(UUID tenantId, UUID userId, String resourceType, String resourceId) {
        AuthzKey key = new AuthzKey(tenantId, userId, resourceType, resourceId);
        return cache.get(key, k -> authzService.checkAccess(k).allowed());
    }
    
    // Invalidate on permission-change events
    @EventListener
    void onPermissionChanged(PermissionChangedEvent event) {
        cache.invalidate(new AuthzKey(
            event.tenantId(), event.userId(), event.resourceType(), event.resourceId()));
    }
}
```

**Key design decisions:**
- **Short TTL (30-60s):** Limits stale permissions window
- **Event-driven invalidation:** Permission changes trigger cache eviction
- **Cache key:** `(tenantId, userId, resourceType, resourceId)`

### 14.5 Backpressure and Payload Sizing

Collaborative editing can explode event volume. Add:

- **Throttling:** Limit cursor/presence updates to 10/sec per client
- **Coalescing:** Batch multiple edits within 50ms into single events
- **Size limits:** Reject payloads > 64KB
- **Batched frames:** Send delta batches every 100ms instead of per-keystroke

---

## 15. Implementation Roadmap

### Phase 1: Backend Basics (2-3 days)

1. **Add OTel Java Agent** to Gradle build
   - Download JAR to `build/` directory
   - Update launch scripts

2. **Create `logback-spring.xml`** in `common-infrastructure`
   - Profile-based appenders (console, file)
   - Include `trace_id`, `span_id` in pattern

3. **Configure services** with OTel properties
   - VS Code launch configs
   - Electron launcher

4. **Add request logging filter** (dev profile)

### Phase 2: Traefik Integration (1-2 days)

1. **Enable Traefik tracing** in static config
2. **Configure CORS headers** for trace propagation
3. **Verify end-to-end** browser → Traefik → service

### Phase 3: Kafka Verification (1-2 days)

1. **Integration test** for Kafka context propagation
2. **Implement manual fallback** if auto-instrumentation fails
3. **Update RoutableEvent** with trace context fields

### Phase 4: WebSocket Hub (2-3 days)

1. **Handshake interceptor** for initial context capture
2. **Consumer → fanout** with Span Links
3. **Include originTraceId** in WS messages

### Phase 5: React Frontend (2-3 days)

1. **Add OTel Browser SDK**
2. **Configure fetch instrumentation** with CORS URLs
3. **Custom spans** for user actions
4. **WS message correlation** with links

### Phase 6: Desktop Mode (1-2 days)

1. **Electron launcher** with OTel properties
2. **React SDK** conditional exporter
3. **InMemoryEventBus** trace context preservation
4. **Verify** log correlation in files

---

## 16. Known Caveats & Gotchas

### 16.1 OTLP Port Confusion

| Port | Protocol | When to Use |
|------|----------|-------------|
| 4317 | gRPC | Only if explicitly configured with `otel.exporter.otlp.protocol=grpc` |
| 4318 | HTTP/protobuf | **Default for Java Agent 2.0+** |

> [!CAUTION]
> Using port 4317 with default Java Agent settings causes **silent export failures** — your app appears to work but sends no telemetry. Always use 4318 unless you've explicitly set gRPC protocol.

### 16.2 `application.yml` Doesn't Configure the Java Agent

The Java Agent reads **environment variables and JVM system properties**, NOT Spring's `application.yml`:

```yaml
# WRONG - Java Agent ignores this
otel:
  logs:
    exporter: logging
  traces:
    exporter: none
```

Use `-D` properties or environment variables instead.

### 16.3 MDC Injection Requires Active Spans

If you disable tracing entirely (not just export), MDC injection won't work:

- `exporter=none` ≠ "disable tracing entirely"
- Spans are still created internally
- Only network export is disabled

### 16.4 Spring Boot Starter vs Java Agent

Two different configuration models — **don't mix them**:

| Aspect | Java Agent | Spring Boot Starter |
|--------|------------|---------------------|
| Config | Env vars / `-D` props | `application.yml` |
| Instrumentation | Bytecode (broader) | Library (narrower) |
| Native Image | ❌ Not compatible | ✅ Compatible |

Pick one approach per service.

### 16.5 Kafka Consumer Context Loss

Known issue in some configurations:
- Spring Kafka `@KafkaListener` with `ConcurrentKafkaListenerContainerFactory`
- Consumer spans may start new traces instead of continuing producer trace

**Verification is essential** before relying on auto-instrumentation.

### 16.6 WebSocket Header Limitation

Browsers cannot set custom headers on WebSocket handshake. Workarounds:
1. Query parameter (security/logging concerns)
2. First message carries context
3. Accept Traefik as trace root (simplest, recommended)

### 16.7 Desktop Memory Constraints

- **No local collector** — 100MB+ overhead not justified for single user
- Use `exporter=none` with MDC-only correlation
- Logs are sufficient for debugging

---

## 17. Issue Resolution Summary

| Issue | Solution | Status |
|-------|----------|--------|
| **#2: Missing Logging Configuration** | `logback-spring.xml` with trace correlation, profile-based appenders | To Implement |
| **#5: No Request/Response Logging** | `CommonsRequestLoggingFilter` for dev profile (separate from OTel) | To Implement |
| **#19: No Application Name in Log Output** | `${spring.application.name}` in Logback pattern + `OTEL_SERVICE_NAME` | To Implement |

### What OTel Java Agent Provides

- ✅ Automatic spans at HTTP/gRPC/JDBC/Kafka boundaries
- ✅ MDC injection (`trace_id`, `span_id`)
- ✅ Context propagation across service boundaries
- ✅ Service name in resource attributes

### What Requires Custom Implementation

- ❌ Log file output with rotation → Logback
- ❌ JSON log formatting → Logback encoder
- ❌ Request/response body logging → Logging filter
- ❌ WebSocket message tracing → Custom spans
- ❌ Kafka → WS hub correlation → Span Links + RoutableEvent

---

## References

### OpenTelemetry

- [Java Agent Configuration](https://opentelemetry.io/docs/zero-code/java/agent/configuration/)
- [Browser SDK](https://opentelemetry.io/docs/instrumentation/js/getting-started/browser/)
- [Collector Configuration](https://opentelemetry.io/docs/collector/configuration/)
- [W3C Trace Context](https://www.w3.org/TR/trace-context/)
- [Span Links](https://opentelemetry.io/docs/concepts/signals/traces/#span-links)

### Traefik

- [OpenTelemetry Tracing](https://doc.traefik.io/traefik/v3.0/observability/tracing/opentelemetry/)
- [ForwardAuth Middleware](https://doc.traefik.io/traefik/v3.2/middlewares/http/forwardauth/)

### Related Documents

- [Original OTel Review](./2025-12-19_logs-and-otel-review.md)
- [Fullstack OTel Research](../../proof-of-concept/FULLSTACK_OPENTELEMETRY.md)
- [Traefik & WebSockets Architecture](./2026-01-06_traefik-websockets.md)
