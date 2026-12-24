import { createContext, type DependencyList, useContext, useMemo } from "react";
import { useHotkeys, type HotkeyCallback, type Keys, type Options } from "react-hotkeys-hook";
import { isMacPlatform, primaryModifierLabel } from "../platform";

export type HotkeyActionId = "document.confirmAndMoveNext";

export type HotkeyBindingOverrides = Partial<Record<HotkeyActionId, Keys>>;

type HotkeyActionDefinition = {
  defaultKeys: Keys;
  description: string;
  useKey?: boolean;
};

const HOTKEY_ACTIONS: Record<HotkeyActionId, HotkeyActionDefinition> = {
  "document.confirmAndMoveNext": {
    defaultKeys: "mod+enter",
    description: "Confirm the current segment and move focus to the next row.",
    useKey: true,
  },
};

type HotkeyConfigValue = {
  bindings: HotkeyBindingOverrides;
};

export const HotkeyConfigContext = createContext<HotkeyConfigValue>({
  bindings: {},
});

export function useHotkeyAction<T extends HTMLElement>(
  actionId: HotkeyActionId,
  callback: HotkeyCallback,
  options?: Options,
  dependencies?: DependencyList
) {
  const keys = useHotkeyActionKeys(actionId);
  const definition = HOTKEY_ACTIONS[actionId];
  const resolvedOptions = useMemo(
    () => ({
      description: definition.description,
      useKey: definition.useKey,
      ...options,
    }),
    [definition.description, definition.useKey, options]
  );

  return useHotkeys<T>(keys, callback, resolvedOptions, dependencies);
}

export function useHotkeyActionKeys(actionId: HotkeyActionId): Keys {
  const { bindings } = useContext(HotkeyConfigContext);
  return bindings[actionId] ?? HOTKEY_ACTIONS[actionId].defaultKeys;
}

export function useHotkeyActionLabel(actionId: HotkeyActionId): string {
  const keys = useHotkeyActionKeys(actionId);
  return formatHotkeyBinding(keys);
}

type HotkeyKeyboardEvent = {
  altKey?: boolean;
  ctrlKey: boolean;
  key: string;
  metaKey: boolean;
  shiftKey?: boolean;
};

export function matchesHotkeyBinding(event: HotkeyKeyboardEvent, keys: Keys): boolean {
  const bindings = typeof keys === "string" ? [keys] : Array.from(keys);
  return bindings.some((binding) => matchesHotkeySequence(event, binding));
}

export function formatHotkeyBinding(keys: Keys): string {
  if (typeof keys === "string") {
    return formatHotkeySequence(keys);
  }
  return Array.from(keys).map(formatHotkeySequence).join(" / ");
}

function formatHotkeySequence(binding: string): string {
  return binding
    .split(",")
    .map((step) => step.trim())
    .filter(Boolean)
    .map((step) =>
      step
        .split("+")
        .map((part) => normalizeBindingPart(part.trim()))
        .join("+")
    )
    .join(", ");
}

function matchesHotkeySequence(event: HotkeyKeyboardEvent, binding: string): boolean {
  return binding
    .split(",")
    .map((step) => step.trim())
    .filter(Boolean)
    .some((step) => matchesHotkeyStep(event, step));
}

function matchesHotkeyStep(event: HotkeyKeyboardEvent, step: string): boolean {
  const tokens = step
    .split("+")
    .map((part) => part.trim().toLowerCase())
    .filter(Boolean);

  const wantsPrimaryModifier = tokens.includes("mod");
  const wantsMeta = wantsPrimaryModifier ? isMacPlatform() : tokens.includes("meta");
  const wantsCtrl = wantsPrimaryModifier ? !isMacPlatform() : tokens.includes("ctrl");
  const wantsAlt = tokens.includes("alt");
  const wantsShift = tokens.includes("shift");
  const keyToken = tokens.find(
    (token) =>
      token !== "mod" &&
      token !== "meta" &&
      token !== "ctrl" &&
      token !== "alt" &&
      token !== "shift"
  );

  if (!keyToken) {
    return false;
  }

  return (
    event.metaKey === wantsMeta &&
    event.ctrlKey === wantsCtrl &&
    Boolean(event.altKey) === wantsAlt &&
    Boolean(event.shiftKey) === wantsShift &&
    event.key.toLowerCase() === normalizeKeyToken(keyToken)
  );
}

function normalizeBindingPart(part: string): string {
  const normalized = part.toLowerCase();
  switch (normalized) {
    case "mod":
      return primaryModifierLabel();
    case "meta":
      return "Command";
    case "ctrl":
      return "Ctrl";
    case "alt":
      return "Alt";
    case "shift":
      return "Shift";
    case "enter":
      return "Enter";
    case "esc":
      return "Esc";
    default:
      return part.length === 1 ? part.toUpperCase() : part;
  }
}

function normalizeKeyToken(token: string): string {
  switch (token) {
    case "esc":
      return "escape";
    case "return":
      return "enter";
    default:
      return token;
  }
}
