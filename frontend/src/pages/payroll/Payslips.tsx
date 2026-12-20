import { useEffect, useRef, useState, type ReactNode } from "react";
import { Alert, EmptyState, Modal, TableScroll } from "../../components/Common";
import { displayValue, timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { names } from "../payroll-policies/model";
import { snapshotSourceLabel } from "./inputTransitionModel";
import { labels, type Context } from "./model";
import { publicationLabel, readinessLabels, samePayslip, settlementLabels, type ManagedVersion, type ManagementDetail } from "./payslipManagement";
import { sourceMoney } from "./sourceReviewModel";
import type { Detail } from "./Slip";

type Query = { employee?: number; purpose: string; revision: number };
type Page = { periodId: number; items: ManagedVersion[]; nextBeforeId: number | null };

const date = (value: string | null) => value ? displayValue(value, "date") : "—";
const runLabel = (value: string) => value === "SUPERSEDED" ? "Đã thay thế" : labels[value] ?? value;

export function Payslips({ ctx }: { ctx: Context }) {
  const [query, set] = useState<Query>();
  const [error, fail] = useState("");
  const path = ctx.path + "/payslips";
  return (
    <section className="pr-periods" aria-label="Danh sách phiếu lương quản lý">
      <h3>Phiếu lương của kỳ</h3>
      <form className="ws-tools" onSubmit={(event) => {
        event.preventDefault();
        const form = new FormData(event.currentTarget);
        const input = String(form.get("employee") ?? "").trim();
        const employee = input ? Number(input) : undefined;
        const purpose = String(form.get("purpose") ?? "").trim();
        if (employee !== undefined && (!/^\d+$/.test(input) || !Number.isSafeInteger(employee) || employee < 1)) {
          fail("Nhập ID nhân viên là số nguyên dương.");
          return;
        }
        if (!purpose) { fail("Nhập mục đích để tra cứu phiếu."); return; }
        fail("");
        set((previous) => ({ employee, purpose, revision: (previous?.revision ?? 0) + 1 }));
      }}>
        <label>ID nhân viên (tùy chọn)
          <input name="employee" type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" />
        </label>
        <label>Mục đích tra cứu
          <input name="purpose" required maxLength={2000} placeholder="Kiểm tra phiếu lương" />
        </label>
        <button className="button button-primary">Tra cứu phiếu</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {query && <Roster key={query.revision} ctx={ctx} path={path} query={query} />}
    </section>
  );
}

function Roster({ ctx, path, query }: { ctx: Context; path: string; query: Query }) {
  const [pages, setPages] = useState<number[]>([]);
  const [selected, choose] = useState<ManagedVersion>();
  const [revision, reload] = useState(0);
  const results = useRef<HTMLDivElement>(null);
  const returning = useRef(false);
  const before = pages.at(-1);
  const params = new URLSearchParams({ purpose: query.purpose });
  if (query.employee !== undefined) params.set("employeeId", String(query.employee));
  if (before !== undefined) params.set("beforeId", String(before));
  const { data, state } = useData<Page>(path + "?" + params, revision);
  useEffect(() => {
    if (!selected && returning.current && results.current) {
      results.current.focus();
      returning.current = false;
    }
  }, [selected, data]);
  function back() { returning.current = true; choose(undefined); }
  if (selected) return <ManagedDetail ctx={ctx} row={selected} path={path} purpose={query.purpose}
    back={back} refresh={() => { back(); reload((n) => n + 1); }} />;
  if (!data) return state;
  if (data.periodId !== ctx.period.id || data.items.some(({ version }) =>
    version.periodId !== ctx.period.id || (query.employee !== undefined && version.employeeId !== query.employee))) {
    return <Alert>Kết quả tra cứu khác kỳ hoặc nhân viên đã chọn.</Alert>;
  }
  return (
    <div className="pr-periods" tabIndex={-1} ref={results}>
      {data.items.length ? (
        <div className="pr-period-table"><TableScroll label="Danh sách phiếu lương">
          <table>
            <thead><tr>
              <th scope="col">Phiếu lương / Nhân viên</th><th scope="col">Phiên tính</th><th scope="col">Thực nhận</th>
              <th scope="col">Phát hành</th><th scope="col">Thanh toán</th><th scope="col">Chi tiết</th>
            </tr></thead>
            <tbody>{data.items.map((row) => {
              const { version, latestDocument, settlement } = row;
              return <tr key={version.payslipId}>
                <th scope="row">#{version.payslipId}<small>Nhân viên #{version.employeeId}</small></th>
                <td>Phiên {version.runVersion} · #{version.runId}<small>{runLabel(version.runStatus)}</small></td>
                <td>{sourceMoney(version.net)}</td>
                <td>{publicationLabel(row)}{latestDocument && <small>{timestamp(latestDocument.recordedAt)}</small>}</td>
                <td>{settlementLabel(settlement)}</td>
                <td>{version.complete ? (
                  <button type="button" className="text-button" aria-label={`Xem phiếu #${version.payslipId}`}
                    onClick={() => choose(row)}>Xem</button>
                ) : "Thiếu căn cứ"}</td>
              </tr>;
            })}</tbody>
          </table>
        </TableScroll></div>
      ) : <EmptyState title="Chưa có phiếu trong phạm vi tra cứu"
        description="Phiếu đã lập trong kỳ sẽ xuất hiện theo quyền xem của bạn." />}
      {(pages.length > 0 || data.nextBeforeId != null) && (
        <div className="ws-tools">
          <button type="button" className="text-button" disabled={!pages.length}
            onClick={() => setPages(pages.slice(0, -1))}>Trang trước</button>
          <span aria-live="polite">Trang {pages.length + 1}</span>
          <button type="button" className="text-button" disabled={data.nextBeforeId == null} onClick={() => {
            if (data.nextBeforeId != null) setPages([...pages, data.nextBeforeId]);
          }}>Trang sau</button>
        </div>
      )}
    </div>
  );
}

function ManagedDetail({ ctx, row, path, purpose, back, refresh }: {
  ctx: Context; row: ManagedVersion; path: string; purpose: string; back: () => void; refresh: () => void;
}) {
  const [checking, check] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  const summary = row.version;
  const params = "?" + new URLSearchParams({ purpose });
  const { data, state } = useData<ManagementDetail>(`${path}/${summary.employeeId}/versions/${summary.runVersion}${params}`);
  const valid = data && samePayslip(summary, data.payslip.version)
    && (data.latestDocument == null || data.latestDocument.payslipId === summary.payslipId);
  return (
    <section className="pr-periods" aria-label="Chi tiết phiếu lương quản lý">
      <div className="ws-tools">
        <h3 tabIndex={-1} ref={heading}>Phiếu lương #{summary.payslipId}</h3>
        <button type="button" className="text-button" onClick={back}>Về danh sách phiếu</button>
      </div>
      {state}
      {data && !valid && <Alert>Phiếu hoặc phiên tính đã thay đổi. <button type="button" className="text-button"
        onClick={refresh}>Tải lại danh sách</button></Alert>}
      {data && valid && (
        <>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Nhân viên</dt><dd>#{summary.employeeId}</dd></div>
            <div><dt>Kỳ lương</dt><dd>{summary.periodCode}<small>{date(summary.periodStart)} – {date(summary.periodEnd)}</small></dd></div>
            <div><dt>Phiên tính / Bản chụp</dt><dd>#{summary.runId} · Phiên {summary.runVersion}
              <small>Bản chụp phiên {summary.snapshotVersion} · {runLabel(summary.runStatus)}</small></dd></div>
            <div><dt>Trạng thái kỳ</dt><dd>{labels[ctx.period.status] ?? ctx.period.status}</dd></div>
            <div><dt>Hạn trả gốc</dt><dd>{date(summary.originalDueDate)}</dd></div>
            <div><dt>Phát hành</dt><dd>{publicationLabel({ version: summary, latestDocument: data.latestDocument })}
              {data.latestDocument && <small>{timestamp(data.latestDocument.recordedAt)} · Tài liệu v{data.latestDocument.revision}</small>}</dd></div>
          </dl>
          <div className="ws-tools">
            <button type="button" className="button button-secondary" onClick={() => check(true)}>
              Kiểm tra điều kiện phát hành
            </button>
          </div>
          <ManagedAmounts data={data}
            source={(id) => <Source path={`${ctx.path}/employees/${summary.employeeId}/payslips/${summary.runVersion}/sources/${id}${params}`}
              reference={id} />} />
          {checking && <PublicationCheck data={data} close={() => check(false)} />}
        </>
      )}
    </section>
  );
}

function PublicationCheck({ data, close }: { data: ManagementDetail; close: () => void }) {
  const version = data.payslip.version;
  return (
    <Modal title="Điều kiện phát hành phiếu lương" containerClassName="pr-period-dialog" onClose={close}>
      <div className="am-detail">
        <dl className="pr-period-facts pr-source-cards">
          <div><dt>Phiếu lương</dt><dd>#{version.payslipId} · Nhân viên #{version.employeeId}</dd></div>
          <div><dt>Phiên và bản chụp</dt><dd>#{version.runId} · Phiên {version.runVersion}
            <small>Bản chụp phiên {version.snapshotVersion} · {runLabel(version.runStatus)}</small></dd></div>
          <div><dt>Phiên được chọn của kỳ</dt><dd>{version.selected ? "Được chọn" : "Phiên ngoài lựa chọn"}</dd></div>
          <div><dt>Tài liệu hiện hành</dt><dd>{publicationLabel({ version, latestDocument: data.latestDocument })}</dd></div>
        </dl>
        <Alert type={data.publicationReadiness === "READY" ? "success" : "info"}>
          {readinessLabels[data.publicationReadiness] ?? "Chưa xác minh điều kiện phát hành"}
        </Alert>
        <p className="pr-note">Phát hành xét theo quyền trên phiếu và phiên được duyệt. Chi trả và thông tin ngân hàng thuộc bước riêng.</p>
        <div className="ws-tools"><button type="button" className="button button-secondary" onClick={close}>Quay lại phiếu</button></div>
      </div>
    </Modal>
  );
}

function settlementLabel(settlement: Detail["settlement"]) {
  return settlement ? settlementLabels[settlement.status] ?? settlement.status : "Chưa có dữ liệu xác nhận";
}

function ManagedAmounts({ data, source }: {
  data: ManagementDetail; source: (id: number) => ReactNode;
}) {
  const { payslip: { version, items, workCredits, standardMinutes, payableMinutes, confirmedDeductions, settlement } } = data;
  const payableDays = workCredits.filter((entry) => entry.payableMinutes > 0);
  return (
    <>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Phút chuẩn toàn kỳ</dt><dd>{standardMinutes ?? "—"}</dd></div>
        <div><dt>Phút hưởng lương</dt><dd>{payableMinutes}</dd></div>
        <div><dt>Ngày đầu và cuối có phút hưởng</dt><dd>{payableDays.length
          ? date(payableDays[0].date) + " – " + date(payableDays.at(-1)!.date) : "—"}</dd></div>
      </dl>
      <h4>Giai đoạn lương</h4>
      <div className="pr-period-table"><TableScroll label="Giai đoạn lương của phiếu">
        <table>
          <thead><tr><th scope="col">Hiệu lực</th><th scope="col">Mức lương tháng</th>
            <th scope="col">Phút hưởng</th><th scope="col">Lương cơ bản</th></tr></thead>
          <tbody>{data.salarySegments.map((segment) => <tr key={segment.from}>
            <th scope="row">{date(segment.from)} đến trước {date(segment.toExclusive)}</th>
            <td>{sourceMoney(segment.monthlySalary)}</td><td>{segment.payableMinutes}</td><td>{sourceMoney(segment.amount)}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll></div>
      <h4>Thu nhập và khấu trừ</h4>
      <div className="pr-period-table"><TableScroll label="Các khoản trên phiếu">
        <table><thead><tr><th scope="col">Khoản</th><th scope="col">Căn cứ</th><th scope="col">Số tiền</th></tr></thead>
          <tbody>{items.map((item) => <tr key={item.id}>
            <th scope="row">{names[item.component] ?? item.component}
              <small>{item.direction === "DEDUCTION" ? "Khấu trừ" : "Thu nhập"}</small>
              {item.component === "EMPLOYEE_INSURANCE" && <>
                <small>BHXH {sourceMoney(confirmedDeductions.bhxh)}</small>
                <small>BHYT {sourceMoney(confirmedDeductions.bhyt)}</small>
                <small>BHTN {sourceMoney(confirmedDeductions.bhtn)}</small>
              </>}
            </th>
            <td><details>
              <summary>Căn cứ khoản tính</summary>
              <p>{item.formula}</p>
              <p>Số lượng {item.quantity ?? "—"} · Đơn giá {sourceMoney(item.rate)} · Hệ số {item.multiplier ?? "—"}</p>
              {source(item.sourceReferenceId)}
            </details></td>
            <td>{sourceMoney(item.amount)}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll></div>
      <details>
        <summary>Công hưởng lương theo ngày</summary>
        <div className="pr-period-table"><TableScroll label="Công hưởng lương trên phiếu"><table>
          <thead><tr><th scope="col">Ngày</th><th scope="col">Ca</th><th scope="col">Phút chuẩn</th><th scope="col">Phút hưởng</th>
            <th scope="col">Căn cứ công</th></tr></thead>
          <tbody>{workCredits.map((credit) => <tr key={credit.date + credit.slot}>
            <th scope="row">{date(credit.date)}</th><td>{credit.slot}</td><td>{credit.standardMinutes}</td><td>{credit.payableMinutes}</td>
            <td>{credit.reason}</td>
          </tr>)}</tbody>
        </table></TableScroll></div>
      </details>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Tổng thu nhập</dt><dd>{sourceMoney(version.gross)}</dd></div>
        <div><dt>Tổng khấu trừ</dt><dd>{sourceMoney(version.deductions)}</dd></div>
        <div><dt>Thực nhận</dt><dd>{sourceMoney(version.net)}</dd></div>
        <div><dt>Tình trạng thanh toán</dt><dd>{settlementLabel(settlement)}</dd></div>
        <div><dt>Dư phải trả theo đối soát</dt><dd>{settlement ? sourceMoney(settlement.outstanding) : "—"}</dd></div>
      </dl>
    </>
  );
}

const referenceLabels: Record<string, string> = {
  assignmentId: "Phân công", contractId: "Hợp đồng", compensationId: "Phân bổ lương",
  attendanceVersionId: "Phiên công", leaveRequestId: "Yêu cầu nghỉ", overtimeDetailId: "Chi tiết OT",
  bonusProposalId: "Đề xuất thưởng", bonusVersion: "Phiên thưởng", manualInputId: "Khoản nhập tay",
  deductionVersion: "Phiên khấu trừ",
};

function Source({ path, reference }: { path: string; reference: number }) {
  const [open, set] = useState(false);
  const { data, state } = useData<Record<string, string | number | null>>(open ? path : null);
  return (
    <>
      <button type="button" className="text-button" onClick={() => set(!open)} aria-expanded={open}>
        {open ? "Ẩn nguồn" : "Xem nguồn"}
      </button>
      {state}
      {data && (data.referenceId !== reference ? <Alert>Tham chiếu nguồn không khớp.</Alert> : (
        <>
          <p>Nguồn #{reference} · {snapshotSourceLabel(String(data.kind))}{data.workDate && " · " + date(String(data.workDate))}</p>
          {Object.entries(referenceLabels).map(([key, label]) => data[key] != null && <p key={key}>{label} #{data[key]}</p>)}
        </>
      ))}
    </>
  );
}
