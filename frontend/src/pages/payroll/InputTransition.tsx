import { type ReactNode, useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { post } from "../my-attendance/data";
import {
  inspectInputTransition, matchesInputReceipt,
  type InputAction, type InputLockReceipt, type SnapshotHistory, type SnapshotVersion,
} from "./inputTransitionModel";
import { labels, type Context } from "./model";
import { readinessChecklist, readinessReasons, type Ready } from "./readiness";

const issues: Record<string, string> = {
  VERSION_MISMATCH: "Trạng thái hoặc phiên bản không khớp. Tải lại kỳ để đối soát.",
  INVALID_MONTH: "Kỳ này chưa xác minh được phạm vi trọn tháng dương lịch.",
  HISTORY_UNKNOWN: "Lịch sử khóa đầu vào hoặc bản chụp niêm phong chưa được xác minh.",
  RUN_EXISTS: "Kỳ đã có lần tính đang chặn thay đổi đầu vào. Xem trạng thái trong Tính lương.",
};
const requiredReads = [
  { code: "payroll.view_input", name: "đầu vào nhân viên" },
  { code: "payroll.view_plan_assignment", name: "phân bổ kế hoạch lương" },
  { code: "payroll.view_compensation", name: "lương và phụ cấp" },
];
const statusLabel = (status: string) => labels[status] ?? status;

type Props = {
  ctx: Context;
  history: SnapshotHistory | undefined;
  historyState?: ReactNode;
  report?: Ready;
  openSources?: () => void;
  openCalculation: () => void;
  reload: () => void;
  done: (notice: string) => void;
};

export function InputTransition({
  ctx, history, historyState, report, openSources, openCalculation, reload, done,
}: Props) {
  const { can } = useAuth();
  const [open, show] = useState(false);
  const [invalidated, invalidate] = useState(false);
  const { period, path } = ctx;
  const opening = period.status === "OPEN";
  const locked = period.status === "INPUT_LOCKED";
  const canLock = opening && can("payroll.lock_input", organizationScope);
  const canUnlock = locked && can("payroll.unlock_input", organizationScope);
  const transition = history && inspectInputTransition(period, history);
  const checklist = report && readinessChecklist(period.id, report);
  const missingRights = canLock ? requiredReads.filter(({ code }) => !can(code)) : [];
  const writable = (canLock || canUnlock) && !!transition && transition.issue == null && transition.version != null
    && (!opening || (!!checklist?.readyToLock && !missingRights.length));
  const review = opening ? "Rà soát khóa đầu vào" : "Rà soát mở khóa đầu vào";
  const action: InputAction = opening ? "lock" : "unlock";
  const sectionStatus = !opening && !locked
    ? "Theo dõi kết quả kỳ trong Tính lương và quy trình phê duyệt hiện có."
    : opening
      ? "Để chuyển sang tính lương, cần kiểm tra nguồn và niêm phong bản chụp của kỳ."
      : transition?.canReviewCalculation
        ? "Kỳ đã giữ bản chụp niêm phong. Có thể chuyển sang kiểm tra tính lương."
        : history?.inputState?.currentSnapshotUsed && !history.inputState.blockingRun
          ? "Bản chụp đang dùng đã có lần tính. Cần mở và khóa lại đầu vào trước lần tính mới."
          : null;
  return (
    <section className="pr-periods" aria-label="Điều kiện chuyển bước kỳ lương">
      <h3>Khóa đầu vào và chuyển bước</h3>
      {historyState}
      {transition?.action && transition.issue && <Alert type="warning">{issues[transition.issue]}</Alert>}
      {sectionStatus && <Alert type="info">{sectionStatus}</Alert>}
      <div className="ws-tools">
        {(canLock || canUnlock) && <button type="button" className="button button-secondary" onClick={() => {
          if (canLock && openSources) { openSources(); return; }
          show(true);
        }}>{review}</button>}
        {locked && transition?.canReviewCalculation && can("payroll.run", organizationScope) && <button type="button"
          className="button button-primary" onClick={openCalculation}>Sang kiểm tra tính lương</button>}
      </div>
      {open && (canLock || canUnlock) && (
        <Command title={review + " · " + period.code} close={() => show(false)} done={done}
          containerClassName="pr-period-dialog" cancelLabel="Đóng"
          submitLabel={opening ? "Khóa đầu vào" : "Mở khóa đầu vào"}
          submitDisabled={!writable || invalidated} clearErrorOnEdit={!invalidated}
          hideReason={!writable && !invalidated}
          afterReason={invalidated && <div>
            <button type="button" className="text-button" onClick={() => { show(false); reload(); }}>Tải lại kỳ và nguồn</button>
          </div>}
          submit={async (_, __, reason) => {
            if (!history || !writable || transition?.version == null) throw Error("Chưa đủ điều kiện thực hiện.");
            const expectedVersion = transition.version;
            let receipt: InputLockReceipt;
            try {
              receipt = await post<InputLockReceipt>(path + "/input-" + action, { expectedVersion, reason });
            } catch (error) {
              if (error instanceof ApiRequestError && (error.status === 409 || error.status === 0 || error.status >= 500)) {
                invalidate(true);
              }
              throw error;
            }
            if (!matchesInputReceipt(history, action, expectedVersion, receipt)) {
              invalidate(true);
              throw Error("Phản hồi không khớp kỳ hoặc phiên bản. Tải lại để xác minh kết quả.");
            }
            return opening
              ? `Đã khóa đầu vào · Bản chụp #${receipt.snapshotId} · Phiên ${receipt.version}.`
              : `Đã mở khóa đầu vào. Bản chụp #${receipt.snapshotId} · Phiên ${receipt.version} được giữ trong lịch sử.`;
          }}>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Trạng thái kỳ</dt><dd>{statusLabel(period.status)}</dd></div>
            <div><dt>{opening ? "Phiên đối chiếu" : "Phiên đang dùng"}</dt>
              <dd>{transition?.version === 0 ? "Lần khóa đầu tiên" : transition?.latest
                ? `#${transition.latest.snapshotId} · Phiên ${transition.latest.version}` : "Chưa xác minh"}</dd></div>
            <div><dt>Mốc khóa lần đầu</dt><dd>{history?.firstLockedAt ? timestamp(history.firstLockedAt) : "—"}</dd></div>
          </dl>
          {opening ? <>
            <p className="pr-note">{transition?.latest
              ? "Phiên trước được giữ trong lịch sử. Máy chủ kiểm lại nguồn và sinh dấu nhận diện cho bản chụp mới khi khóa."
              : "Máy chủ kiểm lại nguồn và sinh dấu nhận diện khi niêm phong bản chụp đầu tiên."}</p>
            {transition?.latest && <Fingerprint snapshot={transition.latest} />}
            {report && checklist ? <ReviewChecks report={report} checklist={checklist} />
              : <Alert type="warning">Chưa có kết quả kiểm nguồn toàn kỳ để xác nhận.</Alert>}
            {missingRights.length > 0 && <Alert type="warning">
              Thiếu quyền đọc nguồn: {missingRights.map(({ name }) => name).join(", ")}.
            </Alert>}
            <Alert type="info">Thiếu hoặc chưa xác nhận dữ liệu bắt buộc sẽ chặn khóa. Thông tin ngân hàng được kiểm ở bước chi trả.</Alert>
          </> : <>
            {transition?.latest && <Fingerprint snapshot={transition.latest} />}
            <Alert type="info">Mở khóa trả kỳ về Đang mở để sửa nguồn. Bản chụp cũ và mốc khóa lần đầu được giữ.
              Sau khi sửa, kiểm lại nguồn và khóa để tạo phiên bản chụp mới.</Alert>
          </>}
          {!transition && <Alert type="warning">Chưa tải được thông tin phiên. Đóng hộp thoại để kiểm tra lại.</Alert>}
          {transition?.issue && <Alert type="warning">{issues[transition.issue]}</Alert>}
        </Command>
      )}
    </section>
  );
}

function Fingerprint({ snapshot }: { snapshot: SnapshotVersion }) {
  return <dl className="pr-period-facts pr-source-cards">
    <div><dt>Dấu nhận diện bản chụp</dt><dd>{snapshot.fingerprint ? <code>{snapshot.fingerprint}</code> : "Chưa xác minh"}</dd></div>
    <div><dt>Ngày nhân viên</dt><dd>{snapshot.dayCount ?? "—"}</dd></div>
    <div><dt>Tham chiếu</dt><dd>{snapshot.referenceCount ?? "—"}</dd></div>
  </dl>;
}

function ReviewChecks({ report, checklist }: { report: Ready; checklist: NonNullable<ReturnType<typeof readinessChecklist>> }) {
  const held = report.holds.filter((code) => code !== "WORK_CREDIT" || !report.workCreditComplete);
  return <>
    <ul className="pr-lock-checks" aria-label="Điều kiện nguồn trước khi khóa">
      <li>Công đã chốt: {report.coveredDays}/{report.requiredDays} ngày nhân viên.</li>
      <li>Hiệu lực lương và phụ cấp: {report.compensationCoveredDays}/{report.requiredDays} ngày nhân viên.</li>
      <li>Thuế, bảo hiểm và đầu vào đã xác nhận: {report.inputCoveredEmployees}/{report.inputRequiredEmployees} nhân viên.</li>
      <li>Quy đổi công: {report.workCreditComplete ? "Đã kiểm" : "Chưa đủ căn cứ"}.</li>
      <li>OT trả tiền và thưởng KPI: {report.overtimeComplete && report.kpiBonusComplete
        ? "Đã đối chiếu điều kiện nguồn" : "Còn nguồn cần xử lý"}.</li>
    </ul>
    {checklist.blockers.length > 0 && <Alert type="warning">{readinessReasons(checklist.blockers)}</Alert>}
    {held.length > 0 && <Alert type="warning">Tạm giữ: {readinessReasons(held)}</Alert>}
  </>;
}
