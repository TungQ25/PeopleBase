import { useRef, useState, type ReactNode } from "react";
import { Alert, Modal } from "../../components/Common";
import { request } from "../../api/client";
import { DateTimeField } from "../../components/DateTimeField";
import { message, post } from "../my-attendance/data";
import { field } from "../attendance/field";
import { types, checkLines, type Order, type Context } from "./model";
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
export function Editor({ ctx, order }: { ctx: Context; order?: Order }) {
  const [ids, set] = useState(order?.details.map((_, i) => i) ?? [0]);
  return (
    <Form
      ctx={ctx}
      title={
        order
          ? "Sửa nháp #" + order.id
          : ctx.management
            ? "Tạo hộ đơn tăng ca"
            : "Tạo đơn tăng ca"
      }
      save={async (f, requestKey) => {
        const reason = field(f, "reason");
        if (!reason) throw Error("Nhập lý do tăng ca.");
        const details = checkLines(
          ids.map((i) => ({
            workDate: field(f, "day" + i),
            startTime: field(f, "start" + i),
            endTime: field(f, "end" + i),
          })),
        );
        const r = await request<{ id: number; warnings: string[] }>(
          ctx.url + (order ? "/" + order.id : ""),
          {
            method: order ? "PUT" : "POST",
            body: JSON.stringify({
              requestKey,
              reason,
              details,
              compensationType: field(f, "type"),
              expectedVersion: order?.version,
            }),
          },
        );
        return "Đã lưu nháp #" + r.id + ". " + (r.warnings ?? []).join(" ");
      }}
    >
      <label>
        Hình thức hưởng
        <select name="type" defaultValue={order?.originalType}>
          {Object.entries(types).map(([k, v]) => (
            <option key={k} value={k}>
              {v}
            </option>
          ))}
        </select>
      </label>
      {ids.map((i, j) => {
        const d = order?.details[i];
        return (
          <div key={i} className="ot-line">
            <strong>Khoảng tăng ca {j + 1}</strong>
            <label>
              Ngày làm việc
              <DateTimeField
                name={"day" + i}
                defaultValue={d?.workDate}
                required
              />
            </label>
            <div className="ws-tools">
              <label>
                Bắt đầu
                <DateTimeField
                  kind="time"
                  name={"start" + i}
                  defaultValue={d?.requestedStart.slice(0, 5)}
                  required
                />
              </label>
              <label>
                Kết thúc
                <DateTimeField
                  kind="time"
                  name={"end" + i}
                  defaultValue={d?.requestedEnd.slice(0, 5)}
                  required
                />
              </label>
            </div>
            {ids.length > 1 && (
              <button
                type="button"
                className="text-button"
                onClick={() => set(ids.filter((x) => x !== i))}
              >
                Xóa dòng
              </button>
            )}
          </div>
        );
      })}
      <button
        type="button"
        className="text-button"
        onClick={() =>
          set([...ids, Math.max(...ids, order?.details.length ?? 0) + 1])
        }
      >
        + Thêm khoảng giờ
      </button>
      <label>
        Lý do
        <textarea
          name="reason"
          required
          maxLength={2000}
          defaultValue={order?.reason}
        />
      </label>
      <small>Xác nhận để lưu nháp. Mở chi tiết để gửi duyệt.</small>
    </Form>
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
