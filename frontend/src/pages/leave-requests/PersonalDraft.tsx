import { useRef, useState } from "react";
import { ApiRequestError, request } from "../../api/client";
import { Alert, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { compDuration } from "../leave-balances/compensatoryData";
import { days } from "../leave-balances/annualData";
import { message, post, useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { leaveYearLabel, path, statuses, types, units, type Context, type Details, type LeaveYear } from "./data";

type Slot = { date: string; unit: string };
type Row = Slot & { key: number };
type Annual = LeaveYear & { available: number; closed: boolean };
type DraftContext = {
  today: string;
  window: { last: string; morning: string; afternoon: string; day: string };
  shifts: Slot[];
  types: string[];
  annual: Annual[];
  compensatorySeconds: number | null;
};
type Receipt = { id: number; requestCode: string; status: string; version: number; warnings: string[] };
type Identity = Pick<Receipt,"id" | "requestCode" | "version">;
type FormPayload = { leaveType: string; reason: string; details: Slot[] };
type Intent = "save" | "submit";
const warningLabels: Record<string,string> = {
  OVERTIME_DRAFT_OR_PENDING: "Có yêu cầu tăng ca nháp hoặc đang chờ.",
  LEAVE_HR_UNAVAILABLE: "Chưa có nhân sự đủ điều kiện duyệt.",
  LEAVE_MANAGER_UNAVAILABLE: "Cần định tuyến lại người quản lý.",
  LEAVE_CEO_MANAGER_HR_UNAVAILABLE: "Thiếu người duyệt có đủ hai quyền.",
};
const initialRow = { key: 0, date: "", unit: "" };
const expand = ({ date, unit }: Slot) =>
  (unit === "DAY" ? ["MORNING_SHIFT","AFTERNOON_SHIFT"] : [unit]).map((slot) => date + "/" + slot);

export function PersonalDraft({ detail, employee, revision, close, done, management, employeeLabel }: Context & {
  detail?: Details;
  close: () => void;
}) {
  const endpoint = management ? "/api/leave/employees/" + employee + "/request-context" : "/api/me/leave/request-context";
  const { data, state } = useData<DraftContext>(endpoint,revision);
  const title = detail ? "Sửa đơn nghỉ" : management ? "Tạo đơn nghỉ thay" : "Tạo đơn nghỉ";
  const dialogClass = management ? "management-leave-dialog" : "personal-leave-dialog";
  if (data) return <Editor context={data} detail={detail} employee={employee} close={close} done={done}
    title={title} dialogClass={dialogClass} target={management ? employeeLabel ?? "Nhân viên #" + employee : undefined} />;
  return (
    <Modal title={title} containerClassName={dialogClass}
      onClose={close}>
      <div className="personal-leave-form">{state}</div>
    </Modal>
  );
}

function Editor({ context, detail, employee, close, done, title, dialogClass, target }: {
  context: DraftContext;
  detail?: Details;
  employee: number;
  close: () => void;
  done: Context["done"];
  title: string;
  dialogClass: string;
  target?: string;
}) {
  const [rows,setRows] = useState<Row[]>(() => detail?.shifts.map((shift,index) =>
    ({ key: index, date: shift.date, unit: shift.unit })) ?? [initialRow]);
  const [leaveType,setType] = useState(detail?.request.leaveType ?? "");
  const [reason,setReason] = useState(detail?.reason ?? "");
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState("");
  const [retry,setRetry] = useState<Intent>();
  const [saved,setSaved] = useState<Identity>();
  const key = useRef(rows.length);
  const working = useRef(false);
  const saveAttempt = useRef<{ signature: string; key: string }>(undefined);
  const submitAttempt = useRef<{ signature: string; key: string }>(undefined);
  const savedSignature = useRef(detail ? JSON.stringify({ leaveType: detail.request.leaveType, reason: detail.reason,
    details: detail.shifts.map(({date,unit}) => ({date,unit})) }) : "");
  const id = saved?.id ?? detail?.request.id;
  const slots = new Set(context.shifts.map((shift) => shift.date + "/" + shift.unit));
  const complete = rows.every((row) => row.date && row.unit);
  const validSlots = complete && rows.every((row) => expand(row).every((slot) => slots.has(slot)));
  const occupied = rows.flatMap(expand);
  const duplicate = new Set(occupied).size !== occupied.length;
  const total = rows.filter((row) => row.date && row.unit).reduce((sum,row) => sum + (row.unit === "DAY" ? 1 : .5),0);
  const usable = context.annual.filter((year) => rows.some((row) => year.yearStart <= row.date && row.date < year.nextYearStart));
  const annual = rows.some((row) => row.date) ? usable
    : context.annual.filter((year) => year.yearStart <= context.today && context.today < year.nextYearStart);
  const annualMissing = rows.some((row) => row.date && !annual.some((year) => year.yearStart <= row.date && row.date < year.nextYearStart));
  const allowedTypes = context.types.includes(leaveType) ? context.types : [...context.types,...(leaveType ? [leaveType] : [])];

  function change(row: Row, update: Partial<Slot>) {
    setRows(rows.map((item) => item.key === row.key ? { ...item, ...update } : item));
    setError("");
  }

  function finishClose() {
    if (working.current) return;
    close();
    if (retry) done("Kiểm tra danh sách để xác nhận trạng thái đơn.");
    else if (saved) done("Đã lưu nháp " + saved.requestCode + ".");
  }
  async function run(intent: Intent) {
    if (working.current || (retry && retry !== intent)) return;
    if (!context.types.includes(leaveType) || !reason.trim() || !complete) {
      setError("Chọn loại nghỉ, điền ngày, ca và lý do nghỉ.");
      return;
    }
    if (duplicate) {
      setError("Trùng ca nghỉ. Kiểm tra ngày và ca đã chọn.");
      return;
    }
    if (!validSlots) {
      setError("Chọn ngày và ca làm việc trong khoảng đăng ký.");
      return;
    }
    const payload: FormPayload = { leaveType, reason: reason.trim(), details: rows.map(({date,unit}) => ({date,unit})) };
    const signature = JSON.stringify(payload);
    working.current = true;
    setBusy(true);
    setError("");
    let draft = saved ?? detail?.request;
    try {
      let warnings: string[] = [];
      if (!draft || savedSignature.current !== signature) {
        const target = draft ?? detail?.request;
        const command = signature + "/" + (target?.version ?? "");
        if (saveAttempt.current?.signature !== command) saveAttempt.current = { signature: command, key: crypto.randomUUID() };
        const receipt = await request<Receipt>(path(employee) + (target ? "/" + target.id : ""),{
          method: target ? "PUT" : "POST",
          body: JSON.stringify({ ...payload, requestKey: saveAttempt.current.key, expectedVersion: target?.version }),
        });
        draft = receipt;
        savedSignature.current = signature;
        setSaved(receipt);
        warnings = receipt.warnings;
      }
      if (intent === "submit") {
        const command = draft.id + "/" + draft.version;
        if (submitAttempt.current?.signature !== command)
          submitAttempt.current = { signature: command, key: crypto.randomUUID() };
        const receipt = await post<Receipt>(path(employee) + "/" + draft.id + "/submit",{
          requestKey: submitAttempt.current.key, expectedVersion: draft.version,
        });
        done(receipt.requestCode + " · " + (statuses[receipt.status] ?? receipt.status)
          + (receipt.warnings.length ? " · " + receipt.warnings.map((value) => warningLabels[value] ?? value).join(" ") : ""));
      } else {
        done("Đã lưu nháp " + draft.requestCode + "."
          + (warnings.length ? " " + warnings.map((value) => warningLabels[value] ?? value).join(" ") : ""));
      }
      close();
    } catch (cause) {
      const uncertain = !(cause instanceof ApiRequestError) || cause.status === 0 || cause.status >= 500;
      setRetry(uncertain ? intent : undefined);
      const savedCurrentDraft = savedSignature.current === signature ? draft : undefined;
      setError((savedCurrentDraft && intent === "submit" ? "Đã lưu nháp " + savedCurrentDraft.requestCode + ". " : "")
        + message(cause) + (uncertain ? " Thử lại thao tác để kiểm tra kết quả." : ""));
    } finally {
      working.current = false;
      setBusy(false);
    }
  }

  return (
    <Modal title={title} containerClassName={dialogClass} onClose={finishClose}>
    <form className="personal-leave-form" onSubmit={(event) => {
      event.preventDefault();
      const submitter = (event.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null;
      void run(submitter?.value === "submit" ? "submit" : "save");
    }}>
      {id && <p className="personal-leave-reference">{saved?.requestCode ?? detail?.request.requestCode}</p>}
      {target && <dl className="personal-leave-facts"><div><dt>Nhân viên</dt><dd>{target}</dd></div></dl>}
      <fieldset className="personal-leave-editor-fields" disabled={busy || Boolean(retry)}>
        <label>Loại nghỉ
          <select aria-label="Loại nghỉ" value={leaveType} onChange={(event) => { setType(event.target.value); setError(""); }} required>
            <option value="">Chọn loại nghỉ</option>
            {allowedTypes.map((value) => <option key={value} value={value} disabled={!context.types.includes(value)}>
              {types[value] ?? value}{!context.types.includes(value) && " · Đã ngừng áp dụng"}
            </option>)}
          </select>
        </label>
        {!target && leaveType === "ANNUAL_LEAVE" && <div className="personal-leave-estimate" aria-label="Quỹ phép đã ghi nhận">
          {annual.map((year) => <p key={year.yearStart}>{leaveYearLabel(year)} · {year.closed ? "Đã chốt" : "Khả dụng " + days(year.available)}</p>)}
          {(!annual.length || annualMissing) && <p>Chưa có quỹ phép cho ít nhất một kỳ đã chọn.</p>}
        </div>}
        {!target && leaveType === "COMPENSATORY_LEAVE" && (
          <p className="personal-leave-estimate">{context.compensatorySeconds === null ? "Chưa có sổ nghỉ bù."
            : "Nghỉ bù khả dụng " + compDuration(context.compensatorySeconds) + "."} Thời lượng trừ theo ca làm việc.</p>
        )}
        {leaveType === "UNPAID_LEAVE" && <p className="personal-leave-estimate">Nghỉ không lương không dùng quỹ.</p>}
        <section aria-label="Ngày và ca nghỉ" className="personal-leave-editor-days">
          <h3>Ngày và ca nghỉ</h3>
          <p>Đăng ký từ {date(context.today)} đến {date(context.window.last)}. Hạn hôm nay · Cả ngày {time(context.window.day)} · Sáng {time(context.window.morning)} · Chiều {time(context.window.afternoon)}.</p>
          {rows.map((row,index) => {
            const selected = context.shifts.filter((shift) => shift.date === row.date);
            const options = Object.keys(units).filter((unit) => !row.date || expand({ date: row.date,unit }).every((slot) => slots.has(slot)));
            return <fieldset className="personal-leave-editor-row" key={row.key}>
              <legend>Dòng nghỉ {index+1}</legend>
              <label>Ngày nghỉ
                <DateTimeField defaultValue={row.date} required onValue={(value) => change(row,{date:value})} />
              </label>
              <label>Ca nghỉ
                <select aria-label={"Ca nghỉ dòng " + (index+1)} value={row.unit} required
                  onChange={(event) => change(row,{unit:event.target.value})}>
                  <option value="">Chọn ca</option>
                  {row.unit && !options.includes(row.unit) && <option value={row.unit} disabled>{units[row.unit]} · Chưa có ca hợp lệ</option>}
                  {options.map((unit) => <option key={unit} value={unit}>{units[unit]}</option>)}
                </select>
              </label>
              <div className="personal-leave-editor-amount"><span>Số ngày</span><strong>{row.date && options.includes(row.unit)
                ? days(row.unit === "DAY" ? 1 : .5) : "—"}</strong></div>
              <button type="button" className="text-button" aria-label={"Bỏ dòng " + (index+1)} disabled={rows.length === 1}
                onClick={() => { setRows(rows.filter((item) => item.key !== row.key)); setError(""); }}>Bỏ dòng</button>
              {row.date && !selected.length && <p className="personal-leave-row-note">Ngày này chưa có ca đăng ký được.</p>}
            </fieldset>;
          })}
          <div><button type="button" className="button button-secondary" disabled={rows.length >= 124}
            onClick={() => setRows([...rows,{ ...initialRow,key:key.current++ }])}>Thêm ngày</button></div>
        </section>
        <dl className="personal-leave-facts" aria-label="Tổng số ngày">
          <div><dt>Tổng số ngày đề nghị</dt><dd>{complete && validSlots && !duplicate ? days(total) : "—"}</dd></div>
          {!target && leaveType === "ANNUAL_LEAVE" && complete && validSlots && !duplicate && !annualMissing && annual.filter(year => !year.closed)
            .map((year) => {
              const requested = rows.filter((row) => year.yearStart <= row.date && row.date < year.nextYearStart)
                .reduce((sum,row) => sum + (row.unit === "DAY" ? 1 : .5),0);
              return <div key={year.yearStart}><dt>Ước tính sau khi gửi{annual.length > 1 && " · " + date(year.yearStart)}</dt>
                <dd>{requested > year.available ? "Thiếu " + days(requested-year.available) : days(year.available-requested)}</dd></div>;
            })}
        </dl>
        <label>Lý do nghỉ<textarea aria-label="Lý do nghỉ" name="reason" value={reason} onChange={(event) => { setReason(event.target.value); setError(""); }}
          maxLength={2000} required /></label>
      </fieldset>
      {error && <Alert>{error}</Alert>}
      <p>Lưu nháp chưa giữ chỗ. Khi gửi, hệ thống kiểm tra lại ca, thời hạn và số dư.</p>
      {target && <p>Đơn tạo thay vẫn đi qua các bước duyệt theo nghiệp vụ. Người tạo thay không được tự duyệt.</p>}
      <div className="ws-tools personal-leave-editor-actions">
        <button type="button" className="button button-secondary" data-cancel disabled={busy} onClick={finishClose}>Hủy</button>
        {retry !== "submit" && <button type="submit" value="save" className="button button-secondary" disabled={busy}>
          {retry === "save" ? "Thử lưu lại" : "Lưu nháp"}</button>}
        {retry !== "save" && <button type="submit" value="submit" className="button button-primary" disabled={busy}>
          {retry === "submit" ? "Thử gửi lại" : "Gửi duyệt"}</button>}
      </div>
    </form>
    </Modal>
  );
}
