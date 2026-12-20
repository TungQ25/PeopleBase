import { useRef, useState, type ReactNode } from "react";
import { Modal, Alert } from "../../components/Common";
import { message } from "../my-attendance/data";
export function Entry({
  title,
  children,
  submit,
  close,
  submitLabel = "Xác nhận",
  containerClassName,
}: {
  title: string;
  children: ReactNode;
  submit: (f: FormData) => Promise<void>;
  close: () => void;
  submitLabel?: string;
  containerClassName?: string;
}) {
  const [busy, set] = useState(false),
    [error, fail] = useState(""),
    pending = useRef(false);
  const cancel = () => {
    if (!pending.current) close();
  };
  return (
    <Modal title={title} onClose={cancel} containerClassName={containerClassName}>
      <form
        className="am-detail"
        onSubmit={async (e) => {
          e.preventDefault();
          if (pending.current) return;
          const f = new FormData(e.currentTarget);
          pending.current = true;
          set(true);
          fail("");
          try {
            await submit(f);
            close();
          } catch (err) {
            fail(message(err));
          } finally {
            pending.current = false;
            set(false);
          }
        }}
      >
        <fieldset className="pr-fields" disabled={busy}>
          {children}
        </fieldset>
        {error && <Alert>{error}</Alert>}
        <div className="ws-tools">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={cancel}
          >
            Đóng
          </button>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang xử lý…" : submitLabel}
          </button>
        </div>
      </form>
    </Modal>
  );
}
