import { vi } from "../locale/vi.ts";
import { useEffect, useId, useRef } from "react";
import { createPortal } from "react-dom";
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
      <span className="alert-mark" aria-hidden="true">
        {type === "success" ? "✓" : type === "info" ? "i" : "!"}
      </span>
      <div>{children}</div>
      {onClose && (
        <button
          type="button"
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

export function TableScroll({ label, className = "", children }: PropsWithChildren<{
  label: string;
  className?: string;
}>) {
  return (
    <div className={`table-wrap data-table ${className}`.trim()} role="region" aria-label={label} tabIndex={0}>
      {children}
    </div>
  );
}

export function Pagination({ label = "Phân trang", onPrevious, onNext, children }: PropsWithChildren<{
  label?: string;
  onPrevious?: () => void;
  onNext?: () => void;
}>) {
  return (
    <nav className="pagination" aria-label={label}>
      {children && <span className="pagination-summary" role="status">{children}</span>}
      <button type="button" className="button button-secondary" disabled={!onPrevious} onClick={onPrevious}>
        Trang trước
      </button>
      <button type="button" className="button button-secondary" disabled={!onNext} onClick={onNext}>
        Trang sau
      </button>
    </nav>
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
    <div className="loading-state" role="status">
      <span className="spinner" aria-hidden="true" />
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
  containerClassName,
  onClose,
  children,
}: PropsWithChildren<{
  title: string;
  description?: string;
  containerClassName?: string;
  onClose: () => void;
}>) {
  const titleId = useId();
  const descriptionId = useId();
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const app = document.getElementById("root"), wasInert = app?.inert ?? false;
    if (app) app.inert = true;
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const dialog = root.current?.querySelector<HTMLElement>("[role=dialog]");
    const initial = dialog && dialog.scrollHeight > dialog.clientHeight
      ? root.current?.querySelector<HTMLElement>(".modal-header button")
      : root.current?.querySelector<HTMLElement>("[data-cancel]");
    (initial ?? root.current?.querySelector<HTMLElement>("button"))?.focus({preventScroll: true});
    if (dialog) dialog.scrollTop = 0;
    return () => {
      if (app) app.inert = wasInert;
      document.body.style.overflow = overflow;
      if (previous?.isConnected) previous.focus();
      else document.querySelector<HTMLElement>(".page-header a, .page-header button")?.focus();
    };
  }, []);
  return createPortal(
    <div className={containerClassName} ref={root} onKeyDown={event => {
        if (event.key === "Escape") { event.stopPropagation(); onClose(); }
        if (event.key !== "Tab") return;
        const controls = [...(root.current?.querySelectorAll<HTMLElement>("button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), a[href]") ?? [])].filter(node => node.offsetParent !== null);
        const first = controls[0], last = controls.at(-1);
        if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
    else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
  }}>
      <div
        className="modal-backdrop"
        role="presentation"
        onMouseDown={(event) => event.target === event.currentTarget && onClose()}
      >
        <section
          className="modal"
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
          aria-describedby={description ? descriptionId : undefined}
        >
          <div className="modal-header">
            <div>
              <h2 id={titleId}>{title}</h2>
              {description && <p id={descriptionId}>{description}</p>}
            </div>
            <button type="button" className="icon-button" onClick={onClose} aria-label={vi.common.close}>
              <Icon name="close" />
            </button>
          </div>
          {children}
        </section>
      </div>
    </div>,
    document.body,
  );
}
