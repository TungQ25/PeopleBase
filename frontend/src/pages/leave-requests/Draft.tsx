import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { request } from "../../api/client";
import { field } from "../attendance/field";
import { message, post } from "../my-attendance/data";
import {
  types,
  units,
  path,
  statuses,
  type Details,
  type Context,
} from "./data";
type Props = Context & { detail?: Details; close: () => void };
type Result = { id: number; status: string; warnings: string[] };
const warnings: Record<string, string> = {
  OVERTIME_DRAFT_OR_PENDING: "Có yêu cầu tăng ca nháp hoặc đang chờ.",
  LEAVE_HR_UNAVAILABLE: "Chưa có nhân sự đủ điều kiện duyệt.",
  LEAVE_MANAGER_UNAVAILABLE: "Cần định tuyến lại người quản lý.",
  LEAVE_CEO_MANAGER_HR_UNAVAILABLE: "Thiếu người duyệt có đủ hai quyền.",
};
const result = (v: Result) =>
  "Đơn #" +
  v.id +
  " · " +
  (statuses[v.status] ?? v.status) +
  " " +
  v.warnings.map((w) => warnings[w] ?? w).join(" ");
export function Draft({
  employee,
  detail,
  close,
  done,
  available,
}: Props & { available?: string[] }) {
  const [rows, set] = useState(
    () =>
      detail?.shifts.map((s, i) => ({
        key: i,
        date: s.date,
        unit: s.unit,
      })) ?? [{ key: 0, date: "", unit: "MORNING_SHIFT" }],
  );
  const [busy, lock] = useState(false),
    [error, fail] = useState(""),
    [key, renew] = useState(() => crypto.randomUUID());
  const header = detail?.request;
  return (
    <Modal
      title={
        (header ? "Sửa đơn #" + header.id : "Tạo đơn nghỉ") +
        " · Nhân viên #" +
        employee
      }
      onClose={() => {
        if (!busy) close();
      }}
    >
      <form
        className="am-detail"
        onChange={() => renew(crypto.randomUUID())}
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy) return;
          const f = new FormData(e.currentTarget),
            reason = field(f, "reason");
          if (!reason) return fail("Cần lý do nghỉ.");
          const details = rows.map((r) => ({
            date: field(f, "date" + r.key),
            unit: field(f, "unit" + r.key),
          }));
          const slots = details.flatMap((r) =>
            r.unit === "DAY"
              ? [r.date + "MORNING_SHIFT", r.date + "AFTERNOON_SHIFT"]
              : [r.date + r.unit],
          );
          if (new Set(slots).size !== slots.length)
            return fail("Trùng ca nghỉ. Kiểm tra ngày và buổi đã chọn.");
          lock(true);
          fail("");
          try {
            const v = await request<Result>(
              path(employee) + (header ? "/" + header.id : ""),
              {
                method: header ? "PUT" : "POST",
                body: JSON.stringify({
                  requestKey: key,
                  leaveType: field(f, "type"),
                  expectedVersion: header?.version,
                  reason,
                  details,
                }),
              },
            );
            close();
            done(result(v) + " · Mở chi tiết để gửi duyệt.");
          } catch (err) {
            fail(message(err));
          } finally {
            lock(false);
          }
        }}
      >
        <label>
          Loại nghỉ
          <select required name="type" defaultValue={header?.leaveType ?? ""}>
            <option value="">Chọn loại nghỉ</option>
            {(available ?? Object.keys(types)).map((k) => (
              <option key={k} value={k}>
                {types[k] ?? k}
              </option>
            ))}
          </select>
        </label>
        {rows.map((r, i) => (
          <fieldset key={r.key}>
            <legend>Ngày nghỉ {i + 1}</legend>
            <label>
              Ngày
              <DateTimeField
                name={"date" + r.key}
                defaultValue={r.date}
                required
              />
            </label>
            <label>
              Buổi
              <select name={"unit" + r.key} defaultValue={r.unit}>
                {Object.entries(units).map(([k, v]) => (
                  <option key={k} value={k}>
                    {v}
                  </option>
                ))}
              </select>
            </label>
            {rows.length > 1 && (
              <button
                type="button"
                className="text-button"
                onClick={() => {
                  renew(crypto.randomUUID());
                  set(rows.filter((x) => x !== r));
                }}
              >
                Bỏ dòng
              </button>
            )}
          </fieldset>
        ))}
        <button
          type="button"
          className="text-button"
          disabled={rows.length >= 124}
          onClick={() => {
            renew(crypto.randomUUID());
            set([
              ...rows,
              { key: rows.at(-1)!.key + 1, date: "", unit: "MORNING_SHIFT" },
            ]);
          }}
        >
          Thêm ngày
        </button>
        <label>
          Lý do nghỉ
          <textarea
            name="reason"
            defaultValue={detail?.reason}
            maxLength={2000}
            required
          />
        </label>
        {error && <Alert>{error}</Alert>}
        <div className="ws-tools">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Đóng
          </button>
          <button className="button button-primary" disabled={busy}>
            Lưu nháp
          </button>
        </div>
      </form>
    </Modal>
  );
}
export function Submit({
  employee,
  detail,
  management,
  close,
  done,
}: Props & { detail: Details }) {
  const [busy, lock] = useState(false),
    [error, fail] = useState(""),
    [requestKey] = useState(() => crypto.randomUUID());
  const r = detail.request;
  return (
    <Modal
      title={management ? "Gửi đơn #" + r.id : "Gửi đơn nghỉ"}
      containerClassName={management ? undefined : "personal-leave-dialog"}
      onClose={() => {
        if (!busy) close();
      }}
    >
      <div className="am-detail">
        <p>
          {management ? "Nhân viên #" + employee : r.requestCode} · {types[r.leaveType]} · {r.requestedDays} ngày
        </p>
        <p>
          Máy chủ kiểm tra lịch, giữ chỗ nếu dùng quỹ và chuyển đơn đến người
          duyệt.
        </p>
        {error && <Alert>{error}</Alert>}
        <div className="ws-tools">
          <button
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Quay lại
          </button>
          <button
            disabled={busy}
            className="button button-primary"
            onClick={async () => {
              lock(true);
              try {
                const v = await post<Result>(
                  path(employee) + "/" + r.id + "/submit",
                  { requestKey, expectedVersion: r.version },
                );
                done(result(v));
              } catch (err) {
                fail(message(err));
              } finally {
                lock(false);
              }
            }}
          >
            Xác nhận gửi
          </button>
        </div>
      </div>
    </Modal>
  );
}
