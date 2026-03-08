/**
 * Layout Manager for Catnib Mockups
 * Handles sidebar/panel toggling and resizing with auto-hide behavior.
 * Also manages Activity Bar indicator sync with left sidebar visibility.
 * Persists panel visibility and sizes in localStorage.
 *
 * React hand-off:
 * - This file manages shared workbench shell layout only.
 * - It owns pane visibility, pane sizing, and persisted shell chrome state.
 * - It does NOT own center-pane kind switching, right-pane kind orchestration, or tab content selection.
 * - A future React shell should move this behavior into layout state/hooks above individual editor panes.
 */

document.addEventListener("DOMContentLoaded", () => {
  initLayout();
});

function initLayout() {
  // Shared shell region identifiers only; editor-pane content is intentionally out of scope here.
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
  const sidebarViews = leftSidebar ? leftSidebar.querySelectorAll("[data-sidebar-view]") : [];

  const LAYOUT_STORAGE_KEY = "catnib.layout.v1";
  const persisted = loadPersistedLayout();

  // Shared workbench shell state. Center-pane kind/variant selection belongs to tab-level state in React.
  const state = {
    left: {
      el: leftSidebar,
      visible: coerceBoolean(persisted?.left?.visible, true),
      width: coerceSize(persisted?.left?.width, 224, 150),
      min: 150,
      def: 224,
    }, // 56 * 4 = 224px
    right: {
      el: rightSidebar,
      visible: coerceBoolean(persisted?.right?.visible, true),
      width: coerceSize(persisted?.right?.width, 256, 200),
      min: 200,
      def: 256,
    }, // 64 * 4 = 256px
    bottom: {
      el: bottomPanel,
      visible: coerceBoolean(persisted?.bottom?.visible, true),
      height: coerceSize(persisted?.bottom?.height, 192, 100),
      min: 100,
      def: 192,
    }, // 48 * 4 = 192px
  };

  function coerceBoolean(value, fallback) {
    if (typeof value === "boolean") return value;
    return fallback;
  }

  function coerceSize(value, fallback, min) {
    const numeric = Number(value);
    if (!Number.isFinite(numeric)) return fallback;
    return Math.max(min, Math.round(numeric));
  }

  function loadPersistedLayout() {
    try {
      const raw = localStorage.getItem(LAYOUT_STORAGE_KEY);
      if (!raw) return {};
      const parsed = JSON.parse(raw);
      return typeof parsed === "object" && parsed !== null ? parsed : {};
    } catch {
      return {};
    }
  }

  function persistLayout() {
    try {
      localStorage.setItem(
        LAYOUT_STORAGE_KEY,
        JSON.stringify({
          selectedActivity: getSelectedActivity(),
          left: { visible: state.left.visible, width: state.left.width },
          right: { visible: state.right.visible, width: state.right.width },
          bottom: { visible: state.bottom.visible, height: state.bottom.height },
        })
      );
    } catch {
      // Ignore storage failures in mockups.
    }
  }

  function applyPaneState(side) {
    const s = state[side];
    if (!s.el) return;
    if (!s.visible) {
      s.el.style.display = "none";
      return;
    }

    s.el.style.display = "flex";
    if (side === "bottom") s.el.style.height = `${s.height}px`;
    else s.el.style.width = `${s.width}px`;
  }

  /**
   * Update Activity Bar indicator based on left sidebar visibility.
   * This is shell-level affordance only; it should remain independent from whichever center pane is active.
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

  function setSelectedActivity(nextSelectedButton) {
    if (!nextSelectedButton) return;

    activityButtons.forEach((btn) => {
      btn.dataset.selected = btn === nextSelectedButton ? "true" : "false";
    });
    if (nextSelectedButton?.dataset?.activity) {
      showSidebarView(nextSelectedButton.dataset.activity);
    }
    persistLayout();
  }

  function getSelectedActivity() {
    const selected = Array.from(activityButtons).find((btn) => btn.dataset.selected === "true");
    if (selected?.dataset?.activity) return selected.dataset.activity;
    return null;
  }

  function getActivityButtonByName(activityName) {
    if (!activityName) return null;
    return Array.from(activityButtons).find((btn) => btn.dataset.activity === activityName) ?? null;
  }

  function showSidebarView(activityName) {
    if (!sidebarViews.length) return;

    let matched = false;
    sidebarViews.forEach((view) => {
      const isMatch = view.dataset.sidebarView === activityName;
      if (isMatch) matched = true;
      view.classList.toggle("hidden", !isMatch);
    });

    // Defensive fallback: if activity has no mapped view, show first declared view.
    if (!matched) {
      sidebarViews.forEach((view, index) => {
        view.classList.toggle("hidden", index !== 0);
      });
    }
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

    persistLayout();
  };

  // Restore persisted pane state first.
  applyPaneState("left");
  applyPaneState("right");
  applyPaneState("bottom");

  const persistedSelectedButton = getActivityButtonByName(persisted?.selectedActivity);
  const markupSelectedButton = Array.from(activityButtons).find(
    (btn) => btn.dataset.selected === "true"
  );
  const fallbackSelectedButton = activityButtons[0] ?? null;
  setSelectedActivity(persistedSelectedButton ?? markupSelectedButton ?? fallbackSelectedButton);

  // Add Toggle Listeners
  if (btnToggleLeft) btnToggleLeft.addEventListener("click", () => toggle("left"));
  if (btnToggleRight) btnToggleRight.addEventListener("click", () => toggle("right"));
  if (btnToggleBottom) btnToggleBottom.addEventListener("click", () => toggle("bottom"));
  if (btnClosePanel) btnClosePanel.addEventListener("click", () => toggle("bottom"));

  // Activity bar follows VS Code-like behavior:
  // - Clicking current view toggles sidebar visibility
  // - Clicking another view switches selected icon and shows sidebar
  // - This switches shared left-sidebar views, not editor kinds
  activityButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const isSelected = btn.dataset.selected === "true";
      if (isSelected) {
        toggle("left");
        return;
      }

      setSelectedActivity(btn);
      if (!state.left.visible) {
        toggle("left");
      } else {
        updateActivityIndicator();
      }
    });
  });

  // Initialize activity indicator state
  showSidebarView(getSelectedActivity());
  updateActivityIndicator();

  // --- Resizing Logic (shared shell chrome only) ---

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

    if (s === state.bottom) {
      s.height = newDim; // store for re-opening
      s.el.style.height = `${newDim}px`;
    } else {
      s.width = newDim; // store for re-opening
      s.el.style.width = `${newDim}px`;
    }

    // If it was hidden and we dragged (unlikely directly, but for logic completeness), show it
    if (!s.visible && newDim > s.min) {
      s.visible = true;
      s.el.style.display = "flex";
      // Sync activity indicator if left sidebar becomes visible
      if (s === state.left) updateActivityIndicator();
    }

    persistLayout();
  }

  function getID(s) {
    if (s === state.left) return "left";
    if (s === state.right) return "right";
    if (s === state.bottom) return "bottom";
  }
}
