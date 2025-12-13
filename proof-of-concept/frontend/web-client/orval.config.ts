import { defineConfig } from "orval";
import { writeFileSync, mkdirSync, existsSync } from "fs";
import { join } from "path";

// Desktop mode: VITE_API_URL points to desktop bundle (8085)
// SaaS mode: Separate services on 8080 (editor) and 8081 (tm)
const apiUrl = process.env.VITE_API_URL;
const isDesktopMode = !!apiUrl;

const generatedDir = join(process.cwd(), "src/api/generated");
const indexPath = join(generatedDir, "index.ts");

// Determine correct index.ts content based on mode
const indexContent = isDesktopMode
  ? `// Auto-generated for Desktop mode\nexport * from "./desktop-bundle";\n`
  : `// Auto-generated for SaaS mode\nexport * from "./editor-service";\nexport * from "./tm-service";\n`;

// Generate index.ts IMMEDIATELY when config is loaded (before Orval runs)
// This ensures Vite can compile even if backend isn't ready yet
if (!existsSync(generatedDir)) {
  mkdirSync(generatedDir, { recursive: true });
}
writeFileSync(indexPath, indexContent, "utf-8");
console.log(`Pre-generated: ${indexPath}`);

// Hook to regenerate index.ts after Orval writes files (for completeness)
const generateIndex = () => {
  writeFileSync(indexPath, indexContent, "utf-8");
  console.log(`Generated: ${indexPath}`);
};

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
          hooks: {
            afterAllFilesWrite: generateIndex,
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
          hooks: {
            afterAllFilesWrite: generateIndex,
          },
        },
      }
);
