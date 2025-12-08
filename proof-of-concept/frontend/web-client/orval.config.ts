import { defineConfig } from "orval";

export default defineConfig({
  catnib: {
    input: "http://localhost:8080/v3/api-docs",
    output: {
      target: "./src/api/generated/catnib.ts",
      client: "react-query",
    },
  },
});
