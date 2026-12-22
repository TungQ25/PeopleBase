import { useState } from "react";
import { Alert } from "../../components/Common";
import { field } from "../attendance/field";
import { message, post } from "../my-attendance/data";
import type { Context } from "./model";
type Result = {
  batchId: number | null;
  accepted: { employeeId: number; versionNo: number; row: number }[];
  errors: { code: string; row: number }[];
};
const reasons: Record<string, string> = {
  INVALID_EMPLOYEE_CODE: "Mã nhân viên không hợp lệ",
  DUPLICATE_EMPLOYEE: "Trùng nhân viên trong tệp",
  INVALID_AMOUNT: "Số tiền không hợp lệ",
  INELIGIBLE: "Chưa đủ điều kiện tham gia kỳ",
};
export function Import({ ctx }: { ctx: Context }) {
  const [result, show] = useState<Result>(),
    [busy, set] = useState(false),
    [error, fail] = useState("");
  return (
    <>
      <h3>Nhập khấu trừ từ kho Payroll</h3>
      <p>
        Chỉ nhận ID tệp XLSX gốc của người nhập đã lưu trong kho, tối đa 5 MiB,
        một trang và 1.000 dòng dữ liệu.
      </p>
      <code>
        employee_code, bhxh_amount, bhyt_amount, bhtn_amount, pit_amount
      </code>
      <form
        className="am-detail"
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy) return;
          const f = new FormData(e.currentTarget),
            fileAssetId = Number(field(f, "id")),
            sourceNote = field(f, "note");
          fail("");
          show(undefined);
          if (!sourceNote) return fail("Nhập nguồn số liệu.");
          set(true);
          try {
            show(
              await post<Result>(ctx.path + "/inputs/deductions/import", {
                fileAssetId,
                sourceNote,
                idempotencyKey:
                  "period-" + ctx.period.id + "-asset-" + fileAssetId,
              }),
            );
          } catch (err) {
            fail(message(err));
          } finally {
            set(false);
          }
        }}
      >
        <label>
          ID tệp gốc
          <input
            name="id"
            required
            min="1"
            type="number"
            max={Number.MAX_SAFE_INTEGER}
          />
        </label>
        <label>
          Nguồn số liệu
          <textarea name="note" required maxLength={2000} />
        </label>
        <label className="pr-check">
          <input type="checkbox" required />
          Ghi ngay các dòng hợp lệ vào kỳ {ctx.period.code}, kể cả khi có dòng
          lỗi.
        </label>
        <div>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang nhập…" : "Nhập dữ liệu"}
          </button>
        </div>
      </form>
      {error && <Alert>{error}</Alert>}
      {result && (
        <div className="pr-box">
          <strong>
            {result.batchId ? "Lô #" + result.batchId : "Không ghi lô"} ·{" "}
            {result.accepted.length} dòng đã ghi · {result.errors.length} dòng
            lỗi
          </strong>
          {result.accepted.map((x) => (
            <p key={x.row}>
              Dòng {x.row} · Nhân viên #{x.employeeId} · Phiên {x.versionNo} ·
              Chờ xác nhận
            </p>
          ))}
          {result.errors.map((e) => (
            <p key={e.row}>
              Dòng {e.row} · {reasons[e.code] ?? e.code}
            </p>
          ))}
        </div>
      )}
    </>
  );
}
