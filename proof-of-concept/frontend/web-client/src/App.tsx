import { useEffect, useState, useRef } from "react";
import {
  useGetProjects,
  useGetTranslationMemories,
  useCreateTranslationUnits,
} from "./api/generated";
import { Client } from "@stomp/stompjs";
import "./App.css";

// Detect mode: Desktop (VITE_API_URL set) vs SaaS (no VITE_API_URL)
const isDesktopMode = !!import.meta.env.VITE_API_URL;

type TranslationUnitVariant = {
  targetLang: string;
  targetSeg: string;
};

type TranslationUnitCreatedPayload = {
  payloadType: "TRANSLATION_UNIT_CREATED";
  tmId: string;
  tuId: string;
  sourceLang: string;
  sourceSeg: string;
  variants: TranslationUnitVariant[];
};

type ProjectRealtimePayload = {
  payloadType: "PROJECT_UPDATED";
  projectId: string;
  name: string;
};

type DocumentRealtimePayload = {
  payloadType: "DOCUMENT_UPDATED";
  documentId: string;
  projectId: string;
  name: string;
};

type RealtimePayload =
  | TranslationUnitCreatedPayload
  | ProjectRealtimePayload
  | DocumentRealtimePayload;

type RealtimeEvent = {
  type: "TRANSLATION_UNIT_CREATED" | "PROJECT_UPDATED" | "DOCUMENT_UPDATED";
  timestamp: string;
  resourceType: "TRANSLATION_MEMORY" | "PROJECT" | "DOCUMENT";
  resourceId: string;
  payload: RealtimePayload;
};

function App() {
  const [stompClient, setStompClient] = useState<Client | null>(null);
  const [connected, setConnected] = useState(false);
  const [events, setEvents] = useState<RealtimeEvent[]>([]);
  const [subscribedTmId, setSubscribedTmId] = useState<string | null>(null);
  const subscriptionRef = useRef<any>(null);

  // Editor Service APIs
  const {
    data: projectsResponse,
    isLoading: loadingProjects,
    error: projectsError,
  } = useGetProjects();

  // TM Service APIs
  const { data: tmsResponse, isLoading: loadingTMs, error: tmError } = useGetTranslationMemories();

  const createUnits = useCreateTranslationUnits();

  const projects = projectsResponse?.data?.items ?? [];
  const translationMemories = tmsResponse?.data?.items ?? [];

  // Setup STOMP connection
  useEffect(() => {
    // Desktop dev mode: route WebSocket through Vite so the proxy can add strict desktop auth
    // when configured. Packaged/prod desktop still talks directly to the bundled backend.
    // SaaS mode: connect through Traefik gateway
    const brokerURL = isDesktopMode
      ? import.meta.env.DEV
        ? `${window.location.protocol === "https:" ? "wss" : "ws"}://${window.location.host}/ws`
        : "ws://localhost:8085/ws"
      : "ws://localhost:8888/realtime/ws";

    const client = new Client({
      brokerURL,
      reconnectDelay: 5000,
      heartbeatIncoming: 4000,
      heartbeatOutgoing: 4000,
      onConnect: () => {
        console.log(`STOMP connected (${isDesktopMode ? "Desktop" : "SaaS"} mode)`);
        setConnected(true);
      },
      onDisconnect: () => {
        console.log("STOMP disconnected");
        setConnected(false);
      },
      onStompError: (frame) => {
        console.error("STOMP error:", frame);
      },
    });

    client.activate();
    setStompClient(client);

    return () => {
      client.deactivate();
    };
  }, []);

  // Subscribe to TM events
  const subscribeToTm = (tmId: string) => {
    if (!stompClient || !connected) {
      alert("Not connected to WebSocket");
      return;
    }

    // Unsubscribe from previous TM if any
    if (subscriptionRef.current) {
      subscriptionRef.current.unsubscribe();
    }

    // Subscribe to TM events (matches backend topic pattern: /topic/tm/{tmId})
    // This triggers gRPC ResourceAccessRequest to tm-service for authorization
    const subscription = stompClient.subscribe(`/topic/tm/${tmId}`, (message) => {
      const event = JSON.parse(message.body) as RealtimeEvent;
      console.log("Received event:", event);
      setEvents((prev) => [event, ...prev]);
    });

    subscriptionRef.current = subscription;
    setSubscribedTmId(tmId);
    setEvents([]); // Clear previous events
  };

  // Create test translation units
  const createTestUnits = () => {
    if (!subscribedTmId) {
      alert("Please subscribe to a TM first");
      return;
    }

    // Find the subscribed TM to get its source/target languages
    const subscribedTm = translationMemories.find((tm) => tm.id === subscribedTmId);
    if (!subscribedTm) {
      alert("Subscribed TM not found");
      return;
    }

    const sourceLang = subscribedTm.sourceLang!;
    const targetLang = subscribedTm.targetLangs?.[0]; // Use first target language
    if (!targetLang) {
      alert("TM has no target languages");
      return;
    }

    createUnits.mutate(
      {
        tmId: subscribedTmId,
        data: {
          units: [
            {
              sourceLang,
              sourceSeg: `Test ${Date.now()}`,
              variants: [
                {
                  targetLang,
                  targetSeg: `Translation ${Date.now()}`,
                },
              ],
            },
          ],
        },
      },
      {
        onSuccess: () => {
          console.log("Translation units created successfully");
        },
        onError: (error) => {
          console.error("Failed to create translation units:", error);
        },
      }
    );
  };

  return (
    <div className="app">
      <h1>Phase 0 - Integration Test</h1>
      <p>
        <strong>Mode:</strong> {isDesktopMode ? "Desktop (Electron)" : "SaaS (Microservices)"}
      </p>

      {/* WebSocket Status */}
      <section>
        <h2>WebSocket Status (Realtime Hub)</h2>
        <p>
          Status: {connected ? "🟢 Connected" : "🔴 Disconnected"}
          {subscribedTmId && ` | Subscribed to TM: ${subscribedTmId}`}
        </p>
      </section>

      {/* Projects */}
      <section>
        <h2>Projects (Editor Service)</h2>
        {loadingProjects && <p>Loading projects...</p>}
        {projectsError && <p className="error">Error: {projectsError.message}</p>}
        {projects.length > 0 ? (
          <ul>
            {projects.map((project) => (
              <li key={project.id}>
                {project.name} <small>({project.id})</small>
              </li>
            ))}
          </ul>
        ) : (
          !loadingProjects && <p>No projects found.</p>
        )}
      </section>

      {/* Translation Memories */}
      <section>
        <h2>Translation Memories (TM Service)</h2>
        {loadingTMs && <p>Loading TMs...</p>}
        {tmError && <p className="error">Error: {tmError.message}</p>}
        {translationMemories.length > 0 ? (
          <ul>
            {translationMemories.map((tm) => (
              <li key={tm.id}>
                {tm.name} ({tm.sourceLang} → {tm.targetLangs?.join(", ")})
                <button
                  onClick={() => subscribeToTm(tm.id!)}
                  disabled={!connected}
                  style={{ marginLeft: "10px" }}
                >
                  {subscribedTmId === tm.id ? "✓ Subscribed" : "Subscribe"}
                </button>
              </li>
            ))}
          </ul>
        ) : (
          !loadingTMs && <p>No TMs found. (Expected in fresh DB)</p>
        )}
      </section>

      {/* Event Flow Test */}
      {subscribedTmId && (
        <section>
          <h2>Event Flow Test</h2>
          <p>
            This tests: TM Service → Event Bus → Realtime Hub (
            {isDesktopMode ? "InMemory" : "Kafka"} + gRPC auth) → STOMP envelope → Frontend
          </p>
          <button onClick={createTestUnits} disabled={createUnits.isPending}>
            {createUnits.isPending ? "Creating..." : "Create Test Translation Unit"}
          </button>
          {createUnits.isError && <p className="error">Error: {createUnits.error.message}</p>}
          {createUnits.isSuccess && <p style={{ color: "green" }}>✓ Created successfully</p>}
        </section>
      )}

      {/* Event Log */}
      {events.length > 0 && (
        <section>
          <h2>Received Events ({events.length})</h2>
          <div style={{ maxHeight: "300px", overflow: "auto" }}>
            {events.map((event, i) => (
              <pre
                key={i}
                style={{
                  fontSize: "12px",
                  background: "#1a1a1a",
                  padding: "10px",
                  color: "#e0e0e0",
                  border: "1px solid #333",
                }}
              >
                {JSON.stringify(event, null, 2)}
              </pre>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

export default App;
