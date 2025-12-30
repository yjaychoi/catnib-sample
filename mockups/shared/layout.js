/**
 * Layout Manager for Catnib Mockups
 * Handles sidebar/panel toggling and resizing with auto-hide behavior.
 * Also manages Activity Bar indicator sync with left sidebar visibility.
 */

document.addEventListener("DOMContentLoaded", () => {
  initLayout();
});

function initLayout() {
  // identifiers
  const leftSidebar = document.querySelector('[data-component="left-sidebar"]');
  const rightSidebar = document.querySelector('[data-component="right-sidebar"]');
  const bottomPanel = document.querySelector('[data-component="bottom-panel"]');
  const activityBar = document.querySelector('[data-component="activity-bar"]');

  // Toggle Buttons (standardized naming: toggle-sidebar-left, toggle-sidebar-right)
  const btnToggleLeft = document.querySelector('[data-action="toggle-sidebar-left"]');
  const btnToggleRight = document.querySelector('[data-action="toggle-sidebar-right"]');
  const btnToggleBottom = document.querySelector('[data-action="toggle-bottom-panel"]');
  const btnClosePanel = document.querySelector('[data-action="close-panel"]');

  // Activity Bar buttons (the main navigation items that toggle sidebar)
  const activityButtons = activityBar ? activityBar.querySelectorAll("[data-activity]") : [];

  // State management
  const state = {
    left: { el: leftSidebar, visible: true, width: 224, min: 150, def: 224 }, // 56 * 4 = 224px
    right: { el: rightSidebar, visible: true, width: 256, min: 200, def: 256 }, // 64 * 4 = 256px
    bottom: { el: bottomPanel, visible: true, height: 192, min: 100, def: 192 }, // 48 * 4 = 192px
  };

  /**
   * Update Activity Bar indicator based on left sidebar visibility.
   * When sidebar is hidden, no activity button should show as active.
   * When sidebar is visible, the selected activity button shows indicator.
   */
  function updateActivityIndicator() {
    activityButtons.forEach((btn) => {
      if (state.left.visible && btn.dataset.selected === "true") {
        // Sidebar visible + this button is selected: show active state
        btn.classList.add("activity-active", "text-primary");
        btn.classList.remove("text-fg-muted");
      } else {
        // Sidebar hidden OR not selected: remove active state
        btn.classList.remove("activity-active", "text-primary");
        btn.classList.add("text-fg-muted");
      }
    });
  }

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

    // Sync activity bar indicator when left sidebar toggles
    if (side === "left") {
      updateActivityIndicator();
    }
  };

  // Add Toggle Listeners
  if (btnToggleLeft) btnToggleLeft.addEventListener("click", () => toggle("left"));
  if (btnToggleRight) btnToggleRight.addEventListener("click", () => toggle("right"));
  if (btnToggleBottom) btnToggleBottom.addEventListener("click", () => toggle("bottom"));
  if (btnClosePanel) btnClosePanel.addEventListener("click", () => toggle("bottom"));

  // Activity Bar button clicks toggle the left sidebar (same as GNB toggle)
  activityButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      toggle("left");
    });
  });

  // Initialize activity indicator state
  updateActivityIndicator();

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
      // Sync activity indicator if left sidebar becomes visible
      if (s === state.left) updateActivityIndicator();
    }
  }

  function getID(s) {
    if (s === state.left) return "left";
    if (s === state.right) return "right";
    if (s === state.bottom) return "bottom";
  }
}
