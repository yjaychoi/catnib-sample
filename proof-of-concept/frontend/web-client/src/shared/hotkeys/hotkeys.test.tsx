import { renderHook } from "@testing-library/react";
import type { ComponentType, ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AppHotkeysProvider } from "./HotkeysProvider";
import {
  formatHotkeyBinding,
  matchesHotkeyBinding,
  useHotkeyActionKeys,
  useHotkeyActionLabel,
} from "./hotkeys";

function setPlatform(value: string) {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value,
  });
}

describe("hotkeys", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    setPlatform("MacIntel");
  });

  it("formats mod bindings with Command labels on macOS", () => {
    setPlatform("MacIntel");
    expect(formatHotkeyBinding("mod+enter")).toBe("Command+Enter");
  });

  it("formats mod bindings with Ctrl labels on non-mac platforms", () => {
    setPlatform("Win32");
    expect(formatHotkeyBinding("mod+enter")).toBe("Ctrl+Enter");
  });

  it("resolves default action labels from the shared registry", () => {
    setPlatform("MacIntel");
    const wrapper = ({ children }: { children: ReactNode }) => (
      <AppHotkeysProvider>{children}</AppHotkeysProvider>
    );
    const { result } = renderHook(() => useHotkeyActionLabel("document.confirmAndMoveNext"), {
      wrapper: wrapper as ComponentType<{ children: ReactNode }>,
    });

    expect(result.current).toBe("Command+Enter");
  });

  it("allows provider-level hotkey overrides for future user settings", () => {
    const wrapper = ({ children }: { children: ReactNode }) => (
      <AppHotkeysProvider
        bindings={{
          "document.confirmAndMoveNext": "alt+enter",
        }}
      >
        {children}
      </AppHotkeysProvider>
    );

    const { result } = renderHook(() => useHotkeyActionKeys("document.confirmAndMoveNext"), {
      wrapper,
    });

    expect(result.current).toBe("alt+enter");
  });

  it("matches mod+enter as Command+Enter on macOS", () => {
    setPlatform("MacIntel");

    expect(
      matchesHotkeyBinding(
        {
          ctrlKey: false,
          key: "Enter",
          metaKey: true,
        },
        "mod+enter"
      )
    ).toBe(true);
  });

  it("matches mod+enter as Ctrl+Enter on non-mac platforms", () => {
    setPlatform("Win32");

    expect(
      matchesHotkeyBinding(
        {
          ctrlKey: true,
          key: "Enter",
          metaKey: false,
        },
        "mod+enter"
      )
    ).toBe(true);
  });
});
