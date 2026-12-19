import { useRef, useState, type FormEvent } from "react";
import { Alert, Modal } from "../../components/Common";
import { ApiRequestError } from "../../api/client";
import { timestamp } from "../../utils/localDateTime";
import { date, label } from "../my-attendance/format";
import { message, post, useData } from "../my-attendance/data";
import { employeePath } from "./attendanceDayData";
import { resolutions, reviewAllowed, type Resolution } from "./rules";
import { issueNames, resolutionText, reviewPath, type ReviewContext } from "./exceptionData";

export function IssueReview({employee, name, id, day, accept, close, saved}: {
  employee: number; name: string; id: number; day: string; accept?: boolean; close: () => void; saved: (text: string) => void;
}) {
  const [attempt, refresh] = useState(0);
  const context = useData<ReviewContext>(reviewPath(employee,id,day),attempt);
  const [choice, choose] = useState<Resolution>();
  const [reason, note] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, fail] = useState("");
  const [refreshRequired, requireRefresh] = useState(false);
  const lock = useRef(false);
  const data = context.data;
  const history = data?.history;
  const issue = history?.issue;
  const incomplete = accept || issue?.code === "INCOMPLETE";
  const action = incomplete ? "ACCEPT_AS_INCOMPLETE" : choice;
  const enabled = !!action && reviewAllowed(data?.options,action) && !refreshRequired;
  const title = incomplete ? resolutions.ACCEPT_AS_INCOMPLETE : "Xử lý ngoại lệ chấm công";

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (lock.current || !enabled || !action) return;
    if (!reason.trim()) {fail("Cần nhập lý do xử lý.");return;}
    lock.current=true;
    setBusy(true);
    fail("");
    try {
      const result = await post<{issueId:number;resolution:Resolution}>(employeePath(employee) + "/exceptions/" + id + "/review",
        {resolution:action,reason:reason.trim()});
      saved(`Đã xử lý ngoại lệ #${result.issueId} · ${resolutions[result.resolution]}.`);
    } catch (error) {
      requireRefresh(error instanceof ApiRequestError && (error.status === 409 || error.status === 0 || error.status >= 500));
      fail(message(error));
    } finally {
      lock.current=false;
      setBusy(false);
    }
  }

  return <Modal title={title} containerClassName="am-manual-dialog" onClose={() => {if (!lock.current) close();}}>
    <div className="am-manual-body">
      {context.state}
      {data && history && issue && (
        <>
          {incomplete && issue.state === "OPEN" && <Alert type="warning">
            Chỉ chấp nhận trong kỳ đang rà soát khi lượt thiếu không thể phục hồi. Mức đủ lượt vẫn là thiếu lượt.
          </Alert>}
          <dl className="am-evidence-facts">
            <div><dt>Ngoại lệ</dt><dd>{issueNames[issue.code] ?? issue.code} · #{issue.issueId}</dd></div>
            <div><dt>Nhân viên</dt><dd>{name} · {date(issue.workDate)}</dd></div>
            <div><dt>Trạng thái</dt><dd>{issue.state === "RESOLVED" ? "Đã xử lý" : issue.blocking ? "Đang chặn chốt" : "Đang mở"}</dd></div>
            {(data.periodId || history.periodId) && <div><dt>Kỳ công</dt><dd>#{data.periodId ?? history.periodId}
              {data.periodState && " · " + label(data.periodState)}</dd></div>}
            {incomplete && <div><dt>Mức đủ lượt</dt><dd>Thiếu lượt</dd></div>}
            <div><dt>Ghi nhận lúc</dt><dd>{timestamp(issue.createdAt,data.timezone)} · Tài khoản #{history.createdById}</dd></div>
          </dl>
          {issue.resolution && <dl className="am-evidence-facts">
            <div><dt>Hướng xử lý</dt><dd>{resolutionText(issue.resolution)}</dd></div>
            <div><dt>Lý do</dt><dd>{history.resolutionReason ?? "—"}</dd></div>
            <div><dt>Đã xử lý bởi</dt><dd>{history.resolvedById ? "Tài khoản #" + history.resolvedById : "—"}
              {issue.resolvedAt && " · " + timestamp(issue.resolvedAt,data.timezone)}</dd></div>
          </dl>}
          {(issue.runId || issue.logId || issue.shiftId || history.missingRequestId || history.leaveRequestId || history.overtimeMatchId) &&
            <dl className="am-evidence-facts">
              {issue.runId && <div><dt>Phiên tính nguồn</dt><dd>#{issue.runId} · {issue.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"}</dd></div>}
              {issue.logId && <div><dt>Lượt liên quan</dt><dd>#{issue.logId}</dd></div>}
              {issue.shiftId && <div><dt>Ca đã lưu</dt><dd>#{issue.shiftId}</dd></div>}
              {history.missingRequestId && <div><dt>Đơn bổ sung</dt><dd>#{history.missingRequestId}</dd></div>}
              {history.leaveRequestId && <div><dt>Đơn nghỉ</dt><dd>#{history.leaveRequestId}</dd></div>}
              {history.overtimeMatchId && <div><dt>Đối chiếu tăng ca</dt><dd>#{history.overtimeMatchId}</dd></div>}
            </dl>}
          {issue.state === "OPEN" && data.options.length === 0 && <p>
            {issue.code === "PENDING_MISSING_ATTENDANCE" ? "Xem đơn liên quan trong tab Đơn bổ sung."
              : "Ngoại lệ hiện chỉ có thể xem. Kiểm tra quyền hoặc xử lý tại nguồn liên quan."}
          </p>}
          {!incomplete && data.options.length > 0 && <label>Hướng xử lý
            <select value={choice ?? ""} disabled={busy || refreshRequired} onChange={event => {choose(event.target.value as Resolution || undefined); fail("");}}>
              <option value="">Chọn hướng xử lý</option>
              {data.options.map(option => <option key={option.action} value={option.action} disabled={!option.allowed}>{resolutions[option.action]}</option>)}
            </select>
          </label>}
          {data.options.filter(option => !option.allowed).map(option => (
            <p key={option.action}>{!incomplete && resolutions[option.action] + " · "}{option.blocker}</p>
          ))}
          {action === "ATTENDANCE_CORRECTION" && <Alert type="warning">Máy chủ kiểm bằng chứng nguồn và tính lại các ngày liên quan. Lượt gốc được giữ trong lịch sử.</Alert>}
          {action === "MATCHED_TO_OVERTIME" && data.verifiedOvertimeMatchId && <Alert type="info">
            Đối chiếu tăng ca đã xác minh #{data.verifiedOvertimeMatchId}. Việc xác nhận tăng ca thực tế được thực hiện trong nghiệp vụ tăng ca.
          </Alert>}
        </>
      )}
      <form onSubmit={submit}>
        {issue?.state === "OPEN" && enabled && <label>Lý do
          <textarea value={reason} required maxLength={2000} rows={2} disabled={busy}
            placeholder={incomplete ? "Ghi rõ vì sao lượt thiếu không thể phục hồi" : "Ghi căn cứ xử lý đã xác minh"}
            onChange={event => {note(event.target.value);fail("");}} />
        </label>}
        {error && <Alert>{error}{refreshRequired && <> <button type="button" className="text-button"
          onClick={() => {refresh(value => value+1);requireRefresh(false);fail("");}}>Tải lại ngoại lệ</button></>}</Alert>}
        <footer className="am-navigation">
          <button data-cancel type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
          {enabled && <button className="button button-primary" disabled={busy}>
            {busy ? "Đang xử lý…" : incomplete ? "Chấp nhận thiếu lượt" : "Xác nhận xử lý"}
          </button>}
        </footer>
      </form>
    </div>
  </Modal>;
}
