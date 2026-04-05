import { describe, expect, it, vi } from "vitest";
import { DEFAULT_SHELL_SNAPSHOT } from "./shellTypes";
import {
  SHELL_STORAGE_KEY,
  loadShellSnapshot,
  sanitizeShellSnapshot,
  saveShellSnapshot,
} from "./shellPersistence";

describe("shell persistence", () => {
  it("falls back to defaults when storage is empty", () => {
    const storage = {
      getItem: vi.fn().mockReturnValue(null),
      setItem: vi.fn(),
    };

    expect(loadShellSnapshot(storage)).toEqual(DEFAULT_SHELL_SNAPSHOT);
  });

  it("sanitizes invalid stored values", () => {
    const snapshot = sanitizeShellSnapshot({
      activeTabId: "missing",
      layoutVariant: "unsupported",
      left: { size: 10, visible: "yes" },
      openTabs: [
        { id: "bad-document", kind: "document", title: "Broken" },
        { id: "tm:1", kind: "tm", title: "TM", tmId: "1" },
      ],
      selectedActivity: "unknown",
      theme: "neon",
    });

    expect(snapshot.theme).toBe("dark");
    expect(snapshot.layoutVariant).toBe("longform");
    expect(snapshot.selectedActivity).toBe("explorer");
    expect(snapshot.left.size).toBeGreaterThanOrEqual(150);
    expect(snapshot.activeTabId).toBe("tm:1");
    expect(snapshot.openTabs).toHaveLength(1);
    expect(snapshot.projectTabsByProjectId).toEqual({});
  });

  it("writes the snapshot back to storage", () => {
    const storage = {
      getItem: vi.fn(),
      setItem: vi.fn(),
    };

    saveShellSnapshot(DEFAULT_SHELL_SNAPSHOT, storage);

    expect(storage.setItem).toHaveBeenCalledWith(
      SHELL_STORAGE_KEY,
      JSON.stringify(DEFAULT_SHELL_SNAPSHOT)
    );
  });
});
