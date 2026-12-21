import { useId, useRef, useState } from "react";
import { Alert, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { businessClockInstant, timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { message, post, useData } from "../my-attendance/data";
import { date, label as attendanceLabel } from "../my-attendance/format";
import { OvertimeStatus } from "./PersonalRequestContent";
import { confirmationLabels, overtimeDuration, timeSeconds } from "./model";
import { beneficiary, intervalText, sourceText, type ActualLine, type ActualTarget, type Interval, type QueueRow } from "./actualModel";
type Version = { version: number; outcome: string; approved: Interval; calculated: Interval | null; calculatedSeconds: number | null;
  confirmed: Interval | null; seconds: number; calculationId: number | null; adjustmentEvidence: boolean;
  actorId: number; at: string; reason: string; reopenedBy: number | null; reopenedAt: string | null; reopenReason: string | null };
type Actual = { row: QueueRow; checkedAt: string; periodState: string | null; downstreamBlocked: boolean;
  compensatoryCredit: boolean; canCalculate: boolean; canConfirm: boolean; canUnconfirm: boolean; versions: Version[] };

const exceptions: Record<string,string> = {
  MISSING_OR_OUTSIDE:"Thiếu cặp chấm công hợp lệ hoặc cặp nằm ngoài khung đã duyệt.",
  AMBIGUOUS:"Có nhiều cách ghép lượt chấm công. Cần đối soát nguồn.",
  PARTIAL_COVERAGE:"Cặp chấm công có phần nằm ngoài khung đã duyệt.",
};

export function ActualReview({ target, back, changed }: { target: ActualTarget; back: () => void; changed: () => void }) {
  const path = `/api/overtime/employees/${target.employeeId}/requests/${target.requestId}/details/${target.detailId}`;
  const [revision, refresh] = useState(0);
  const [mode, open] = useState<"confirm" | "unconfirm">();
  const [notice, notify] = useState<{ text: string; warning?: boolean }>();
  const [error, fail] = useState("");
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const { data, state } = useData<Actual>(path + "/actual",revision);
  const line = data?.row.line;
  const current = data?.versions.find((version) => version.version === line?.currentVersion);
  const done = (text: string,warning = false) => {
    open(undefined);
    notify({ text,warning });
    fail("");
    refresh((value) => value+1);
    changed();
  };
  const calculate = async () => {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    fail("");
    try {
      const result = await post<{ exceptionCode: string | null }>(path + "/calculate",{});
      done(result.exceptionCode ? exceptions[result.exceptionCode] ?? "Đã ghi ngoại lệ tính giờ." :
        "Đã tính giờ từ nguồn chấm công hiện hành.",!!result.exceptionCode);
    } catch (cause) {
      fail(message(cause));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  };
  return (
    <section className="management-ot-detail" aria-label="Lịch sử phiên xác nhận">
      <div className="ws-tools"><button type="button" className="button button-secondary" onClick={back}>Về hàng đợi xác nhận</button></div>
      {notice && <Alert type={notice.warning ? "warning" : "success"}>{notice.text}</Alert>}
      {error && <Alert>{error} <button type="button" className="text-button" onClick={() => refresh((value) => value+1)}>Tải lại nguồn</button></Alert>}
      {state}
      {data && line && <>
        <dl className="panel management-ot-order personal-ot-facts actual-ot-overview">
          <div><dt>Mã đơn</dt><dd><strong>{line.requestCode}</strong></dd></div>
          <div><dt>Ngày làm thêm</dt><dd>{date(line.workDate)} · Khoảng {line.detailNo}</dd></div>
          <div><dt>Nhân viên</dt><dd>{beneficiary(data.row)}</dd></div>
          <div><dt>Phiên hiện hành</dt><dd>{current ? "Phiên " + current.version : "Chưa có"}</dd></div>
          <div><dt>Trạng thái khoảng</dt><dd><OvertimeStatus value={line.status} label={confirmationLabels[line.status]} /></dd></div>
          <div><dt>Hạn xác nhận</dt><dd>{timestamp(line.deadline,line.timezone)}</dd></div>
        </dl>
        <section className="panel ws-panel management-ot-list">
          <h2>Kết quả tính hiện tại</h2>
          <ActualFacts line={line} />
          {line.calculation?.exceptionCode &&
            <Alert type="warning">{exceptions[line.calculation.exceptionCode] ?? line.calculation.exceptionCode}</Alert>}
          {line.calculation?.stale && <Alert type="warning">Nguồn chấm công đã đổi. Cần tính lại trước khi xác nhận.</Alert>}
          {!line.calculation && !data.canCalculate && new Date(data.checkedAt) >= new Date(line.approved.end) &&
            <p>Chưa có kết quả tính tăng ca. Cần nguồn chấm công hiện hành và quyền tính giờ.</p>}
          {new Date(data.checkedAt) < new Date(line.approved.end) && <p>Khoảng đã duyệt chưa kết thúc.</p>}
          {data.periodState === "FINALIZED" && <Alert type="warning">Kỳ công đã chốt. Cần mở lại kỳ công để thay đổi xác nhận.</Alert>}
          {data.downstreamBlocked && <Alert type="warning">Nguồn đã có liên kết hoặc bút toán cần đối soát trước khi rút xác nhận.</Alert>}
          <div className="ws-tools">
            {data.canCalculate && <button type="button" className="button button-secondary" disabled={busy} onClick={calculate}>
              {busy ? "Đang tính…" : "Tính thực tế"}</button>}
            {data.canConfirm && <button type="button" className="button button-primary" disabled={busy} onClick={() => open("confirm")}>
              Xác nhận thực tế</button>}
            {data.canUnconfirm && <button type="button" className="button button-secondary" onClick={() => open("unconfirm")}>
              Rút xác nhận</button>}
          </div>
        </section>
        <VersionHistory versions={data.versions} line={line} />
        {mode === "confirm" && data.canConfirm && line.calculation &&
          <ConfirmDialog line={line} path={path} close={() => open(undefined)} done={done} />}
        {mode === "unconfirm" && data.canUnconfirm && current && line.calculation && <Command title="Rút xác nhận"
          containerClassName="management-ot-dialog" close={() => open(undefined)} cancelLabel="Quay lại" submitLabel="Rút xác nhận" done={done}
          submit={async (_,requestKey,reason) => {
            await post(path + "/confirmations",{ operation:"UNCONFIRM",requestKey,reason,expectedVersion:line.lastVersion,
              calculationId:line.calculation!.id });
            return "Đã rút phiên " + current.version + ". Khoảng tăng ca trở lại chờ xác nhận.";
          }}>
          <dl className="personal-ot-facts management-ot-review">
            <div><dt>Đơn và ngày làm thêm</dt><dd>{line.requestCode} · {date(line.workDate)}</dd></div>
            <div><dt>Phiên hiện hành</dt><dd>Phiên {current.version} · {overtimeDuration(current.seconds)}</dd></div>
            <div><dt>Kỳ công</dt><dd>{attendanceLabel(data.periodState)}</dd></div>
            <div><dt>Nguồn hưởng</dt><dd>{data.compensatoryCredit ? "Có nguồn nghỉ bù cần đối soát theo phiên mới" : "Đủ điều kiện mở lại theo nguồn V57"}</dd></div>
          </dl>
          <p>Phiên cũ và khung đã duyệt được giữ trong lịch sử. Lần xác nhận tiếp theo sẽ tạo phiên mới.</p>
        </Command>}
      </>}
    </section>
  );
}

function ActualFacts({ line }: { line: ActualLine }) {
  return <dl className="personal-ot-facts management-ot-review">
    <div><dt>Khung đã duyệt</dt><dd>{intervalText(line.approved,line.timezone)}</dd></div>
    <div><dt>Căn cứ chấm công</dt><dd>{sourceText(line)}</dd></div>
    <div><dt>Thực tế tính được</dt><dd>{overtimeDuration(line.calculation?.seconds)}
      {line.calculation?.interval && <> · {intervalText(line.calculation.interval,line.timezone)}</>}</dd></div>
    <div><dt>Ngoài khung đã duyệt</dt><dd>{overtimeDuration(line.calculation?.outsideSeconds)}</dd></div>
  </dl>;
}

function ConfirmDialog({ line, path, close, done }: {
  line: ActualLine; path: string; close: () => void; done: (text: string,warning?: boolean) => void;
}) {
  const calculated = line.calculation!;
  const [mode, change] = useState(calculated.interval ? "calculated" : "");
  const startId = useId();
  const endId = useId();
  const [start, setStart] = useState("");
  const [end, setEnd] = useState("");
  const difference = timeSeconds(end)-timeSeconds(start);
  const limitIssue = useRef(false);
  return (
    <Command title="Xác nhận thực tế" containerClassName="management-ot-dialog" close={close}
      cancelLabel="Quay lại" submitLabel="Lưu xác nhận" done={(text) => done(text,limitIssue.current)}
      submit={async (form,requestKey,reason) => {
        const asset = field(form,"asset");
        const evidenceAssetId = asset ? Number(asset) : undefined;
        if (mode !== "calculated" && (!Number.isSafeInteger(evidenceAssetId) || !evidenceAssetId || evidenceAssetId<1))
          throw Error("Nhập mã minh chứng đã lưu của người thực hiện.");
        if (mode === "manual" && (!start || !end || start < "06:00" || end > "22:00" || start >= end))
          throw Error("Nhập giờ bắt đầu và kết thúc tăng dần trong khoảng 06:00–22:00 của ngày làm thêm.");
        const interval = mode === "manual" ? { start:businessClockInstant(line.workDate,start,line.timezone),
          end:businessClockInstant(line.workDate,end,line.timezone) } : undefined;
        const result = await post<{ version: number; limitIssueId: number | null }>(path + "/confirmations",{
          operation:mode === "none" ? "CONFIRM_NO_OVERTIME" : "CONFIRM", requestKey, reason,
          expectedVersion:line.lastVersion,calculationId:calculated.id,...interval,evidenceAssetId,
        });
        limitIssue.current = result.limitIssueId!=null;
        return `Đã lưu phiên xác nhận ${result.version}.` +
          (result.limitIssueId!=null ? ` Cần rà soát ngoại lệ vượt hạn mức #${result.limitIssueId}.` : "");
      }}>
      <p><strong>{line.requestCode}</strong> · {date(line.workDate)} · Khoảng {line.detailNo}</p>
      <ActualFacts line={line} />
      <label>Kết quả xác nhận<select name="mode" required value={mode} onChange={(event) => change(event.target.value)}>
        <option value="" disabled>Chọn kết quả</option>
        <option value="calculated" disabled={!calculated.interval}>Dùng kết quả tính</option>
        <option value="manual">Điều chỉnh giờ thực tế</option>
        <option value="none">Xác nhận không phát sinh tăng ca</option>
      </select></label>
      {mode === "manual" && <div className="actual-ot-fields">
        <div><label htmlFor={startId}>Bắt đầu thực tế</label><DateTimeField id={startId} kind="time" name="start" required onValue={setStart} /></div>
        <div><label htmlFor={endId}>Kết thúc thực tế</label><DateTimeField id={endId} kind="time" name="end" required onValue={setEnd} /></div>
        <p>Thời lượng điều chỉnh · {overtimeDuration(difference > 0 ? difference : null)}</p>
      </div>}
      {(mode === "manual" || mode === "none") && <label>Mã minh chứng đã lưu
        <input name="asset" type="number" min={1} max={Number.MAX_SAFE_INTEGER} step={1} required />
      </label>}
      {mode === "none" && <Alert type="warning">Chỉ xác nhận 0 giờ sau khi đã đối soát việc không phát sinh tăng ca.</Alert>}
      <p>Khoảng giờ đã duyệt được giữ trong lịch sử. Quyền lợi được xử lý ở bước riêng.</p>
    </Command>
  );
}

function VersionHistory({ line, versions }: { line: ActualLine; versions: Version[] }) {
  if (!versions.length) return <p>Chưa có phiên xác nhận.</p>;
  return <>
    <section className="panel ws-panel management-ot-list">
      <h2>Lịch sử phiên bản</h2>
      <TableScroll label="Các phiên xác nhận">
        <table>
          <thead><tr>{["Phiên","Khung đã duyệt","Đã tính","Đã xác nhận","Kết quả và căn cứ"].map((text) => <th scope="col" key={text}>{text}</th>)}</tr></thead>
          <tbody>{versions.map((version) => <tr key={version.version}>
            <td><strong>Phiên {version.version}</strong><small>{line.currentVersion === version.version ? "Hiện hành" :
              version.reopenedAt ? "Đã rút" : "Phiên trước"}</small></td>
            <td>{intervalText(version.approved,line.timezone)}</td>
            <td>{overtimeDuration(version.calculatedSeconds)}<small>{intervalText(version.calculated,line.timezone)}</small></td>
            <td>{overtimeDuration(version.seconds)}<small>{intervalText(version.confirmed,line.timezone)}</small></td>
            <td><OvertimeStatus value={version.outcome} label={confirmationLabels[version.outcome]} />
              {version.calculationId != null && <small>Lần tính #{version.calculationId}</small>}
              {version.adjustmentEvidence && <small>Có minh chứng đã lưu</small>}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
    </section>
    <section className="panel ws-panel">
      <h2>Lịch sử kiểm toán</h2>
      <ul className="actual-ot-audit">{versions.map((version) => <li key={version.version}>
        <p><strong>Xác nhận phiên {version.version}</strong> · {timestamp(version.at,line.timezone)} · Tài khoản #{version.actorId}</p>
        <p>{version.reason}</p>
        {version.reopenedAt && <><p><strong>Rút xác nhận</strong> · {timestamp(version.reopenedAt,line.timezone)} · Tài khoản #{version.reopenedBy}</p>
          <p>{version.reopenReason}</p></>}
      </li>)}</ul>
    </section>
  </>;
}
