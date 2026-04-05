import type { WorkbenchController } from "../../app/useWorkbenchController";
import { Icon, type IconName } from "../../shared/components/Icon";
import { Logo } from "../../shared/components/Logo";

type ActivityBarProps = {
  controller: WorkbenchController;
};

export function ActivityBar({ controller }: ActivityBarProps) {
  const { shell, actions } = controller;

  return (
    <aside className="activity-bar">
      <div className="activity-bar__logo" aria-label="Catnib">
        <Logo className="logo-image" />
      </div>
      <div className="activity-bar__section" data-component="activity-buttons">
        <ActivityButton
          active={shell.selectedActivity === "explorer" && shell.left.visible}
          icon="folder_open"
          label="Explorer"
          onClick={() => actions.toggleLeftActivity("explorer")}
        />
        <ActivityButton
          active={shell.selectedActivity === "strings" && shell.left.visible}
          icon="translate"
          label="Strings List"
          onClick={() => actions.toggleLeftActivity("strings")}
        />
        <ActivityButton
          active={shell.selectedActivity === "tm" && shell.left.visible}
          icon="library_books"
          label="TM Management"
          onClick={() => actions.toggleLeftActivity("tm")}
        />
      </div>
      <div className="activity-bar__spacer" />
      <div className="activity-bar__section">
        <ActivityButton
          active={false}
          icon="account_circle"
          label="Account"
          onClick={() => undefined}
        />
        <ActivityButton active={false} icon="settings" label="Settings" onClick={() => undefined} />
      </div>
    </aside>
  );
}

function ActivityButton({
  active = false,
  icon,
  label,
  onClick,
}: {
  active?: boolean;
  icon: IconName;
  label: string;
  onClick: () => void;
}) {
  return (
    <button
      className={`activity-button ${active ? "activity-button--active" : ""}`}
      onClick={onClick}
      type="button"
    >
      <Icon className="icon-xl" name={icon} />
      <span className="activity-button__tooltip">{label}</span>
    </button>
  );
}
