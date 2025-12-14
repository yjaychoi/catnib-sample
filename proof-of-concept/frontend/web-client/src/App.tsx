import { useEffect, useRef } from "react";
import {
  useGetApiV1Projects,
  useGetApiV1GrpcHello,
  useGetApiV1LastEvent,
  useGetApiV1TranslationMemories,
  usePublishApiV1Event,
} from "./api/generated";
import "./App.css";

function App() {
  // Track if we've already sent the startup event
  const startupEventSent = useRef(false);

  // Editor Service APIs
  const {
    data: projectsResponse,
    isLoading: loadingProjects,
    error: projectsError,
  } = useGetApiV1Projects();
  const {
    data: grpcResponse,
    isLoading: loadingGrpc,
    error: grpcError,
  } = useGetApiV1GrpcHello({ name: "Vite" });
  const {
    data: lastEventResponse,
    isLoading: loadingEvent,
    error: eventError,
    refetch: refetchLastEvent,
  } = useGetApiV1LastEvent();

  // TM Service APIs
  const {
    data: tmsResponse,
    isLoading: loadingTMs,
    error: tmError,
  } = useGetApiV1TranslationMemories();

  // Event publishing mutation
  const publishEvent = usePublishApiV1Event();

  // Send a startup event after 2 seconds to verify EventBus functionality
  useEffect(() => {
    if (startupEventSent.current) return;

    const timer = setTimeout(() => {
      startupEventSent.current = true;
      publishEvent.mutate(
        {
          data: { message: `Frontend started at ${new Date().toISOString()}` },
        },
        {
          onSuccess: () => {
            // Refetch last event after a short delay to show the published event
            setTimeout(() => refetchLastEvent(), 500);
          },
        }
      );
    }, 2000);

    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []); // Empty deps - run only on mount

  const projects = projectsResponse?.data ?? [];
  const grpcMessage = grpcResponse?.data?.message ?? "";
  const lastEvent = lastEventResponse?.data ?? {};
  const translationMemories = tmsResponse?.data ?? [];

  return (
    <div className="app">
      <h1>Catnib Phase 0</h1>

      <section>
        <h2>Projects (Editor Service)</h2>
        {loadingProjects && <p>Loading projects...</p>}
        {projectsError && (
          <p className="error">Error: {projectsError.message}</p>
        )}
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

      <section>
        <h2>Translation Memories (TM Service)</h2>
        {loadingTMs && <p>Loading TMs...</p>}
        {tmError && <p className="error">Error: {tmError.message}</p>}
        {translationMemories.length > 0 ? (
          <ul>
            {translationMemories.map((tm) => (
              <li key={tm.id}>
                {tm.name} ({tm.sourceLang} → {tm.targetLang})
              </li>
            ))}
          </ul>
        ) : (
          !loadingTMs && <p>No TMs found. (Expected in fresh DB)</p>
        )}
      </section>

      <section>
        <h2>gRPC Probe (Editor → TM via gRPC)</h2>
        {loadingGrpc && <p>Loading...</p>}
        {grpcError && <p className="error">Error: {grpcError.message}</p>}
        {grpcMessage && <p>{grpcMessage}</p>}
      </section>

      <section>
        <h2>Event Bus (Last Event)</h2>
        {publishEvent.isPending && <p>📤 Publishing startup event...</p>}
        {publishEvent.isError && (
          <p className="error">
            Failed to publish event: {publishEvent.error.message}
          </p>
        )}
        {loadingEvent && <p>Loading...</p>}
        {eventError && <p className="error">Error: {eventError.message}</p>}
        {lastEvent.eventType ? (
          <pre>{JSON.stringify(lastEvent, null, 2)}</pre>
        ) : (
          !loadingEvent &&
          !publishEvent.isPending && (
            <p>Waiting for startup event... (auto-publishes after 2s)</p>
          )
        )}
      </section>
    </div>
  );
}

export default App;
