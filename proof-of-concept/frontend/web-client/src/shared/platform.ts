type ModifierKeyEvent = {
  ctrlKey: boolean;
  metaKey: boolean;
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

export function isSplitModifierPressed(event: ModifierKeyEvent): boolean {
  return isMacPlatform() ? event.metaKey : event.ctrlKey;
}

export function splitModifierLabel(): "Command" | "Ctrl" {
  return isMacPlatform() ? "Command" : "Ctrl";
}
