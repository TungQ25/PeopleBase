import { useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { ImportReceipt, type ImportResult } from "./Import";
import { labels, money, type Context, type Period } from "./model";

import { deductionFields, deductionKeys, type Deduction } from "./deductionModel";

type Register = {
  confirmed: number;
  pending: number;
  items: { employeeId: number; deduction: Deduction }[];
  nextAfterEmployeeId: number | null;
};
type Batches = {
  items: { id: number; importedById: number; importedAt: string; visibleRows: number }[];
  nextBeforeBatchId: number | null;
};

export function DeductionRegister({ ctx, periods, selectPeriod, revision, receipt, review }: {
  ctx: Context;
  periods: Period[];
  selectPeriod: (id: number) => void;
  revision: number;
  receipt?: ImportResult;
  review: (id: number, history?: boolean) => void;
}) {
  const [employee, selectEmployee] = useState("");
  const [filter, setFilter] = useState("");
  const [history, showHistory] = useState(false);
  const [pages, setPages] = useState<number[]>([]);
  const [search, setSearch] = useState("");
  const [notice, setNotice] = useState("");
  const cursor = pages.at(-1);
  const path = ctx.path + "/inputs/deductions";
  const query = new URLSearchParams();
  if (employee) query.set("employeeId", employee);
  if (filter === "confirmed" || filter === "pending") query.set("confirmed", String(filter === "confirmed"));
  if (cursor != null && !history) query.set("afterEmployeeId", String(cursor));
  const register = useData<Register>(history ? null : path + "?" + query, revision);
  const batchQuery = new URLSearchParams();
  if (employee) batchQuery.set("employeeId", employee);
  if (cursor != null && history) batchQuery.set("beforeBatchId", String(cursor));
  const batches = useData<Batches>(history ? path + "/batches?" + batchQuery : null, revision);
  const next = history ? batches.data?.nextBeforeBatchId : register.data?.nextAfterEmployeeId;
  return (
    <section className="pr-periods" aria-label="Bảng bảo hiểm và thuế">
      {!history && (
        <dl className="pr-period-cards pr-source-cards">
          <div className="panel"><dt>Đã xác nhận</dt><dd>{register.data?.confirmed ?? "—"}</dd></div>
          <div className="panel"><dt>Chờ xác nhận</dt><dd>{register.data?.pending ?? "—"}</dd></div>
          <div className="panel"><dt>Dòng lỗi của lượt nhập</dt><dd>{receipt?.errors.length ?? "—"}</dd></div>
        </dl>
      )}
      <div className="ws-tools">
        <button type="button" className="text-button" aria-pressed={!history} onClick={() => { showHistory(false); setPages([]); }}>
          Dòng hiện hành
        </button>
        <button type="button" className="text-button" aria-pressed={history} onClick={() => { showHistory(true); setPages([]); }}>
          Lịch sử lô nhập
        </button>
      </div>
      <form className="panel pr-period-filters pr-deduction-filters" onSubmit={(event) => {
        event.preventDefault();
        const value = search.trim();
        if (value && (!/^\d+$/.test(value) || !Number.isSafeInteger(Number(value)) || Number(value) < 1)) {
          setNotice("Nhập ID nhân viên hợp lệ.");
          return;
        }
        setNotice("");
        selectEmployee(value);
        setPages([]);
      }}>
        <label>Kỳ lương
          <select value={ctx.period.id} onChange={(event) => selectPeriod(Number(event.target.value))}>
            {periods.map((period) => <option key={period.id} value={period.id}>
              {period.code} · {labels[period.status] ?? period.status}
            </option>)}
          </select>
        </label>
        {!history && <label>Trạng thái dòng
          <select value={filter} onChange={(event) => { setFilter(event.target.value); setPages([]); }}>
            <option value="">Tất cả</option>
            <option value="pending">Chờ xác nhận</option>
            <option value="confirmed">Đã xác nhận</option>
            <option value="invalid" disabled={!receipt}>Lỗi của lượt nhập</option>
          </select>
        </label>}
        <label>ID nhân viên
          <input type="search" inputMode="numeric" value={search} placeholder="Tất cả trong phạm vi"
            onChange={(event) => setSearch(event.target.value)} />
        </label>
        <div className="ws-tools">
          <button type="submit" className="button button-secondary">Lọc</button>
          {employee && <button type="button" className="text-button" onClick={() => {
            setSearch(""); selectEmployee(""); setPages([]); setNotice("");
          }}>Bỏ lọc nhân viên</button>}
        </div>
      </form>
      {notice && <Alert type="warning">{notice}</Alert>}
      {history ? <>
        {batches.state}
        {batches.data && (batches.data.items.length ? <div className="pr-period-table">
          <TableScroll label="Lịch sử lô nhập khấu trừ"><table>
            <thead><tr><th scope="col">Lô nhập</th><th scope="col">Kỳ lương</th><th scope="col">Tệp nguồn</th>
              <th scope="col">Người nhập / Thời điểm</th><th scope="col">Dòng đã ghi trong phạm vi</th></tr></thead>
            <tbody>{batches.data.items.map((batch) => <tr key={batch.id}>
              <th scope="row">#{batch.id}</th><td>{ctx.period.code}</td><td>Tham chiếu kho Payroll</td>
              <td>Tài khoản #{batch.importedById}<small>{timestamp(batch.importedAt)}</small></td><td>{batch.visibleRows}</td>
            </tr>)}</tbody>
          </table></TableScroll>
        </div> : <EmptyState title="Chưa có lô nhập trong phạm vi" description="Các lô có dòng đã ghi xuất hiện theo thứ tự mới nhất." />)}
        <Alert type="info">Xem phiên bản, lô nguồn và người xác nhận trong lịch sử của từng nhân viên.</Alert>
        {employee && <div>
          <button type="button" className="text-button" onClick={() => review(Number(employee), true)}>Xem phiên bản của nhân viên #{employee}</button>
        </div>}
      </> : filter === "invalid" && receipt
        ? <ImportReceipt key={"errors:" + revision} result={receipt} onlyErrors />
        : <>
          {register.state}
          {register.data && (register.data.items.length ? <div className="pr-period-table">
            <TableScroll label="Dòng bảo hiểm và thuế hiện hành"><table>
              <thead><tr><th scope="col">Nhân viên</th>
                {deductionKeys.map((key) => <th scope="col" key={key}>{deductionFields[key]}</th>)}
                <th scope="col">Trạng thái</th><th scope="col">Thao tác</th></tr></thead>
              <tbody>{register.data.items.map(({ employeeId, deduction }) => <tr key={employeeId}>
                <th scope="row">#{employeeId}<small>Phiên {deduction.versionNo}</small></th>
                {deductionKeys.map((key) => <td key={key}>{money(deduction[key])}</td>)}
                <td>{deduction.decision.confirmed ? "Đã xác nhận" : "Chờ xác nhận"}</td>
                <td><button type="button" className="text-button" aria-label={`Xem đầu vào nhân viên #${employeeId}`}
                  onClick={() => review(employeeId)}>Chi tiết</button></td>
              </tr>)}</tbody>
            </table></TableScroll>
          </div> : <EmptyState title="Chưa có dòng khấu trừ phù hợp"
            description="Tra theo nhân viên để kiểm tra dữ liệu còn thiếu hoặc nhập số liệu từ nguồn đã xác minh." />)}
          {receipt && <ImportReceipt key={revision} result={receipt} onlyErrors={false} />}
        </>}
      {(history || filter !== "invalid") && (pages.length > 0 || next != null) && <div className="ws-tools">
        <button type="button" className="text-button" disabled={!pages.length} onClick={() => setPages(pages.slice(0, -1))}>Trang trước</button>
        <span aria-live="polite">Trang {pages.length + 1}</span>
        <button type="button" className="text-button" disabled={next == null}
          onClick={() => { if (next != null) setPages([...pages, next]); }}>Trang sau</button>
      </div>}
    </section>
  );
}
