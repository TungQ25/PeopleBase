import { useEffect, useRef } from "react";
import type { PropsWithChildren } from "react";
import { createPortal } from "react-dom";
import { Modal } from "./Common";
import "./AccountLifecycleDialog.css";

export function AccountDialog({ title, busy, onClose, children }: PropsWithChildren<{title: string; busy: boolean; onClose: () => void}>) {
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const app = document.getElementById("root"), wasInert = app?.inert ?? false;
    if (app) app.inert = true;
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const dialog = root.current?.querySelector<HTMLElement>("[role=dialog]");
    const initial = dialog && dialog.scrollHeight > dialog.clientHeight
      ? root.current?.querySelector<HTMLElement>("button[aria-label=Close]")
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
  return createPortal(<div className="account-lifecycle-dialog" ref={root} onKeyDown={event => {
    if (event.key === "Escape") { event.stopPropagation(); if (!busy) onClose(); }
    if (event.key !== "Tab") return;
    const controls = [...(root.current?.querySelectorAll<HTMLElement>("button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), a[href]") ?? [])].filter(node => node.offsetParent !== null);
    const first = controls[0], last = controls.at(-1);
    if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
    else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
  }}><Modal title={title} onClose={() => { if (!busy) onClose(); }}>{children}</Modal></div>, document.body);
}
