import { useEffect, useState } from "react";
import "./App.css";

function App() {
  const [restMessage, setRestMessage] = useState("loading...");
  const [grpcMessage, setGrpcMessage] = useState("");

  useEffect(() => {
    fetch("/api/v1/editor/ping")
      .then((res) => res.text())
      .then(setRestMessage)
      .catch((err) => setRestMessage(`error: ${err.message}`));

    fetch("/api/v1/grpc/hello?name=Vite")
      .then((res) => res.json())
      .then((body) => setGrpcMessage(body.message))
      .catch((err) => setGrpcMessage(`error: ${err.message}`));
  }, []);

  return (
    <div className="app">
      <h1>Catnib Phase 0</h1>
      <section>
        <h2>REST Ping</h2>
        <p>{restMessage}</p>
      </section>
      <section>
        <h2>gRPC via Editor → TM</h2>
        <p>{grpcMessage}</p>
      </section>
    </div>
  );
}

export default App;
