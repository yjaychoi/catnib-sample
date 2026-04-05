export type IconName =
  | "account_circle"
  | "add"
  | "auto_awesome"
  | "bolt"
  | "bottom_panel_open"
  | "cancel"
  | "check"
  | "check_circle"
  | "chevron_right"
  | "circle"
  | "cloud_done"
  | "close"
  | "content_copy"
  | "create_new_folder"
  | "data_object"
  | "dataset"
  | "dark_mode"
  | "description"
  | "edit"
  | "filter_list"
  | "flag"
  | "folder"
  | "folder_open"
  | "library_books"
  | "light_mode"
  | "left_panel_open"
  | "more_horiz"
  | "notifications"
  | "preview"
  | "right_panel_open"
  | "search"
  | "settings"
  | "skip_next"
  | "slideshow"
  | "sort"
  | "sync"
  | "table_view"
  | "translate"
  | "upload_file"
  | "verified"
  | "vertical_split"
  | "warning";

export function Icon({
  className = "",
  name,
  title,
}: {
  className?: string;
  name: IconName;
  title?: string;
}) {
  return (
    <span
      aria-hidden="true"
      className={`material-symbols-outlined ui-icon ${className}`.trim()}
      title={title}
    >
      {name}
    </span>
  );
}
