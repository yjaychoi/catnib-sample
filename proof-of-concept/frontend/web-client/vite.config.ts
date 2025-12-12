import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig(() => {
  // Default to editor-service port 8080 for SaaS mode
  const apiTarget = process.env.VITE_API_URL || "http://localhost:8080";
  return {
    plugins: [react()],
    server: {
      proxy: {
        "/api": {
          target: apiTarget,
          changeOrigin: true,
        },
      },
    },
  };
});
