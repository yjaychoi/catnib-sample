import { copyFile, mkdir, readFile, rm, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const webClientRoot = path.resolve(__dirname, "..");
const repoRoot = path.resolve(webClientRoot, "../../..");
const outputDir = path.resolve(webClientRoot, "src/shared/assets/generated");

async function packageShellAssets() {
  await mkdir(outputDir, { recursive: true });
  await rm(path.resolve(outputDir, "mockup-logo.png"), { force: true });

  const logoSource = path.resolve(repoRoot, "mockups/shared/logo.png");
  const fontSource = path.resolve(
    webClientRoot,
    "node_modules/material-symbols/material-symbols-outlined.woff2"
  );
  const cssSource = path.resolve(
    webClientRoot,
    "node_modules/material-symbols/outlined.css"
  );

  await copyFile(logoSource, path.resolve(outputDir, "app-logo.png"));
  await copyFile(fontSource, path.resolve(outputDir, "material-symbols-outlined.woff2"));

  const packageCss = await readFile(cssSource, "utf8");
  await writeFile(path.resolve(outputDir, "material-symbols.css"), packageCss, "utf8");
}

await packageShellAssets();
