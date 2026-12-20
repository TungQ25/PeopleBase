import { useRef, useState, type ReactNode } from "react";
import { Alert, Modal } from "../../components/Common";
import { message } from "../my-attendance/data";

import { field } from "./field";
export function Command({
  title,
  children,
  submit,
  done,
  close,
  containerClassName,
  submitLabel = "Xác nhận",
  cancelLabel,
  submitDisabled = false,
  clearErrorOnEdit = false,
  hideReason = false,
  afterReason,
}: {
  title: string;
  children: ReactNode;
  submit: (f: FormData, key: string, reason: string) => Promise<string>;
  done: (notice: string) => void;
  close: () => void;
  containerClassName?: string;
  submitLabel?: string;
  cancelLabel?: string;
  submitDisabled?: boolean;
  clearErrorOnEdit?: boolean;
  hideReason?: boolean;
  afterReason?: ReactNode;
}) {
  const [busy, set] = useState(false),
    [error, fail] = useState("");
  const last = useRef({ body: "", key: "" });
  return (
    <Modal
      title={title}
      containerClassName={containerClassName}
      onClose={() => {
        if (!busy) close();
      }}
    >
      <form
        className="am-detail"
        onChange={clearErrorOnEdit && error ? () => fail("") : undefined}
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy || submitDisabled) return;
          const f = new FormData(e.currentTarget),
            reason = field(f, "reason");
          if (!reason) return fail("Cần nhập lý do.");
          const body = JSON.stringify(Array.from(f.entries()));
          if (last.current.body !== body)
            last.current = { body, key: crypto.randomUUID() };
          set(true);
          fail("");
          try {
            const text = await submit(f, last.current.key, reason);
            close();
            done(text);
          } catch (err) {
            fail(message(err));
          } finally {
            set(false);
          }
        }}
      >
        {children}
        {!hideReason && <label>
          Lý do
          <textarea required name="reason" maxLength={2000} />
        </label>}
        {afterReason}
        {error && <Alert>{error}</Alert>}
        <div className="ws-tools">
          <button
            disabled={busy}
            type="button"
            className="button button-secondary"
            data-cancel={cancelLabel ? true : undefined}
            onClick={close}
          >
            {cancelLabel ?? "Đóng"}
          </button>
          <button disabled={busy || submitDisabled} className="button button-primary">
            {busy ? "Đang xử lý…" : submitLabel}
          </button>
        </div>
      </form>
    </Modal>
  );
}
