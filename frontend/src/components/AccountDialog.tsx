import type { PropsWithChildren } from "react";
import { Modal } from "./Common";
import "./AccountLifecycleDialog.css";

export function AccountDialog({ title, busy, onClose, children }: PropsWithChildren<{title: string; busy: boolean; onClose: () => void}>) {
  return (
    <Modal title={title} containerClassName="account-lifecycle-dialog" onClose={() => { if (!busy) onClose(); }}>
      {children}
    </Modal>
  );
}
