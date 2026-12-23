import { existsSync, readFileSync } from "node:fs";
import { defineConfig } from "orval";

// Desktop mode: VITE_API_URL points to desktop bundle (8085)
// SaaS mode: Fetch specs through Traefik gateway (localhost:8888)
const apiUrl = process.env.VITE_API_URL;
const isDesktopMode = !!apiUrl;

interface OpenApiSpec {
  paths?: Record<string, unknown>;
  components?: Record<string, Record<string, unknown>>;
}

// Which service owns a path in the merged desktop spec. The desktop bundle has no realtime REST
// endpoints, so nothing maps to realtime-service.
function owningService(path: string): string {
  if (path.startsWith("/api/translation-memories")) {
    return "tm-service";
  }
  if (/\/document-imports\/upload$|\/exports\/[^/]+\/download$/.test(path)) {
    return "document-io-service";
  }
  return "editor-service";
}

// Keep one service's paths and only the schemas those paths can reach.
function keepService(spec: OpenApiSpec, service: string): OpenApiSpec {
  const paths = Object.fromEntries(
    Object.entries(spec.paths ?? {}).filter(([path]) => owningService(path) === service)
  );
  const schemas = spec.components?.schemas ?? {};
  const reachable = new Set<string>();
  const visit = (node: unknown) => {
    const json = JSON.stringify(node) ?? "";
    for (const [, name] of json.matchAll(/"#\/components\/schemas\/([^"]+)"/g)) {
      if (!reachable.has(name)) {
        reachable.add(name);
        visit(schemas[name]);
      }
    }
  };
  visit(paths);
  visit(spec.components?.responses);
  return {
    ...spec,
    paths,
    components: {
      ...spec.components,
      schemas: Object.fromEntries(Object.entries(schemas).filter(([name]) => reachable.has(name))),
    },
  };
}

const DESKTOP_DERIVED_MARKER = "Derived from the desktop bundle spec, not from the SaaS service.";

// The desktop adapters and the TypeScript build both need the per-service clients. Without a SaaS
// stack to generate them from, derive them from the desktop spec. Real SaaS clients are kept.
function desktopDerivedClients() {
  const services = ["editor-service", "tm-service", "document-io-service", "realtime-service"];
  return Object.fromEntries(
    services
      .map((service) => ({ service, target: `./src/api/generated/${service}.ts` }))
      .filter(
        ({ target }) =>
          !existsSync(target) || readFileSync(target, "utf8").includes(DESKTOP_DERIVED_MARKER)
      )
      .map(({ service, target }) => [
        `${service}-from-desktop`,
        {
          input: {
            target: `${apiUrl}/v3/api-docs`,
            override: { transformer: (spec: OpenApiSpec) => keepService(spec, service) },
          },
          output: {
            target,
            client: "react-query" as const,
            override: { header: () => [DESKTOP_DERIVED_MARKER, "Do not edit manually."] },
          },
        },
      ])
  );
}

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
        ...desktopDerivedClients(),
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
