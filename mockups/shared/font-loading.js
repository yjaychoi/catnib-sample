/**
 * Font Loading Detection
 * Removes loading class and adds loaded class when fonts are ready
 * Prevents Flash of Unstyled Text (FOUT)
 */
document.fonts.ready.then(() => {
  document.body.classList.remove("fonts-loading");
  document.body.classList.add("fonts-loaded");
});
