import { useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { parseFinanceReportSource, matchesFinanceReportSource, type ReportSource } from "../reports/financeReportModel";
import { Alert, EmptyState, PageHeader, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { useData } from "../my-attendance/data";
import { day, instant, label, money, roleGrant, url, type Detail, type Slip, type Row } from "./model";
import { Command } from "./commands";
import Adjustments from "./Adjustments";

export default function Finance() {
  const { account } = useAuth();
  const payment = roleGrant(account?.grants, "payroll.view_payment");
  const [tab, select] = useState(payment ? "payments" : "adjustments");
  return <div className="page pf"><PageHeader title="Tài chính và thanh toán" description="Theo dõi nghĩa vụ đã duyệt, giao dịch thực tế và điều chỉnh có chứng cứ." />
    <nav className="pf-tabs" aria-label="Tài chính lương">
      {payment && <button className="button button-secondary" aria-pressed={tab === "payments"} onClick={() => select("payments")}>Thanh toán và công nợ</button>}
      {roleGrant(account?.grants, "payroll.view_adjustment") && <button className="button button-secondary" aria-pressed={tab === "adjustments"} onClick={() => select("adjustments")}>Điều chỉnh</button>}
    </nav>{tab === "payments" ? <Payments /> : <Adjustments />}</div>;
}
function Payments() {
  const [params] = useSearchParams(); const navigate = useNavigate();
  const source = parseFinanceReportSource(params);
  const [revision, refresh] = useState(0), [selected, choose] = useState<Slip>();
  const [search, find] = useState("");
  const { data, state } = useData<Slip[]>(source === undefined ? url + "/payslips" : null, revision);
  if (source === null) return <Alert>Liên kết báo cáo không hợp lệ. Vui lòng mở lại từ báo cáo Tài chính.</Alert>;
  if (source) return <DetailView key={JSON.stringify(source)} id={source.payslipId} expected={source}
    back={() => navigate(`/reports?financePeriodId=${encodeURIComponent(source.periodId)}`)} />;
  if (selected) return <DetailView key={selected.id} id={selected.id} back={() => { choose(undefined); refresh(n => n + 1); }} />;
  const rows = data?.filter(r => [r.employee_name, r.employee_code, r.period_code].join(" ").toLocaleLowerCase("vi-VN").includes(search.toLocaleLowerCase("vi-VN")));
  return <><div className="pf-tools"><label>Tìm nhân viên hoặc kỳ lương<input type="search" value={search} onChange={e => find(e.target.value)} /></label>
    <button className="button button-secondary" onClick={() => refresh(n => n + 1)}>Tải lại</button></div>{state}
    {rows?.length === 0 && <EmptyState title="Không có phiếu trong phạm vi được cấp" description="Chỉ hiển thị phiếu của Run đã duyệt được chọn." />}
    {!!rows?.length && <TableScroll label="Thanh toán và công nợ"><table><thead><tr><th>Nhân viên</th><th>Kỳ lương</th><th>Thực nhận</th><th>Còn phải trả</th><th>Hạn gốc</th><th>Trạng thái</th><th /></tr></thead><tbody>
      {rows.map(r => <tr key={r.id}><td><strong>{r.employee_name}</strong><small>{r.employee_code}</small></td><td>{r.period_code}</td><td>{money(r.net_amount)}</td><td>{money(r.outstanding?.outstanding_amount)}</td><td>{day(r.original_due_date)}</td><td>{label(r.outstanding?.settlement_status)}</td><td><button className="text-button" onClick={() => choose(r)}>Xem chi tiết</button></td></tr>)}
    </tbody></table></TableScroll>}</>;
}
const fields: Record<string, string> = { version_no: "Phiên bản", method: "Phương thức", status: "Trạng thái", amount: "Số tiền", payment_date: "Ngày thực tế", reference: "Tham chiếu", recorded_at: "Thời điểm ghi", entry_no: "Số bút toán", balance_before: "Trước đối soát", balance_after: "Sau đối soát", outstanding_amount: "Còn phải trả", supplementary_expected_date: "Ngày hẹn bổ sung", decisionState: "Quyết định", reason: "Lý do", state: "Trạng thái", recipientLabel: "Người nhận", channel: "Kênh cung cấp", expiresAt: "Hết hạn", recordedAt: "Thời điểm ghi" };
function cell(row: Row, column: string) {
  if (["amount", "balance_before", "balance_after", "outstanding_amount"].includes(column)) return money(row[column]);
  if (["payment_date", "supplementary_expected_date"].includes(column)) return day(row[column]);
  if (["recorded_at", "recordedAt", "expiresAt"].includes(column)) return instant(row[column]);
  return label(row[column]);
}
function Records({ title, rows, columns, action }: { title: string; rows: Row[]; columns: string[]; action?: (row: Row) => React.ReactNode }) {
  return <section className="panel"><h2>{title}</h2>{!rows.length ? <p>Chưa có bản ghi.</p> : <TableScroll label={title}><table><thead><tr>{columns.map(c => <th key={c}>{fields[c] ?? c}</th>)}{action && <th>Thao tác</th>}</tr></thead><tbody>{rows.map((r, i) => <tr key={String(r.id ?? i)}>{columns.map(c => <td key={c}>{cell(r, c)}</td>)}{action && <td>{action(r)}</td>}</tr>)}</tbody></table></TableScroll>}</section>;
}
function DetailView({ id, back, expected }: { id: string; back: () => void; expected?: ReportSource }) {
  const [revision, refresh] = useState(0), [command, open] = useState<{ action: string; row?: Row }>(), [notice, show] = useState("");
  const { data: received, state } = useData<Detail>(`${url}/payslips/${id}`, revision);
  const mismatch = expected && received && !matchesFinanceReportSource(expected, received);
  const d = mismatch ? undefined : received;
  const ready = d && d.dependencies.source && d.dependencies.evidence && d.dependencies.operational;
  const permitted = (action: string) => !expected && d?.allowedActions.includes(action);
  return <><div className="pf-tools"><button className="button button-secondary" onClick={back}>Danh sách thanh toán</button><button className="button button-secondary" onClick={() => refresh(n => n + 1)}>Tải lại</button></div>{state}{notice && <Alert type="success">{notice}</Alert>}
    {mismatch && <Alert>Nguồn hoặc phiên bản đã thay đổi so với báo cáo. Vui lòng quay lại báo cáo và tra cứu lại.</Alert>}
    {expected && d && <p>Chi tiết chỉ đọc từ đúng kỳ và phiên bản của báo cáo.</p>}
    {d && <><h2>{String(d.employee_name)} · {String(d.period_code)}</h2>{!expected && <dl className="pf-cards"><div className="panel"><dt>Thực nhận đã duyệt</dt><dd>{money(d.net_amount)}</dd></div><div className="panel"><dt>Còn phải trả</dt><dd>{money(d.outstanding?.outstanding_amount)}</dd></div><div className="panel"><dt>Hạn gốc</dt><dd>{String(d.original_due_date)}</dd></div><div className="panel"><dt>Trạng thái</dt><dd>{label(d.outstanding?.settlement_status)}</dd></div></dl>}
      <p>Ngày nghiệp vụ {d.businessDate} · {d.timezone}. Chỉ giao dịch thành công đã đối soát mới giảm công nợ.</p>
      {!ready && <Alert type="info">Dịch vụ xác minh chưa sẵn sàng. Các thao tác cần chứng cứ được giữ đóng.</Alert>}
      <div className="pf-tools">{[["INSTRUCTION", "Lập chỉ dẫn"], ["PAYMENT", "Ghi giao dịch"], ["EXCEPTION", "Đề xuất ngoại lệ"], ["DELIVER", "Cung cấp phiếu bảo mật"]].map(([a, title]) => permitted(a) && <button key={a} className="button button-primary" disabled={!ready || a === "DELIVER" && !d.dependencies.delivery} onClick={() => open({ action: a })}>{title}</button>)}
        {!expected && <CloseReadiness period={String(d.period_id)} />}</div>
      <Records title="Chỉ dẫn thanh toán" rows={d.instructions} columns={["version_no", "method", "reason"]} />
      <Records title="Giao dịch thực tế" rows={d.payments} columns={["method", "status", "amount", "payment_date", "reference"]} action={r => <div className="pf-tools">
        {["SUCCESS", "REVERSED"].includes(String(r.status)) && permitted("RECONCILE") && <button className="text-button" disabled={!ready} onClick={() => open({ action: "RECONCILE", row: r })}>Đối soát</button>}
        {r.status === "SUCCESS" && permitted("REVERSE") && <button className="text-button" disabled={!ready} onClick={() => open({ action: "REVERSE", row: r })}>Ghi đảo giao dịch</button>}
        {["PENDING", "FAILED"].includes(String(r.status)) && permitted("PAYMENT") && <button className="text-button" disabled={!ready} onClick={() => open({ action: "PAYMENT", row: r })}>{r.status === "FAILED" ? "Ghi lần thử lại" : "Ghi kết quả"}</button>}
      </div>} />
      <Records title="Sổ đối soát" rows={d.ledger} columns={["entry_no", "balance_before", "balance_after", "recorded_at"]} />
      <Records title="Ngoại lệ đóng kỳ" rows={d.exceptions as unknown as Row[]} columns={["version_no", "outstanding_amount", "supplementary_expected_date", "decisionState"]} action={expected ? undefined : r => (d.exceptions.find(e => e.id === r.id)?.allowedDecisions ?? []).map(a => <button key={a} className="text-button" disabled={a === "APPROVE" && !ready} onClick={() => open({ action: "EXCEPTION_" + a, row: r })}>{a === "APPROVE" ? "Duyệt" : "Từ chối"}</button>)} />
      {permitted("DELIVER") && <DeliveryHistory id={id} revision={revision} receipt={r => open({ action: "DELIVERY_RECEIPT", row: r })} />}
      {command && <Command detail={d} {...command} close={() => open(undefined)} done={() => { open(undefined); show("Đã ghi nhận. Dữ liệu đã được tải lại."); refresh(n => n + 1); }} />}
    </>}</>;
}
function CloseReadiness({ period }: { period: string }) {
  const { account } = useAuth();const [open, show] = useState(false);
  const can = account?.grants.some(g => g.permission === "payroll.close_period" && g.scope === "ORGANIZATION" && roleGrant([g], g.permission));
  const { data, state } = useData<{ readiness: { businessReady: boolean; operationalReady: boolean; blockers: string[] } }>(open ? `${url}/periods/${period}/close-readiness` : null);
  return can ? <div><button className="button button-secondary" onClick={() => show(v => !v)}>Kiểm tra đóng kỳ</button>{open && <section className="panel"><h2>Điều kiện đóng kỳ</h2>{state}{data && <><p>{data.readiness.businessReady ? "Đủ chứng cứ nghiệp vụ." : "Còn điều kiện nghiệp vụ chưa đủ."}</p><p>Đóng kỳ chưa đủ điều kiện vận hành.</p><button className="button button-primary" disabled>Đóng kỳ</button></>}</section>}</div> : null;
}
function DeliveryHistory({ id, revision, receipt }: { id: string; revision: number; receipt: (row: Row) => void }) {
  const { data, state } = useData<Row[]>(`${url}/payslips/${id}/deliveries`, revision);
  return <section><h2>Lịch sử cung cấp phiếu</h2>{state}{data && <Records title="Cung cấp bảo mật" rows={data} columns={["state", "recipientLabel", "channel", "expiresAt", "recordedAt"]} action={r => r.state === "PREPARED" && <button className="text-button" onClick={() => receipt(r)}>Ghi receipt</button>} />}</section>;
}
