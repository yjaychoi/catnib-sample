/**
 * Theme Toggle
 * Toggles dark mode class on document root and persists preference.
 *
 * React hand-off:
 * - This is mockup-only imperative wiring.
 * - Production React should own theme state via a provider/store and expose a declarative toggle control.
 */
const html = document.documentElement;
const toggle = document.getElementById("theme-toggle");
const THEME_STORAGE_KEY = "catnib.theme";

function applyTheme(theme) {
  html.classList.toggle("dark", theme === "dark");
}

function loadInitialTheme() {
  try {
    const stored = localStorage.getItem(THEME_STORAGE_KEY);
    if (stored === "dark" || stored === "light") return stored;
  } catch {
    // Ignore storage failures in mockups.
  }
  return html.classList.contains("dark") ? "dark" : "light";
}

function saveTheme(theme) {
  try {
    localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // Ignore storage failures in mockups.
  }
}

applyTheme(loadInitialTheme());

if (toggle) {
  toggle.addEventListener("click", () => {
    const nextTheme = html.classList.contains("dark") ? "light" : "dark";
    applyTheme(nextTheme);
    saveTheme(nextTheme);
  });
}
