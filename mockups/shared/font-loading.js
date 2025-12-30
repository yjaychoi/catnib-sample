/**
 * Font Loading Detection
 * Removes loading class and adds loaded class when fonts are ready.
 * Prevents Flash of Unstyled Text (FOUT).
 *
 * NOTE: Text uses OS-native system fonts (no loading required).
 * This script is primarily for Material Symbols icon font loaded from Google Fonts.
 * Without this, icons may briefly appear as empty boxes before the font loads.
 */
document.fonts.ready.then(() => {
  document.body.classList.remove("fonts-loading");
  document.body.classList.add("fonts-loaded");
});
