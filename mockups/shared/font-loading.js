/**
 * Font Loading Detection
 * Removes loading class and adds loaded class when fonts are ready.
 * Prevents Flash of Unstyled Text (FOUT).
 *
 * NOTE: Text uses OS-native system fonts (no loading required).
 * This script is primarily for Material Symbols icon font loaded from Google Fonts.
 * Without this, icons may briefly appear as empty boxes before the font loads.
 *
 * React hand-off:
 * - This is mockup-only glue for CDN-loaded icon fonts.
 * - Do not use CDN icon/font assets directly in the real frontend. Package local assets during the app build instead.
 * - Do not port the body-wide hide/show strategy verbatim into production React.
 * - In the real app, prefer bundled icon assets or a React icon system that does not require hiding the whole UI.
 */
document.fonts.ready.then(() => {
  document.body.classList.remove("fonts-loading");
  document.body.classList.add("fonts-loaded");
});
