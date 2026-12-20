import { useState } from "react";
import { Alert, TableScroll } from "../../components/Common";
import { field } from "../attendance/field";
import { post } from "../my-attendance/data";
import { Entry } from "./Entry";
import { type Context } from "./model";

export type ImportResult = {
  periodId: number;
  batchId: number | null;
  accepted: { employeeId: number; versionNo: number; row: number }[];
  errors: { code: string; row: number }[];
};

const reasons: Record<string, string> = {
  INVALID_EMPLOYEE_CODE: "Thiếu mã, mã sai định dạng hoặc không tìm thấy nhân viên.",
  DUPLICATE_EMPLOYEE: "Nhân viên xuất hiện nhiều lần trong tệp. Sửa các dòng trùng.",
  INVALID_AMOUNT: "Kiểm tra cả bốn ô tiền. Mỗi ô cần một số nguyên VND không âm.",
  INELIGIBLE: "Nhân viên chưa đủ điều kiện tham gia kỳ lương này.",
};

export function Import({ ctx, close, done }: {
  ctx: Context; close: () => void; done: (result: ImportResult) => void;
}) {
  return (
    <Entry title="Nhập bảo hiểm và thuế từ Excel" close={close} submitLabel="Nhập các dòng hợp lệ"
      containerClassName="pr-period-dialog" submit={async (form) => {
        const fileAssetId = Number(field(form, "asset"));
        const sourceNote = field(form, "note");
        if (!Number.isSafeInteger(fileAssetId) || fileAssetId < 1) throw Error("Nhập ID tệp gốc hợp lệ.");
        if (!sourceNote) throw Error("Nhập nguồn số liệu.");
        if (!form.has("accept")) throw Error("Xác nhận ghi các dòng hợp lệ vào kỳ lương.");
        const result = await post<ImportResult>(ctx.path + "/inputs/deductions/import", {
          fileAssetId,
          sourceNote,
          idempotencyKey: `period-${ctx.period.id}-asset-${fileAssetId}`,
        });
        done(result);
      }}>
      <label>Kỳ lương<input value={ctx.period.code} readOnly /></label>
      <label>ID tệp XLSX gốc trong kho Payroll
        <input name="asset" required min="1" max={Number.MAX_SAFE_INTEGER} type="number" />
      </label>
      <div>Cột bắt buộc
        <code className="pr-deduction-columns">employee_code, bhxh_amount, bhyt_amount, bhtn_amount, pit_amount</code>
        <small>Một trang tính, tối đa 5 MiB và 1.000 dòng dữ liệu.</small>
      </div>
      <label>Ghi chú nguồn số liệu<textarea name="note" required maxLength={2000} /></label>
      <label className="pr-check">
        <input name="accept" type="checkbox" required />
        Ghi các dòng hợp lệ vào kỳ đã chọn. Các dòng này cần xác nhận sau khi nhập.
      </label>
    </Entry>
  );
}

const pageSize = 20;

export function ImportReceipt({ result, onlyErrors }: { result: ImportResult; onlyErrors: boolean }) {
  const [page, setPage] = useState(0);
  const rows = [
    ...result.errors.map((item) => ({
      row: item.row, status: "Dòng lỗi", detail: reasons[item.code] ?? item.code,
    })),
    ...(!onlyErrors ? result.accepted.map((item) => ({
      row: item.row, status: "Đã ghi · Chờ xác nhận",
      detail: `Nhân viên #${item.employeeId} · Phiên ${item.versionNo}`,
    })) : []),
  ].sort((a, b) => a.row - b.row);
  return (
    <section className="pr-periods" aria-label="Kết quả nhập Excel">
      <Alert type={result.errors.length ? "warning" : "success"}>
        {result.batchId == null ? "Không tạo lô" : "Lô #" + result.batchId}
        {" · "}{result.accepted.length} dòng hợp lệ đã ghi · {result.errors.length} dòng lỗi
      </Alert>
      {rows.length > 0 && (
        <div className="pr-period-table">
          <TableScroll label="Kết quả từng dòng Excel"><table>
            <thead><tr><th scope="col">Dòng Excel</th><th scope="col">Kết quả lúc nhập</th><th scope="col">Chi tiết</th></tr></thead>
            <tbody>{rows.slice(page * pageSize, (page + 1) * pageSize).map((item) => (
              <tr key={item.row}><th scope="row">{item.row}</th><td>{item.status}</td><td>{item.detail}</td></tr>
            ))}</tbody>
          </table></TableScroll>
        </div>
      )}
      {rows.length > pageSize && <div className="ws-tools">
        <button type="button" className="text-button" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</button>
        <span aria-live="polite">Trang {page + 1}/{Math.ceil(rows.length / pageSize)}</span>
        <button type="button" className="text-button" disabled={(page + 1) * pageSize >= rows.length}
          onClick={() => setPage(page + 1)}>Trang sau</button>
      </div>}
    </section>
  );
}
