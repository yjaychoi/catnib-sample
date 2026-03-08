/**
 * Tailwind token bridge for mockups.
 *
 * React hand-off:
 * - This file documents the mockup token vocabulary and naming contract.
 * - The future app should preserve the semantic token names, but should not depend on the Tailwind CDN global.
 * - Treat this as a temporary mapping layer until tokens move into the real frontend build/theme system.
 */
tailwind.config = {
  darkMode: "class",
  theme: {
    extend: {
      colors: {
        // Brand/accents
        primary: "var(--c-primary)",
        "primary-dark": "var(--c-primary-hover)",
        secondary: "var(--c-green)", // Monokai green
        accent: "var(--c-pink)", // Monokai pink
        info: "var(--c-blue)", // Monokai blue
        orange: "var(--c-orange)",
        purple: "var(--c-purple)", // Monokai purple
        "cat-brown": "var(--c-cat-brown)",

        // Foreground (text colors) — using "fg" prefix to avoid collision with Tailwind's auto-generated text-{color} utilities
        fg: "var(--c-text)",
        "fg-muted": "var(--c-text-secondary)",
        "fg-dim": "var(--c-text-muted)",
        "fg-on-primary": "var(--c-text-on-primary)",

        // Surfaces
        app: "var(--c-app)",
        activity: "var(--c-activity)",
        chrome: "var(--c-chrome)",
        sidebar: "var(--c-sidebar)",
        canvas: "var(--c-canvas)", // IMPORTANT: white in light, dark-ish in dark
        card: "var(--c-card)",
        input: "var(--c-input)",

        // Borders / selection
        border: "var(--c-border)",
        "border-strong": "var(--c-border-strong)",
        "border-active": "var(--c-border-active)",
        selection: "var(--c-selection)",
        "selection-text": "var(--c-selection-text)",

        // Status bar
        statusbar: "var(--c-statusbar)",
        "statusbar-text": "var(--c-statusbar-text)",
      },
      fontFamily: {
        /* System UI font stack - uses native fonts on each OS:
           macOS: SF Pro, Windows: Segoe UI, Linux: Ubuntu/Cantarell */
        display: [
          "system-ui",
          "-apple-system",
          "BlinkMacSystemFont",
          '"Segoe UI"',
          "Roboto",
          '"Helvetica Neue"',
          "Arial",
          "sans-serif",
        ],
        /* System monospace font stack:
           macOS: SF Mono/Menlo, Windows: Consolas, Linux: Liberation Mono */
        mono: [
          "ui-monospace",
          "SFMono-Regular",
          '"SF Mono"',
          "Menlo",
          "Consolas",
          '"Liberation Mono"',
          "monospace",
        ],
      },
    },
  },
};
