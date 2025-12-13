import { defineConfig } from "orval";

export default defineConfig({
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
});
