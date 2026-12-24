import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import axios from "axios";
import "./index.css";
import App from "./App.tsx";
import { QueryProvider } from "./app/providers/QueryProvider.tsx";
import { ErrorBoundary } from "./components/ErrorBoundary.tsx";
import { AppHotkeysProvider } from "./shared/hotkeys/HotkeysProvider.tsx";

// Use cookies for auth (required for browser-safe JWT via HttpOnly cookies).
axios.defaults.withCredentials = true;

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryProvider>
      <AppHotkeysProvider>
        <ErrorBoundary>
          <App />
        </ErrorBoundary>
      </AppHotkeysProvider>
    </QueryProvider>
  </StrictMode>
);
