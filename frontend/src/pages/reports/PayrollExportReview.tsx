import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { Download } from "../payroll/Download";
import { sameReportRun, type ReportHeader } from "./payrollReportModel";
import { reports, type PayrollKind } from "./reportModel";

type ExportGroup = "SUMMARY" | "BREAKDOWN";
type Preview = {
  header: ReportHeader;
  filteredEmployeeId: number | null;
  employeeCount: number;
  group: ExportGroup;
  sheets: { name: string; columns: string[] }[];
};

const columnLabels: Record<string, string> = {
  period_id: "ID kỳ", period_code: "Mã kỳ", month: "Tháng", run_id: "ID lần tính",
  run_version: "Phiên lần tính", snapshot_version: "Phiên bản chụp", currency: "Tiền tệ",
  employees: "Số nhân viên", gross: "Tổng thu nhập", deductions: "Khấu trừ", net: "Thực nhận",
  outstanding: "Còn phải trả", paid_reconciled: "Đã trả theo đối soát", observed_at: "Thời điểm lấy nguồn",
  payslip_id: "ID phiếu", employee_id: "ID nhân viên", employee_code: "Mã nhân viên",
  settlement_status: "Trạng thái thanh toán", bhxh: "BHXH", bhyt: "BHYT", bhtn: "BHTN", pit: "Thuế TNCN",
  component: "Mã khoản", direction: "Loại khoản", amount: "Số tiền",
};
const sheetLabels: Record<string, string> = { Summary: "Tổng hợp", Payslips: "Phiếu lương", Components: "Khoản lương" };

export function PayrollExportReview({ path, header, employee, kind, readPurpose, close }: {
  path: string; header: ReportHeader; employee: number | null; kind: PayrollKind; readPurpose: string; close: () => void;
}) {
  const [purpose, setPurpose] = useState("");
  const group: ExportGroup = kind === "payrollSummary" ? "SUMMARY" : "BREAKDOWN";
  const params = new URLSearchParams({
    group, expectedRunId: String(header.runId), expectedRunVersion: String(header.runVersion),
    expectedSnapshotVersion: String(header.snapshotVersion), purpose: readPurpose,
  });
  if (employee != null) params.set("employeeId", String(employee));
  const { data, state, errorStatus } = useData<Preview>(path + "/export/preview?" + params);
  const verified = data && sameReportRun(header, data.header) && (data.filteredEmployeeId ?? null) === employee && data.group === group;
  const scope = employee == null ? "Lần tính được chọn của kỳ" : "Nhân viên #" + employee;
  params.set("purpose", purpose.trim());
  return (
    <Modal title="Rà soát xuất báo cáo" containerClassName="pr-period-dialog" onClose={close}>
      <div className="report-export-review">
        <label>Báo cáo<input readOnly value={reports[kind].title} /></label>
        <label>Định dạng<input readOnly value="Excel (.xlsx)" /></label>
        <label>Kỳ và phạm vi
          <input readOnly value={header.periodCode + " · " + displayValue(header.month, "month") + " · " + scope} />
        </label>
        <p className="report-note">Lần tính #{header.runId} v{header.runVersion} · Bản chụp v{header.snapshotVersion}</p>
        <label>Mục đích xuất
          <textarea value={purpose} maxLength={2000} onChange={event => setPurpose(event.target.value)} required />
        </label>
        {errorStatus === 403 ? <Alert>Bạn chưa có quyền xuất báo cáo trong phạm vi này.</Alert> : state}
        {data && !verified && <Alert>Phạm vi hoặc phiên nguồn không khớp. Tra cứu lại báo cáo trước khi xuất.</Alert>}
        {data && verified && (
          <section className="report-export-columns" aria-label="Các cột xuất đã xác nhận">
            <h3>Các cột trong tệp</h3>
            <p>{data.employeeCount} nhân viên trong phạm vi xuất</p>
            <dl>{data.sheets.map(sheet => (
              <div key={sheet.name}><dt>{sheetLabels[sheet.name] ?? sheet.name}</dt>
                <dd>{sheet.columns.map(column => columnLabels[column] ?? column).join(" · ")}</dd></div>
            ))}</dl>
          </section>
        )}
        <div className="ws-tools">
          <button type="button" className="button button-secondary" onClick={close}>Đóng rà soát</button>
          {verified && <Download workbook disabled={!purpose.trim()} path={path + "/export?" + params} />}
        </div>
      </div>
    </Modal>
  );
}
