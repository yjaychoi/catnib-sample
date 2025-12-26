/**
 * Theme Toggle
 * Toggles dark mode class on document root
 */
const toggle = document.getElementById("theme-toggle");
const html = document.documentElement;

toggle.addEventListener("click", () => {
  html.classList.toggle("dark");
});
