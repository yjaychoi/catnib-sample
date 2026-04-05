import { Icon, type IconName } from "./Icon";

export interface PaneHeaderAction {
  icon: IconName;
  label: string;
  onClick: () => void;
}

export function PaneHeader({ actions, title }: { actions: PaneHeaderAction[]; title: string }) {
  return (
    <div className="pane-header">
      <span>{title}</span>
      <div className="pane-header__actions">
        {actions.map((action) => (
          <button
            className="icon-button"
            key={action.label}
            onClick={action.onClick}
            title={action.label}
            type="button"
          >
            <Icon name={action.icon} />
          </button>
        ))}
      </div>
    </div>
  );
}
