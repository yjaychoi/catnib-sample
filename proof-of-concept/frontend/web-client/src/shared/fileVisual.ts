import type { IconName } from "./components/Icon";

export type FileVisual = {
  icon: IconName;
  toneClass:
    | "file-icon--document"
    | "file-icon--presentation"
    | "file-icon--spreadsheet"
    | "file-icon--json"
    | "file-icon--tm";
};

export function fileVisualForName(name: string | undefined): FileVisual {
  const lowerName = (name ?? "").toLowerCase();

  if (lowerName.endsWith(".pptx") || lowerName.endsWith(".ppt")) {
    return { icon: "slideshow", toneClass: "file-icon--presentation" };
  }
  if (lowerName.endsWith(".xlsx") || lowerName.endsWith(".xls") || lowerName.endsWith(".csv")) {
    return { icon: "table_view", toneClass: "file-icon--spreadsheet" };
  }
  if (lowerName.endsWith(".json")) {
    return { icon: "data_object", toneClass: "file-icon--json" };
  }
  return { icon: "description", toneClass: "file-icon--document" };
}

export function tmFileVisual(): FileVisual {
  return { icon: "dataset", toneClass: "file-icon--tm" };
}
