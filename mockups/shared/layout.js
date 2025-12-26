/**
 * Layout Manager for Catnib Mockups
 * Handles sidebar/panel toggling and resizing with auto-hide behavior.
 */

document.addEventListener("DOMContentLoaded", () => {
  initLayout();
});

function initLayout() {
  // identifiers
  const leftSidebar =
    document.querySelector('[data-component="left-sidebar"]') ||
    document.querySelector(".w-56.bg-sidebar.border-r"); // Fallback for some mocks
  const rightSidebar = document.querySelector('[data-component="right-sidebar"]');
  const bottomPanel =
    document.querySelector(".h-48.border-t.bg-chrome") ||
    document.querySelector("[data-panel-content]").parentElement; // Heuristic

  // Toggle Buttons
  const btnToggleLeft =
    document.querySelector('[data-action="toggle-sidebar-left"]') ||
    document.querySelector('[data-action="toggle-left-sidebar"]'); // handle both namings
  const btnToggleRight =
    document.querySelector('[data-action="toggle-sidebar-right"]') ||
    document.querySelector('[data-action="toggle-right-sidebar"]'); // handle both
  const btnToggleBottom = document.querySelector('[data-action="toggle-bottom-panel"]');
  const btnClosePanel = document.querySelector('[data-action="close-panel"]');

  // State management
  const state = {
    left: { el: leftSidebar, visible: true, width: 224, min: 150, def: 224 }, // 56 * 4 = 224px
    right: { el: rightSidebar, visible: true, width: 256, min: 200, def: 256 }, // 64 * 4 = 256px
    bottom: { el: bottomPanel, visible: true, height: 192, min: 100, def: 192 }, // 48 * 4 = 192px
  };

  // Helper to toggle visibility
  const toggle = (side) => {
    const s = state[side];
    if (!s.el) return;

    s.visible = !s.visible;
    if (s.visible) {
      s.el.style.display = "flex";
      if (side === "bottom") s.el.style.height = `${s.height}px`;
      else s.el.style.width = `${s.width}px`;
    } else {
      s.el.style.display = "none";
    }
  };

  // Add Toggle Listeners
  if (btnToggleLeft) btnToggleLeft.addEventListener("click", () => toggle("left"));
  if (btnToggleRight) btnToggleRight.addEventListener("click", () => toggle("right"));
  if (btnToggleBottom) btnToggleBottom.addEventListener("click", () => toggle("bottom"));
  if (btnClosePanel) btnClosePanel.addEventListener("click", () => toggle("bottom"));

  // --- Resizing Logic ---

  // Create Handles
  if (leftSidebar) createHandle(leftSidebar, "right", (w) => resize(state.left, w));
  if (rightSidebar) createHandle(rightSidebar, "left", (w) => resize(state.right, w));
  if (bottomPanel) createHandle(bottomPanel, "top", (h) => resize(state.bottom, h));

  function createHandle(parent, position, onResize) {
    const handle = document.createElement("div");
    handle.className = `resize-handle-${position}`;
    parent.appendChild(handle);
    parent.style.position = "relative"; // Ensure handle is positioned relative to parent

    let startX, startY, startDim;

    handle.addEventListener("mousedown", (e) => {
      e.preventDefault();
      startX = e.clientX;
      startY = e.clientY;
      startDim = position === "top" ? parent.offsetHeight : parent.offsetWidth;

      document.documentElement.style.cursor = position === "top" ? "ns-resize" : "ew-resize";
      document.body.style.userSelect = "none"; // prevent text selection

      const onMouseMove = (e) => {
        let diff;
        if (position === "right") diff = e.clientX - startX;
        else if (position === "left") diff = startX - e.clientX;
        else if (position === "top") diff = startY - e.clientY;

        const newDim = startDim + diff;
        onResize(newDim);
      };

      const onMouseUp = () => {
        document.removeEventListener("mousemove", onMouseMove);
        document.removeEventListener("mouseup", onMouseUp);
        document.documentElement.style.cursor = "";
        document.body.style.userSelect = "";
      };

      document.addEventListener("mousemove", onMouseMove);
      document.addEventListener("mouseup", onMouseUp);
    });
  }

  function resize(s, newDim) {
    if (!s.el) return;

    // Auto-hide threshold logic
    if (newDim < s.min / 2) {
      // Collapse
      if (s.visible) toggle(getID(s));
      return;
    }

    // constraint min size if visible
    if (newDim < s.min) newDim = s.min;

    s.width = newDim; // store for re-opening
    s.height = newDim;

    if (s === state.bottom) {
      s.el.style.height = `${newDim}px`;
    } else {
      s.el.style.width = `${newDim}px`;
    }

    // If it was hidden and we dragged (unlikely directly, but for logic completeness), show it
    if (!s.visible && newDim > s.min) {
      s.visible = true;
      s.el.style.display = "flex";
    }
  }

  function getID(s) {
    if (s === state.left) return "left";
    if (s === state.right) return "right";
    if (s === state.bottom) return "bottom";
  }
}
