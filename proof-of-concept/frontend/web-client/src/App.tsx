import {
  useGetApiV1Projects,
  useGetApiV1GrpcHello,
  useGetApiV1LastEvent,
} from "./api/generated/editor-service";
import { useGetApiV1TranslationMemories } from "./api/generated/tm-service";
import "./App.css";

function App() {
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
  } = useGetApiV1LastEvent();

  // TM Service APIs
  const {
    data: tmsResponse,
    isLoading: loadingTMs,
    error: tmError,
  } = useGetApiV1TranslationMemories();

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
        {loadingEvent && <p>Loading...</p>}
        {eventError && <p className="error">Error: {eventError.message}</p>}
        {Object.keys(lastEvent).length > 0 ? (
          <pre>{JSON.stringify(lastEvent, null, 2)}</pre>
        ) : (
          !loadingEvent && <p>No events received yet.</p>
        )}
      </section>
    </div>
  );
}

export default App;
