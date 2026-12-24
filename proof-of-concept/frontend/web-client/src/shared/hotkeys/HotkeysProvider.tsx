import { type ReactNode, useMemo } from "react";
import { HotkeysProvider as ReactHotkeysProvider } from "react-hotkeys-hook";
import { HotkeyConfigContext, type HotkeyBindingOverrides } from "./hotkeys";

export function AppHotkeysProvider({
  bindings,
  children,
}: {
  bindings?: HotkeyBindingOverrides;
  children: ReactNode;
}) {
  const value = useMemo(() => ({ bindings: bindings ?? {} }), [bindings]);

  return (
    <ReactHotkeysProvider>
      <HotkeyConfigContext.Provider value={value}>{children}</HotkeyConfigContext.Provider>
    </ReactHotkeysProvider>
  );
}
