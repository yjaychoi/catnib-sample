import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon } from "../../shared/components/Icon";

export function WorkbenchHeader({ controller }: { controller: WorkbenchController }) {
  const { currentProject, shell, actions } = controller;

  return (
    <header className="workbench-header">
      <div className="header-left">
        <button
          className="project-name project-name--button"
          onClick={() => actions.setDialogState({ kind: "switch-project" })}
          type="button"
        >
          {currentProject?.name ?? "Current Project Name"}
        </button>
        <nav className="menu-bar" aria-label="Workbench menu">
          {["File", "Edit", "Selection", "View", "Go", "Run", "Terminal", "Help"].map((label) => (
            <button className="menu-button" key={label} type="button">
              {label}
            </button>
          ))}
        </nav>
      </div>
      <div className="header-actions">
        <button className="icon-button" type="button">
          <Icon className="icon-lg" name="search" />
        </button>
        <div className="divider-v" />
        <button className="icon-button" onClick={actions.toggleVariant} type="button">
          <Icon className="icon-lg" name="vertical_split" />
        </button>
        <div className="divider-v" />
        <button className="icon-button" onClick={() => actions.togglePane("left")} type="button">
          <Icon className="icon-lg" name="left_panel_open" />
        </button>
        <button className="icon-button" onClick={() => actions.togglePane("bottom")} type="button">
          <Icon className="icon-lg" name="bottom_panel_open" />
        </button>
        <button className="icon-button" onClick={() => actions.togglePane("right")} type="button">
          <Icon className="icon-lg" name="right_panel_open" />
        </button>
        <div className="divider-v" />
        <button className="icon-button" onClick={actions.toggleTheme} type="button">
          <Icon className="icon-lg" name={shell.theme === "dark" ? "light_mode" : "dark_mode"} />
        </button>
      </div>
    </header>
  );
}
