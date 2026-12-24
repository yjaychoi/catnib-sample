type ModifierKeyEvent = {
  altKey?: boolean;
  ctrlKey: boolean;
  key?: string;
  metaKey: boolean;
  shiftKey?: boolean;
};

export function isMacPlatform(): boolean {
  if (typeof navigator === "undefined") {
    return false;
  }

  const navigatorWithPlatformData = navigator as Navigator & {
    userAgentData?: {
      platform?: string;
    };
  };

  const platform =
    navigatorWithPlatformData.userAgentData?.platform ??
    navigator.platform ??
    navigator.userAgent ??
    "";

  return /mac/i.test(platform);
}

export function isPrimaryModifierPressed(event: ModifierKeyEvent): boolean {
  return isMacPlatform() ? event.metaKey : event.ctrlKey;
}

export function primaryModifierLabel(): "Command" | "Ctrl" {
  return isMacPlatform() ? "Command" : "Ctrl";
}

export function isSplitModifierPressed(event: ModifierKeyEvent): boolean {
  return isPrimaryModifierPressed(event);
}

export function splitModifierLabel(): "Command" | "Ctrl" {
  return primaryModifierLabel();
}
