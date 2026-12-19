import { useRef, useState, type ReactNode } from "react";
import { Alert, Modal } from "../../components/Common";
import { message, post } from "../my-attendance/data";
import { types, type Order, type Context } from "./model";
export function Form({
  ctx,
  title,
  children,
  save,
}: {
  ctx: Context;
  title: string;
  children: ReactNode;
  save: (f: FormData, key: string) => Promise<string>;
}) {
  const [busy, set] = useState(false),
    [error, fail] = useState("");
  const last = useRef({ key: "", body: "" });
  return (
    <Modal
      title={title + " · Nhân viên #" + ctx.employee}
      onClose={() => {
        if (!busy) ctx.close();
      }}
    >
      <form
        className="am-detail"
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy) return;
          const f = new FormData(e.currentTarget),
            body = JSON.stringify([...f.entries()]);
          if (last.current.body !== body)
            last.current = { body, key: crypto.randomUUID() };
          set(true);
          fail("");
          try {
            ctx.done(await save(f, last.current.key));
          } catch (err) {
            fail(message(err));
          } finally {
            set(false);
          }
        }}
      >
        <fieldset disabled={busy} className="ot-fields">
          {children}
        </fieldset>
        {error && <Alert>{error}</Alert>}
        <div className="ws-tools">
          <button
            type="button"
            disabled={busy}
            className="button button-secondary"
            onClick={ctx.close}
          >
            Đóng
          </button>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang xử lý…" : "Xác nhận"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
export function Send({ ctx, order }: { ctx: Context; order: Order }) {
  return (
    <Form
      ctx={ctx}
      title={"Gửi duyệt #" + order.id}
      save={async (_, requestKey) => {
        const r = await post<{ warnings: string[] }>(
          ctx.url + "/" + order.id + "/submit",
          { requestKey, expectedVersion: order.version },
        );
        return "Đã gửi duyệt. " + (r.warnings ?? []).join(" ");
      }}
    >
      <p>
        {order.reason} · {types[order.originalType]} · {order.details.length}{" "}
        khoảng giờ
      </p>
    </Form>
  );
}
