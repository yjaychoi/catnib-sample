import { defineConfig, type ProxyOptions, type UserConfig } from "vite";
import react from "@vitejs/plugin-react";
import { resolve } from "path";

/**
 * Vite Development Server Configuration
 *
 * PRODUCTION DEPLOYMENT:
 * - All API requests use relative paths (/api/xxx)
 * - Served from same origin via API gateway
 * - Gateway routes paths to appropriate microservices
 * - This config is NOT used in production builds
 *
 * LOCAL DEVELOPMENT:
 * - The Vite dev server proxy simulates the API gateway
 * - Routes /api requests to appropriate backend service(s)
 * - Set VITE_API_URL for single-backend mode (desktop bundle)
 */
export default defineConfig((): UserConfig => {
  const proxyConfig: Record<string, ProxyOptions> = {};
  const desktopAuthSecret = process.env.CATNIB_DESKTOP_SHARED_SECRET;

  const withDesktopAuth = (proxyOptions: ProxyOptions): ProxyOptions => ({
    ...proxyOptions,
    headers:
      desktopAuthSecret && desktopAuthSecret.length > 0
        ? {
            ...proxyOptions.headers,
            "X-Catnib-Desktop-Auth": desktopAuthSecret,
          }
        : proxyOptions.headers,
    configure(proxy, options) {
      proxyOptions.configure?.(proxy, options);
      if (!desktopAuthSecret) {
        return;
      }
      proxy.on("proxyReq", (proxyReq) => {
        proxyReq.setHeader("X-Catnib-Desktop-Auth", desktopAuthSecret);
      });
      proxy.on("proxyReqWs", (proxyReq) => {
        proxyReq.setHeader("X-Catnib-Desktop-Auth", desktopAuthSecret);
      });
    },
  });

  // Check for single-backend mode (desktop bundle or unified gateway)
  const apiUrl = process.env.VITE_API_URL;
  const isDesktopMode = !!apiUrl;

  if (isDesktopMode) {
    // Desktop mode: route all to one backend
    proxyConfig["/api"] = withDesktopAuth({
      target: apiUrl,
      changeOrigin: true,
    });
    proxyConfig["/blobs"] = withDesktopAuth({
      target: apiUrl,
      changeOrigin: true,
    });
    proxyConfig["/ws"] = withDesktopAuth({
      target: apiUrl,
      changeOrigin: true,
      ws: true,
    });
  } else {
    // SaaS local dev: route API requests through Traefik gateway
    const traefik = process.env.VITE_TRAEFIK_URL || "http://localhost:8888";

    // Proxy API paths to Traefik
    proxyConfig["/api"] = { target: traefik, changeOrigin: true };
    proxyConfig["/editor"] = { target: traefik, changeOrigin: true };
    proxyConfig["/document-io"] = { target: traefik, changeOrigin: true };
    proxyConfig["/tm"] = { target: traefik, changeOrigin: true };
    proxyConfig["/realtime"] = { target: traefik, changeOrigin: true };
  }

  return {
    plugins: [react()],
    server: { proxy: proxyConfig },
    resolve: {
      alias: [
        {
          // Swap the index.ts with the mode-specific index file at build time
          find: /.*\/api\/generated(\/index)?$/,
          replacement: resolve(
            __dirname,
            isDesktopMode
              ? "./src/api/generated/index-desktop.ts"
              : "./src/api/generated/index-saas.ts"
          ),
        },
      ],
    },
  };
});
