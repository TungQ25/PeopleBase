import { useId, useState } from "react";
import { Link } from "react-router-dom";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import type { Employee, PageResult } from "../../types";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { employeeLabel } from "./assignmentData";
import { annualUrl, days, type AnnualDecision, type AnnualSelection } from "./annualData";
import type { Props } from "./Policies";
import { monthlyUrl, reviewLabels, type CarryReview, type MonthlyReview, type ReviewDecision } from "./reconciliationData";

const options = ["POSTED", "BELOW_THRESHOLD", "ISSUE_EMPLOYMENT", "ISSUE_POLICY", "ISSUE_EVIDENCE"];
type Mode = "month" | "carry";

export function LeaveReconciliation({ revision, done, initial, approvals }: Props & {
  initial?: AnnualSelection;
  approvals?: string;
}) {
  const [mode, setMode] = useState<Mode>(initial ? "carry" : "month");
  const [person, choose] = useState(initial ? String(initial.id) : "");
  const [month, setMonth] = useState("");
  const [start, setStart] = useState(initial?.start ?? "");
  const [outcome, setOutcome] = useState("");
  const id = Number(person);
  const validPerson = Number.isSafeInteger(id) && id > 0;
  const monthly = useData<MonthlyReview>(mode === "month" && validPerson && month ? monthlyUrl(id, month) : null, revision);
  const carry = useData<CarryReview>(mode === "carry" && validPerson && start ? annualUrl({ id, start }) + "/carry-review" : null, revision);

  return (
    <section className="leave-reconciliation" aria-label="Đối soát phép năm">
      <nav className="page-tabs page-tabs-filled" aria-label="Nghiệp vụ đối soát">
        <button type="button" aria-current={mode === "month" ? "page" : undefined} onClick={() => setMode("month")}>Đối soát tháng</button>
        <button type="button" aria-current={mode === "carry" ? "page" : undefined} onClick={() => setMode("carry")}>Chuyển năm</button>
      </nav>
      <div className="leave-assignment-filters">
        {mode === "month" ? (
          <label>Tháng đối soát<DateTimeField key="month" kind="month" onValue={setMonth} defaultValue={month} /></label>
        ) : (
          <label>Ngày đầu kỳ nhận<DateTimeField key="carry" onValue={setStart} defaultValue={start} /></label>
        )}
        <ReviewEmployee value={person} choose={choose} initialId={initial?.id} />
        {mode === "month" && (
          <label>
            Kết quả đối soát
            <select aria-label="Kết quả đối soát" value={outcome} onChange={(event) => setOutcome(event.target.value)}>
              <option value="">Tất cả kết quả</option>
              {options.map((item) => <option key={item} value={item}>{reviewLabels[item]}</option>)}
            </select>
          </label>
        )}
      </div>
      {monthly.state}
      {carry.state}
      {monthly.data && <MonthlyPanel key={id + "/" + month} review={monthly.data} filter={outcome} done={done} />}
      {carry.data && <CarryPanel key={id + "/" + start} review={carry.data} done={done} approvals={approvals} />}
      {(!validPerson || !(mode === "month" ? month : start)) && (
        <EmptyState title="Chọn phạm vi đối soát"
          description={mode === "month" ? "Chọn nhân viên và tháng đã kết thúc." : "Chọn nhân viên và ngày đầu năm phép nhận chuyển."} />
      )}
    </section>
  );
}

function ReviewEmployee({ value, choose, initialId }: { value: string; choose: (id: string) => void; initialId?: number }) {
  const { can } = useAuth();
  const id = useId();
  const directory = can("employee.view");
  const [term, setTerm] = useState("");
  const [query, setQuery] = useState("");
  const [page, next] = useState(0);
  const people = useData<PageResult<Employee>>(directory ? "/api/employees?page=" + page + "&size=10&search=" + encodeURIComponent(query) : null);
  if (!directory) return (
    <label>ID nhân viên<input type="number" min="1" step="1" value={value} onChange={(event) => choose(event.target.value)} /></label>
  );
  return (
    <div className="reconciliation-employee">
      <label htmlFor={id}>
        Nhân viên
        <select id={id} value={value} onChange={(event) => choose(event.target.value)}>
          <option value="">Chọn nhân viên</option>
          {initialId && !people.data?.items.some((employee) => employee.id === initialId) &&
            <option value={initialId}>Nhân viên #{initialId}</option>}
          {people.data?.items.map((employee) => (
            <option key={employee.id} value={employee.id}>{employee.fullName} · {employee.employeeCode}</option>
          ))}
        </select>
      </label>
      <div className="reconciliation-search">
        <input aria-label="Tìm nhân viên" type="search" placeholder="Tên hoặc mã nhân viên" maxLength={150}
          value={term} onChange={(event) => setTerm(event.target.value)} onKeyDown={(event) => {
            if (event.key === "Enter") { setQuery(term.trim()); next(0); choose(""); }
          }} />
        <button type="button" className="button button-secondary" onClick={() => { setQuery(term.trim()); next(0); choose(""); }}>Tìm</button>
      </div>
      {people.state}
      {people.data && people.data.total > people.data.size && (
        <div className="reconciliation-search">
          <button type="button" className="text-button" disabled={page === 0} onClick={() => { next(page - 1); choose(""); }}>Nhân viên trang trước</button>
          <button type="button" className="text-button" disabled={(page + 1) * people.data.size >= people.data.total} onClick={() => { next(page + 1); choose(""); }}>Nhân viên trang sau</button>
        </div>
      )}
    </div>
  );
}

function MonthlyPanel({ review, filter, done }: { review: MonthlyReview; filter: string; done: Props["done"] }) {
  const [editing, edit] = useState(false);
  const [missing, markMissing] = useState(false);
  const latest = review.history[0];
  const scheduled = latest?.scheduledDays ?? null;
  const qualified = latest?.qualifyingDays ?? null;
  const rate = scheduled !== null && scheduled > 0 && qualified !== null
    ? new Intl.NumberFormat("vi-VN", { style: "percent", maximumFractionDigits: 2 }).format(qualified / scheduled)
    : "—";
  const { subject: scope, yearStart } = review;
  const recordOnly = review.state !== "READY" || missing;
  const previousPosting = review.history.find((item) => item.outcome === "POSTED");
  const policy = previousPosting?.policyCode
    ? previousPosting.policyCode + " · Phiên " + previousPosting.policyRevision
    : review.policy ? review.policy.code + " · Phiên " + review.policy.revisionNo : "Chưa xác minh";
  const reported = filter ? review.history.filter((item) => item.outcome === filter) : review.history;
  const employment = review.state === "ISSUE_EMPLOYMENT" || review.state === "OUTSIDE_EMPLOYMENT"
    ? reviewLabels[review.state] : review.actualJoinDate ? "Đã xác định ngày xét" : "Chưa đối chiếu";
  return (
    <>
      <section className="panel annual-section" aria-label="Tích lũy tháng">
        <h2>Tích lũy tháng {review.month.slice(5, 7)}/{review.month.slice(0, 4)} · {employeeLabel(scope.employee)}</h2>
        {review.state !== "READY" && review.state !== "POSTED" && <Alert type="info">{reviewLabels[review.state]}.</Alert>}
        <dl className="annual-meta">
          <Fact label="Ngày làm việc bình thường" value={scheduled === null ? "—" : days(scheduled)} />
          <Fact label="Ngày đủ điều kiện" value={qualified === null ? "—" : days(qualified)} />
          <Fact label="Tỷ lệ đã đối soát" value={rate} />
          <Fact label="Mức năm tại ngày xét" value={review.policy ? days(review.policy.annualDays) : "—"} />
          <Fact label="Mức tháng tại ngày xét" value={review.policy ? days(review.policy.monthlyDays) : "—"} />
          <Fact label="Kết quả gần nhất" value={latest ? reviewLabels[latest.outcome] : "Chưa ghi kết quả"} />
        </dl>
        <TableScroll label="Căn cứ đối soát tháng">
          <table>
            <thead><tr><th scope="col">Kiểm tra</th><th scope="col">Kết quả</th><th scope="col">Căn cứ</th></tr></thead>
            <tbody>
              <tr><td>Quan hệ lao động</td><td>{employment}</td>
                <td>{review.actualJoinDate ? "Gia nhập " + date(review.actualJoinDate) : "—"}
                  {review.lastWorkingDate && <small>Ngày làm việc cuối {date(review.lastWorkingDate)}</small>}</td></tr>
              <tr><td>Chính sách hiệu lực</td><td>{policy}</td>
                <td>{review.basisDate ? "Ngày xét " + date(review.basisDate) : "—"}</td></tr>
              <tr><td>Ngày được tính hưởng phép</td><td>{qualified === null ? "Chưa có số ngày đã xác minh" : days(qualified)}</td>
                <td>{latest?.evidenceAssetId ? "Chứng từ #" + latest.evidenceAssetId : qualified !== null ? "Có chứng từ đã xác minh" : "Cần căn cứ HR"}</td></tr>
              <tr><td>Ghi tích lũy trong tháng</td><td>{previousPosting ? "Đã ghi một lần" : "Chưa ghi bút toán"}</td>
                <td>{previousPosting?.entryNo ? "Giao dịch #" + previousPosting.entryNo : "—"}</td></tr>
            </tbody>
          </table>
        </TableScroll>
      </section>
      <div>
        <button type="button" className="button button-primary" disabled={!review.canRecord} onClick={() => { markMissing(false); edit(true); }}>
          {review.canRecord && review.state !== "READY" ? "Ghi nhận vấn đề" : "Đối soát tích lũy"}
        </button>
      </div>
      <DecisionHistory rows={reported} timezone={scope.timezone} filtered={Boolean(filter)} />
      {editing && yearStart && (
        <Command title="Đối soát tích lũy tháng" containerClassName="leave-policy-dialog" close={() => edit(false)} done={done}
          cancelLabel="Hủy" submitLabel={recordOnly ? "Ghi nhận vấn đề" : "Xác nhận đối soát"}
          submit={async (form, requestKey, reason) => {
            const scheduledDays = Number(field(form, "scheduled"));
            const qualifyingDays = Number(field(form, "eligible"));
            const evidenceAssetId = Number(field(form, "asset"));
            if (!recordOnly && (scheduledDays <= 0 || qualifyingDays < 0 || qualifyingDays > scheduledDays))
              throw new Error("Ngày đủ điều kiện phải từ 0 và không vượt số ngày làm việc bình thường.");
            if (!recordOnly && (!Number.isSafeInteger(evidenceAssetId) || evidenceAssetId < 1))
              throw new Error("Nhập ID chứng từ đã lưu hợp lệ.");
            const result = await post<AnnualDecision>(
              annualUrl({ id: scope.employee.id, start: yearStart }) + "/accruals",
              { requestKey, reason, month: review.month, ...(recordOnly ? {} : { scheduledDays, qualifyingDays, evidenceAssetId }) },
            );
            return receipt(result);
          }}>
          <p>{employeeLabel(scope.employee)} · Tháng {review.month.slice(5, 7)}/{review.month.slice(0, 4)}</p>
          {review.state !== "READY" ? <Alert type="warning">{reviewLabels[review.state]}.</Alert> : (
            <>
              <label className="reconciliation-checkbox"><input type="checkbox" checked={missing}
                onChange={(event) => markMissing(event.target.checked)} /> Ghi nhận thiếu minh chứng</label>
              {!missing && (
                <>
                  <label>Ngày làm việc bình thường của cả tháng<input name="scheduled" type="number" min="0.5" max="31" step="0.5" required /></label>
                  <label>Ngày đủ điều kiện<input name="eligible" type="number" min="0" max="31" step="0.5" required /></label>
                  <label>ID chứng từ đã lưu<input name="asset" type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" required /></label>
                  <Alert type="info">Nhập số ngày HR đã xác minh từ lịch làm việc và các khoảng được tính hưởng phép.</Alert>
                </>
              )}
            </>
          )}
        </Command>
      )}
    </>
  );
}

function CarryPanel({ review, done, approvals }: { review: CarryReview; done: Props["done"]; approvals?: string }) {
  const [editing, edit] = useState(false);
  const { terms, reserve, subject } = review;
  const recorded = review.state === "POSTED";
  const from = review.sourceStart ? date(review.sourceStart) + " – " + date(review.sourceEnd) : "—";
  return (
    <>
      <section className="panel annual-section" aria-label="Rà soát chuyển năm">
        <h2>Rà soát chuyển năm · {employeeLabel(subject.employee)}</h2>
        <dl className="annual-meta">
          <Fact label="Kỳ nguồn" value={from} />
          <Fact label="Kỳ nhận từ" value={date(review.targetStart)} />
          <Fact label="Trạng thái" value={reviewLabels[review.state]} />
          <Fact label="Khả dụng cuối kỳ nguồn" value={terms ? days(terms.sourceAvailable) : "—"} />
          <Fact label={recorded ? "Hạn mức đã chốt" : "Hạn mức theo ngày cuối kỳ"} value={terms ? days(terms.cap) : "—"} />
          <Fact label="Chính sách tại cuối kỳ" value={terms ? terms.policyCode + " · Phiên " + terms.revisionNo : "—"} />
        </dl>
        <div className="summary-grid carry-cards" role="group" aria-label="Số ngày chuyển năm">
          <div>{recorded ? "Đã chuyển lần đầu" : "Dự kiến chuyển lần đầu"}<strong>{terms ? days(terms.initialCarry) : "—"}</strong></div>
          <div>Vượt hạn mức<strong>{terms ? days(terms.sourceAvailable - terms.initialCarry) : "—"}</strong></div>
          <div>Còn giữ chỗ từ kỳ nguồn<strong>{reserve ? days(reserve.pending) : "—"}</strong></div>
        </div>
        {reserve && (
          <TableScroll label="Kết quả xử lý giữ chỗ của kỳ nguồn">
            <table>
              <thead><tr><th scope="col">Trạng thái phần giữ chỗ</th><th scope="col">Số ngày</th><th scope="col">Xử lý</th></tr></thead>
              <tbody>
                <tr><td>Đang chờ</td><td>{days(reserve.pending)}</td><td>Giữ riêng khỏi khả dụng của kỳ nhận.</td></tr>
                <tr><td>Đã duyệt</td><td>{days(reserve.consumed)}</td><td>Tiêu thụ phần giữ chỗ gốc.</td></tr>
                <tr><td>Đã giải phóng</td><td>{days(reserve.released)}</td>
                  <td>{recorded ? "Đã bổ sung " + days(reserve.releasedToTarget) + " theo hạn mức đã chốt." : "Bổ sung theo hạn mức khi giải phóng sau chốt."}</td></tr>
                {recorded && reserve.correctedToTarget > 0 && <tr><td>Hiệu chỉnh liên kỳ</td><td>{days(reserve.correctedToTarget)}</td><td>Đã bổ sung qua giao dịch hiệu chỉnh.</td></tr>}
              </tbody>
            </table>
          </TableScroll>
        )}
        {recorded && terms && reserve && (
          <p>Tổng đã chuyển từ kỳ nguồn {days(terms.initialCarry + reserve.releasedToTarget + reserve.correctedToTarget)}.</p>
        )}
      </section>
      <div className="leave-assignment-toolbar">
        <button type="button" className="button button-primary" disabled={!review.canRecord} onClick={() => edit(true)}>
          {review.state === "ISSUE_POLICY" ? "Ghi nhận thiếu chính sách" : "Xác nhận chuyển năm"}
        </button>
        {approvals && reserve && reserve.pending > 0 && <Link className="button button-secondary" to={approvals}>Xử lý qua duyệt nghỉ phép</Link>}
      </div>
      <DecisionHistory rows={review.history} timezone={subject.timezone} />
      {editing && (
        <Command title="Xác nhận chuyển năm phép" containerClassName="leave-policy-dialog" close={() => edit(false)} done={done}
          cancelLabel="Hủy" submitLabel={terms ? "Chốt chuyển năm" : "Ghi nhận vấn đề"}
          submit={async (_, requestKey, reason) => receipt(await post<AnnualDecision>(
            annualUrl({ id: subject.employee.id, start: review.targetStart }) + "/carry-forward", { requestKey, reason },
          ))}>
          <p>Kỳ nguồn {from} · Kỳ nhận từ {date(review.targetStart)}.</p>
          <Alert type={terms ? "info" : "warning"}>
            {terms ? "Dự kiến chuyển " + days(terms.initialCarry) + ". Khi xác nhận, hệ thống kiểm lại số dư, giữ chỗ và hạn mức trước khi chốt kỳ nguồn."
              : "Chưa có căn cứ chính sách. Hệ thống lưu vấn đề nếu vẫn thiếu căn cứ khi xác nhận."}
          </Alert>
        </Command>
      )}
    </>
  );
}

function Fact({ label, value }: { label: string; value: string }) {
  return <div><dt>{label}</dt><dd>{value}</dd></div>;
}

function DecisionHistory({ rows, timezone, filtered }: { rows: ReviewDecision[]; timezone: string; filtered?: boolean }) {
  return (
    <section className="panel annual-section" aria-label="Lịch sử kiểm toán đối soát">
      <h2>Lịch sử kiểm toán</h2>
      {rows.length ? (
        <ul className="leave-assignment-events">
          {rows.map((item, index) => (
            <li key={item.recordedAt + "/" + index}>
              <strong>{reviewLabels[item.outcome] ?? item.outcome}{item.entryNo !== null ? " · Giao dịch #" + item.entryNo : ""}</strong>
              <small>{timestamp(item.recordedAt, timezone)} · Tài khoản #{item.actorId} · Ngày xét {date(item.basisDate)}</small>
              {item.policyCode && <small>{item.policyCode} · Phiên {item.policyRevision}</small>}
              <span>{item.reason} · Khả dụng {days(item.availableBefore)} → {days(item.availableAfter)}</span>
            </li>
          ))}
        </ul>
      ) : <p>{filtered ? "Không có kết quả phù hợp bộ lọc." : "Chưa có quyết định đối soát đã ghi."}</p>}
    </section>
  );
}

function receipt(result: AnnualDecision) {
  if (result.outcome === "POSTED") return "Đã ghi kết quả" +
    (result.entryNo !== null ? " · Giao dịch #" + result.entryNo : "") + " · Khả dụng " + days(result.available) + ".";
  return "Đã lưu kết luận: " + (reviewLabels[result.outcome] ?? result.outcome) + ".";
}
