import { useRef, useState, type FormEvent } from "react";
import { Alert, Modal, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { ApiRequestError } from "../../api/client";
import { timestamp } from "../../utils/localDateTime";
import { date, eventTime, label, time } from "../my-attendance/format";
import { message, post, useData } from "../my-attendance/data";
import type { Employee } from "./dailyAttendanceData";
import { employeePath, eventInstant, managementDayPath, periodText, type Log, type ManagementDay, type Page, type WorkSelection } from "./attendanceDayData";

type Operation = "create" | "edit" | "void";
const titles = {create:"Nhập chấm công thủ công", edit:"Sửa lượt chấm công thủ công", void:"Hủy lượt chấm công thủ công"};
const submitText = {create:"Lưu lượt chấm công", edit:"Lưu hiệu chỉnh", void:"Hủy lượt thủ công"};
type Calculation = {status: string; pendingCode: string | null; current: boolean};
type Receipt = {id: number; logId?: number; calculation?: Calculation; calculations?: {workDate: string; calculation: Calculation}[]};

export function ManualLogDialog({selection, initialDate, businessDate, log, mode, close, saved, refresh}: {
  selection?: WorkSelection; initialDate?: string; businessDate: string; log?: Log; mode: Operation;
  close: () => void; saved: (text: string) => void; refresh: () => void;
}) {
  const [day, setDay] = useState(log?.effective.workDate ?? selection?.day ?? initialDate ?? businessDate);
  const [employee, choose] = useState<Employee | undefined>(selection?.employee);
  const [eventType, setEventType] = useState("CHECK_IN");
  const [busy, setBusy] = useState(false);
  const [error, fail] = useState("");
  const [unconfirmed, waitForReceipt] = useState(false);
  const [conflict, markConflict] = useState(false);
  const lock = useRef(false);
  const pending = useRef<{payload:string; key:string}>(undefined);
  const originalDate = log?.effective.workDate;
  const context = useData<ManagementDay>(employee && day ? managementDayPath(employee.id,day) : null);
  const previous = useData<ManagementDay>(employee && originalDate && originalDate !== day ? managementDayPath(employee.id,originalDate) : null);
  const data = context.data;
  const permitted = data && (mode === "create" ? data.canCreate : mode === "void" ? data.canVoid
    : data.canEdit && (!previous.state && (!originalDate || originalDate === day || previous.data?.canEdit)));
  const slot = data?.shifts.find(s => s.slot === selection?.slot);
  const shiftText = (slot ? [slot] : data?.shifts ?? []).map(s => label(s.slot) + (s.start && s.end ? ` · ${time(s.start)}–${time(s.end)}` : "")).join(" / ");
  const suffix = log ? "/" + log.logId + (mode === "void" ? "/void" : "/revisions") : "";
  const savedClock = log ? eventTime(log.effective.eventAt,log.effective.timezone) : "";
  const evidenceRequired = !!(data?.evidenceRequired || previous.data?.evidenceRequired);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (lock.current || !employee || !data || !permitted || conflict) return;
    const form = new FormData(event.currentTarget);
    const reason = String(form.get("reason")).trim();
    const clock = String(form.get("clock") ?? "");
    const asset = String(form.get("evidence") ?? "");
    if (!reason) {fail("Cần nhập lý do.");return;}
    const evidenceAssetId = asset ? Number(asset) : undefined;
    if (asset && (!Number.isSafeInteger(evidenceAssetId) || Number(evidenceAssetId) < 1)) {
      fail("Mã minh chứng phải là số nguyên dương.");return;
    }
    let eventAt: string | undefined;
    if (mode !== "void") {
      try {
        eventAt = log && originalDate === day && clock === savedClock ? log.effective.eventAt : eventInstant(day,clock,data.timezone);
      } catch (error) {fail(message(error));return;}
    }
    const body = {
      workDate: day, reason, evidenceAssetId, eventAt,
      ...(log ? {expectedRevisionNo:log.effective.revisionNo, ...(mode === "edit" ? {expectedWorkDate:originalDate} : {})}
        : {eventType}),
    };
    const signature = JSON.stringify(body);
    if (!pending.current || pending.current.payload !== signature) pending.current = {payload:signature,key:crypto.randomUUID()};
    lock.current = true;
    setBusy(true);
    fail("");
    try {
      const receipt = await post<Receipt>(employeePath(employee.id) + "/manual-logs" + suffix,
        {...body,idempotencyKey:pending.current.key});
      const outcomes = receipt.calculations ?? (receipt.calculation ? [{workDate:day,calculation:receipt.calculation}] : []);
      const results = outcomes.map(({workDate,calculation}) => `${date(workDate)} · ${calculation.current
        ? "Đã tính công" : calculation.pendingCode ? label(calculation.pendingCode) : "Chờ kết quả hiện hành"}`);
      saved(`${mode === "void" ? "Đã hủy" : mode === "edit" ? "Đã hiệu chỉnh" : "Đã lưu"} lượt #${receipt.logId ?? receipt.id}.${results.length ? " " + results.join(" / ") : ""}`);
    } catch (error) {
      waitForReceipt(error instanceof ApiRequestError && (error.status === 0 || error.status >= 500));
      markConflict(error instanceof ApiRequestError && error.status === 409);
      fail(message(error));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  return (
    <Modal title={titles[mode]} containerClassName="am-manual-dialog" onClose={() => {if (!lock.current) close();}}>
      <div className="am-manual-body">
        {mode === "void" && <Alert type="warning">Lượt đã hủy được giữ trong lịch sử và bị loại khỏi tính công. Kết quả ca có thể trở thành thiếu lượt.</Alert>}
        {!selection && <ManualTargets day={day} employee={employee} choose={choose} disabled={busy || unconfirmed} />}
        {context.state}
        {previous.state}
        <form onSubmit={submit}>
          <fieldset disabled={busy} onChange={() => {if (!unconfirmed && !conflict) fail("");}}>
            {selection && <label>Nhân viên<input readOnly value={`${selection.employee.name} · ${selection.employee.code}`} /></label>}
            <div className="am-manual-facts">
              <label>Ngày công<DateTimeField defaultValue={day} required readOnly={mode === "void" || unconfirmed || conflict}
                onValue={value => {setDay(value);fail("");}} /></label>
              <dl><dt>Ca theo lịch</dt><dd>{data ? shiftText || "Chưa có ca theo lịch" : "—"}</dd></dl>
              <dl><dt>Kỳ công</dt><dd>{data ? periodText(data) : "—"}</dd></dl>
            </div>
            <div className="am-manual-facts">
              {log ? <dl><dt>Sự kiện</dt><dd>{label(log.eventType)} · #{log.logId}</dd></dl>
                : <label>Loại lượt<select value={eventType} disabled={unconfirmed || conflict} onChange={e => setEventType(e.target.value)}>
                  <option value="CHECK_IN">Giờ vào</option><option value="CHECK_OUT">Giờ ra</option>
                </select></label>}
              {mode !== "void" && <label>{mode === "edit" ? "Giờ mới" : "Giờ chấm công"}
                <DateTimeField kind="time" name="clock" required defaultValue={savedClock} readOnly={unconfirmed || conflict} />
              </label>}
              <dl><dt>Nguồn</dt><dd>{label("MANUAL")}</dd></dl>
            </div>
            {log && <p>Giờ hiệu lực trước thao tác {timestamp(log.effective.eventAt,log.effective.timezone)} · Phiên {log.effective.revisionNo}.</p>}
            {data && mode !== "void" && <p>Múi giờ nghiệp vụ {data.timezone}.</p>}
            <label>Lý do<textarea name="reason" rows={2} required maxLength={2000} readOnly={unconfirmed || conflict} /></label>
            <label>Mã minh chứng đã lưu {evidenceRequired ? "(bắt buộc)" : "(nếu có)"}
              <input type="number" name="evidence" min="1" max={Number.MAX_SAFE_INTEGER}
                required={evidenceRequired} readOnly={unconfirmed || conflict} defaultValue={mode === "edit" ? log?.effective.evidenceAssetId ?? "" : ""} />
            </label>
          </fieldset>
          {data && !permitted && !previous.state && <Alert type="warning">{data.period?.state === "FINALIZED" || previous.data?.period?.state === "FINALIZED"
            ? "Kỳ công đã chốt. Cần mở lại kỳ theo quy trình trước khi hiệu chỉnh."
            : day > data.businessDate ? "Không ghi chấm công cho ngày tương lai." : "Chưa đủ quyền hoặc điều kiện cho thao tác này."}</Alert>}
          {error && <Alert>{error}{conflict && <> <button type="button" className="text-button" onClick={refresh}>Tải lại dữ liệu</button></>}</Alert>}
          {unconfirmed && <p>Chưa nhận được xác nhận. Gửi lại sẽ dùng cùng nội dung và mã yêu cầu.</p>}
          <footer className="am-navigation">
            <button data-cancel type="button" disabled={busy} className="button button-secondary" onClick={close}>Đóng</button>
            <button disabled={busy || !permitted || conflict} className={mode === "void" ? "button button-danger-ghost" : "button button-primary"}>
              {busy ? "Đang lưu…" : submitText[mode]}
            </button>
          </footer>
        </form>
      </div>
    </Modal>
  );
}

function ManualTargets({day, employee, choose, disabled}: {
  day: string; employee?: Employee; choose: (employee?: Employee) => void; disabled: boolean;
}) {
  const [search, find] = useState("");
  const [page, turn] = useState(0);
  const target = useData<Page<Employee>>(day ? "/api/attendance/manual-targets?" + new URLSearchParams({workDate:day,search,page:String(page)}) : null);
  return (
    <div className="am-manual-target">
      <form className="am-search" onSubmit={event => {
        event.preventDefault();find(String(new FormData(event.currentTarget).get("person")).trim());turn(0);
      }}>
        <label>Tìm nhân viên<input type="search" name="person" maxLength={160} placeholder="Tên hoặc mã nhân viên" disabled={disabled} /></label>
        <button className="button button-secondary" disabled={disabled}>Tìm</button>
      </form>
      {target.state}
      <label>Nhân viên
        <select value={employee?.id ?? ""} disabled={disabled || !target.data}
          onChange={e => choose(target.data?.items.find(item => String(item.id) === e.target.value))}>
          <option value="">Chọn nhân viên</option>
          {employee && !target.data?.items.some(item => item.id === employee.id) &&
            <option value={employee.id}>{employee.name} · {employee.code}</option>}
          {target.data?.items.map(item => <option key={item.id} value={item.id}>{item.name} · {item.code}</option>)}
        </select>
      </label>
      {target.data && (target.data.total > target.data.size || page > 0) && <Pagination label="Phân trang nhân viên"
        onPrevious={!disabled && page > 0 ? () => turn(page-1) : undefined}
        onNext={!disabled && (page+1)*target.data.size < target.data.total ? () => turn(page+1) : undefined}>{target.data.total} nhân viên</Pagination>}
    </div>
  );
}
