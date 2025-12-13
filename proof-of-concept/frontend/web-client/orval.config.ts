import { defineConfig } from "orval";

// Desktop mode: VITE_API_URL points to desktop bundle (8085)
// SaaS mode: Separate services on 8080 (editor) and 8081 (tm)
declare const process: { env: Record<string, string | undefined> };
const apiUrl = process.env.VITE_API_URL;

export default defineConfig(
  apiUrl
    ? {
        // Desktop mode: single backend serves all APIs
        desktopBundle: {
          input: `${apiUrl}/v3/api-docs`,
          output: {
            target: "./src/api/generated/editor-service.ts",
            client: "react-query",
          },
        },
      }
    : {
        // SaaS mode: separate services
        editorService: {
          input: "http://localhost:8080/v3/api-docs",
          output: {
            target: "./src/api/generated/editor-service.ts",
            client: "react-query",
          },
        },
        tmService: {
          input: "http://localhost:8081/v3/api-docs",
          output: {
            target: "./src/api/generated/tm-service.ts",
            client: "react-query",
          },
        },
      }
);
