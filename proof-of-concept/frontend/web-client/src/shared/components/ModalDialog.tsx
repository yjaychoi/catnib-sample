import type { ReactNode } from "react";

export function ModalDialog({
  actions,
  children,
  description,
  title,
}: {
  actions: ReactNode;
  children: ReactNode;
  description: string;
  title: string;
}) {
  return (
    <div className="dialog-backdrop" role="presentation">
      <div aria-describedby="dialog-description" aria-modal="true" className="dialog" role="dialog">
        <div className="dialog__header">
          <h2>{title}</h2>
          <p id="dialog-description">{description}</p>
        </div>
        <div className="dialog__body">{children}</div>
        <div className="dialog__footer">{actions}</div>
      </div>
    </div>
  );
}
