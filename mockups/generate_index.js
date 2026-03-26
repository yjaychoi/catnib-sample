const fs = require("fs");
const path = require("path");

// Mockup navigation tooling only.
// React hand-off: this script exists to regenerate the mockup preview index and should not be treated
// as production routing/navigation logic for the real frontend.

const PAGES_DIR = path.join(__dirname, "pages");
const INDEX_FILE = path.join(__dirname, "index.html");

const generateHTML = (rows) => `<!DOCTYPE html>
<html lang="en">
  <head>
    <meta charset="utf-8" />
    <meta content="width=device-width, initial-scale=1.0" name="viewport" />
    <title>Catnib Mockups</title>
    <!-- Future frontend note: do not carry CDN assets into the real app. Package/build local assets during the app build instead. -->
    <script src="https://cdn.tailwindcss.com"></script>
    <script src="shared/tailwind-config.js"></script>
    <style>
      body {
        font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto,
          "Helvetica Neue", Arial, sans-serif;
        background-color: var(--c-app);
        color: var(--c-text);
      }
      /* 3D Button Style */
      .btn-3d {
        display: inline-flex;
        align-items: center;
        justify-content: center;
        position: relative;
        border: 1px solid currentColor;
        background-color: var(--c-app);
        /* No shadow on the main element, used pseudo instead */
        transition: transform 0.1s;
        text-decoration: none;
        color: var(--c-text);
        font-weight: 500;
        padding: 0.5rem 1rem;
        user-select: none;
      }
      /* The "depth" block */
      .btn-3d::after {
        content: "";
        position: absolute;
        left: -1px;
        right: -1px;
        bottom: -5px;
        height: 5px;
        background-color: #e4e4e7; /* zinc-200, gray fill */
        border: 1px solid currentColor;
        border-top: none; /* Merges with the button border */
        transition: height 0.1s, bottom 0.1s;
        z-index: -1;
      }
      /* Hover Effect */
      .btn-3d:hover {
        background-color: #ef4444; /* Red-500 */
        color: white;
        border-color: #000000;
      }
      .btn-3d:hover::after {
        background-color: #991b1b; /* Red-800 */
        border-color: #000000;
      }
      /* Active Effect */
      .btn-3d:active {
        transform: translateY(5px);
      }
      .btn-3d:active::after {
        bottom: 0;
        height: 0;
        border-width: 0; /* Hide border when collapsed */
      }
    </style>
  </head>
  <body class="bg-app text-fg font-display min-h-screen p-8 text-sm">
    <div class="max-w-4xl mx-auto">
      <div class="mb-10 flex justify-between items-end">
        <div>
          <h1 class="text-2xl font-bold text-fg mb-2">Catnib Mockups Index</h1>
          <p class="text-fg-muted text-sm">Design prototypes and high-fidelity mockups.</p>
        </div>
        <a href="DESIGN_PHILOSOPHY.md" class="btn-3d text-sm">
          Design Philosophy
        </a>
      </div>

      <div class="bg-card border border-border overflow-x-auto">
        <table class="w-full text-left border-collapse min-w-max">
          <thead class="bg-chrome text-xs font-bold uppercase text-fg-muted border-b border-border">
            <tr>
              <th class="px-6 py-3 font-medium">Page Name</th>
              <th class="px-6 py-3 font-medium hidden md:table-cell">Path</th>
              <th class="px-6 py-3 font-medium text-right">Action</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-border">
${rows}
          </tbody>
        </table>
      </div>
      
      <div class="mt-8 text-sm text-center text-fg-muted font-medium">
        Mockups for design validation only.
      </div>
    </div>
  </body>
</html>`;

function getPageTitle(filePath) {
  try {
    const content = fs.readFileSync(filePath, "utf8");
    const match = content.match(/<title>(.*?)<\/title>/);
    return match ? match[1] : path.basename(filePath);
  } catch (err) {
    console.error(`Error reading ${filePath}:`, err);
    return path.basename(filePath);
  }
}

function generateRow(page) {
  const relativePath = `pages/${page.filename}`;
  return `            <tr
              onclick="window.location.href='${relativePath}'"
              class="cursor-pointer hover:bg-zinc-100 dark:hover:bg-zinc-800 transition-colors"
            >
              <td class="px-6 py-4 font-medium text-fg">${page.title}</td>
              <td class="px-6 py-4 font-mono text-xs text-fg-muted hidden md:table-cell">${relativePath}</td>
              <td class="px-6 py-4 text-right whitespace-nowrap">
                <span class="text-primary hover:underline text-xs font-medium">Open &rarr;</span>
              </td>
            </tr>`;
}

function getHtmlFiles(dir, baseDir = dir) {
  const results = [];
  const entries = fs.readdirSync(dir, { withFileTypes: true });

  for (const entry of entries) {
    const fullPath = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...getHtmlFiles(fullPath, baseDir));
    } else if (entry.isFile() && entry.name.endsWith(".html")) {
      // Get path relative to pages/ directory
      const relativePath = path.relative(baseDir, fullPath);
      results.push({
        filename: relativePath,
        title: getPageTitle(fullPath),
      });
    }
  }

  return results;
}

function main() {
  if (!fs.existsSync(PAGES_DIR)) {
    console.error("Error: pages directory not found.");
    process.exit(1);
  }

  const pages = getHtmlFiles(PAGES_DIR);

  pages.sort((a, b) => a.title.localeCompare(b.title));

  const rows = pages.map(generateRow).join("\n");
  const html = generateHTML(rows);

  fs.writeFileSync(INDEX_FILE, html);
  console.log(`Generated index.html with ${pages.length} mockups.`);
}

main();
