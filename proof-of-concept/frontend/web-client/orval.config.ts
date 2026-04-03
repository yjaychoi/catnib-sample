import { defineConfig } from "orval";

// Desktop mode: VITE_API_URL points to desktop bundle (8085)
// SaaS mode: Fetch specs through Traefik gateway (localhost:8888)
const apiUrl = process.env.VITE_API_URL;
const isDesktopMode = !!apiUrl;

export default defineConfig(
  isDesktopMode
    ? {
        // Desktop mode: single backend serves all APIs
        desktopBundle: {
          input: `${apiUrl}/v3/api-docs`,
          output: {
            target: "./src/api/generated/desktop-bundle.ts",
            client: "react-query",
          },
        },
      }
    : {
        // SaaS mode: fetch specs through Traefik gateway with service prefixes
        editorService: {
          input: "http://localhost:8888/editor/v3/api-docs",
          output: {
            target: "./src/api/generated/editor-service.ts",
            client: "react-query",
          },
        },
        tmService: {
          input: "http://localhost:8888/tm/v3/api-docs",
          output: {
            target: "./src/api/generated/tm-service.ts",
            client: "react-query",
          },
        },
        realtimeService: {
          input: "http://localhost:8888/realtime/v3/api-docs",
          output: {
            target: "./src/api/generated/realtime-service.ts",
            client: "react-query",
          },
        },
        documentIoService: {
          input: "http://localhost:8888/document-io/v3/api-docs",
          output: {
            target: "./src/api/generated/document-io-service.ts",
            client: "react-query",
          },
        },
      }
);
