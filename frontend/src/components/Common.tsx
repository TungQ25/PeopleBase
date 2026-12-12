import { vi } from "../locale/vi.ts";
import type { PropsWithChildren, ReactNode } from "react";
import { Icon } from "./Icon";
import type { IconName } from "./Icon";
import { titleCase } from "../utils/format";

export function PageHeader({
  eyebrow,
  title,
  description,
  action,
}: {
  eyebrow?: string;
  title: string;
  description?: string;
  action?: ReactNode;
}) {
  return (
    <div className="page-header">
      <div>
        {eyebrow && <p className="eyebrow">{eyebrow}</p>}
        <h1>{title}</h1>
        {description && <p className="page-description">{description}</p>}
      </div>
      {action && <div className="page-actions">{action}</div>}
    </div>
  );
}

export function Alert({
  type = "error",
  children,
  onClose,
}: PropsWithChildren<{
  type?: "error" | "success" | "info" | "warning";
  onClose?: () => void;
}>) {
  return (
    <div
      className={`alert alert-${type}`}
      role={type === "error" ? "alert" : "status"}
    >
      <span className="alert-mark">
        {type === "success" ? "✓" : type === "info" ? "i" : "!"}
      </span>
      <div>{children}</div>
      {onClose && (
        <button
          className="icon-button alert-close"
          onClick={onClose}
          aria-label={vi.common.dismiss}
        >
          <Icon name="close" />
        </button>
      )}
    </div>
  );
}

export function StatusBadge({ value }: { value: string }) {
  return (
    <span className={`badge badge-${value.toLowerCase()}`}>
      <span />
      {titleCase(value)}
    </span>
  );
}

export function LoadingState({ label = vi.common.loadingData }: { label?: string }) {
  return (
    <div className="loading-state">
      <span className="spinner" />
      {label}
    </div>
  );
}

export function EmptyState({
  icon = "search",
  title,
  description,
}: {
  icon?: IconName;
  title: string;
  description: string;
}) {
  return (
    <div className="empty-state">
      <span className="empty-icon">
        <Icon name={icon} />
      </span>
      <h3>{title}</h3>
      <p>{description}</p>
    </div>
  );
}

export function Modal({
  title,
  description,
  onClose,
  children,
}: PropsWithChildren<{
  title: string;
  description?: string;
  onClose: () => void;
}>) {
  return (
    <div
      className="modal-backdrop"
      role="presentation"
      onMouseDown={(event) => event.target === event.currentTarget && onClose()}
    >
      <section
        className="modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="modal-title"
      >
        <div className="modal-header">
          <div>
            <h2 id="modal-title">{title}</h2>
            {description && <p>{description}</p>}
          </div>
          <button className="icon-button" onClick={onClose} aria-label={vi.common.close}>
            <Icon name="close" />
          </button>
        </div>
        {children}
      </section>
    </div>
  );
}
