/**
 * OverlayScrollbars Initialization (Vanilla JS)
 *
 * Applies custom overlay scrollbars to scrollable containers.
 * Targets elements with overflow utility classes and configures
 * the appropriate scroll axis based on class presence.
 *
 * REACT MIGRATION:
 * - Replace with `overlayscrollbars-react` package
 * - Create <ScrollableContainer> wrapper component
 * - Pass overflowX/overflowY as props (not class-based detection)
 * - Remove DOMContentLoaded listener (use useEffect)
 * - Keep this behavior at the shared workbench-shell/container layer; it should not encode pane-kind decisions
 *
 * @see https://github.com/KingSora/OverlayScrollbars
 */

document.addEventListener("DOMContentLoaded", () => {
  if (typeof OverlayScrollbarsGlobal === "undefined") {
    console.warn("OverlayScrollbars not loaded");
    return;
  }

  const { OverlayScrollbars } = OverlayScrollbarsGlobal;

  // Mockup shortcut: infer scroll direction from utility classes.
  // Production React should make scrolling an explicit component contract instead.
  const selector = [
    ".overflow-y-auto",
    ".overflow-y-scroll",
    ".overflow-x-auto",
    ".overflow-x-scroll",
  ].join(",");

  const containers = document.querySelectorAll(selector);

  containers.forEach((el) => {
    // Determine which axis should scroll based on class presence
    const xScroll =
      el.classList.contains("overflow-x-auto") || el.classList.contains("overflow-x-scroll");

    const yScroll =
      el.classList.contains("overflow-y-auto") || el.classList.contains("overflow-y-scroll");

    OverlayScrollbars(el, {
      overflow: {
        x: xScroll ? "scroll" : "hidden",
        y: yScroll ? "scroll" : "hidden",
      },
      scrollbars: {
        theme: "os-theme-custom",
        visibility: "auto",
        autoHide: "leave",
        autoHideDelay: 200,
        dragScroll: true,
        clickScroll: true,
      },
    });
  });
});
