import { useId, useState, type FormEvent } from "react";
import { Alert, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { message } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { dayLabels, types } from "./model";
import {
  conversionContexts, decimal, limitFields, scheduleLabel, validatePolicyWindow, windowTime,
  type Policy, type PolicyWindow, type Schedule,
} from "./policyModel";

type DraftWindow = { key: string; value: PolicyWindow };
const maxInteger = 2147483647;
const number = (form: FormData,name: string) => Number(field(form,name));
const asset = (form: FormData,name: string) => field(form,name) ? number(form,name) : null;

export function PolicyEditor({ existing, schedules, today, close, publish }: {
  existing?: Policy; schedules: Schedule[]; today: string; close: () => void;
  publish: (body: unknown) => Promise<void>;
}) {
  const [windows, setWindows] = useState<DraftWindow[]>(() => existing?.windows.map((entry) => ({
    key:String(entry.id),
    value:{ ...entry.window, paidMultiplier:entry.paidMultiplierText },
  })) ?? []);
  const [edit, setEdit] = useState<DraftWindow>();
  const [start, setStart] = useState(existing && existing.effectiveFrom >= today ? "" : today);
  const [year, setYear] = useState(existing?.limits.yearMinutes ?? 12000);
  const [publishing, setPublishing] = useState(false);
  const id = useId();
  const contexts = conversionContexts(windows.map(({ value }) => value));
  return <>
    <Command title={existing ? "Tạo phiên bản chính sách tăng ca" : "Tạo chính sách tăng ca"}
      containerClassName="management-ot-dialog overtime-policy-editor-dialog" submitLabel="Công bố chính sách" cancelLabel="Quay lại"
      close={close} done={() => {}} submitDisabled={!!edit} submit={async (form,requestKey,reason) => {
        const effectiveFrom = field(form,"effectiveFrom");
        const effectiveTo = field(form,"effectiveTo") || null;
        if (effectiveFrom < today || (existing && effectiveFrom <= existing.effectiveFrom) ||
            (effectiveTo && effectiveTo <= effectiveFrom))
          throw Error("Ngày bắt đầu phải từ hôm nay và sau phiên trước. Ngày hết hiệu lực phải sau ngày bắt đầu.");
        const list = windows.map(({ value }) => value);
        if (!list.length) throw Error("Cần thêm ít nhất một khung giờ.");
        if (list.some((window) => !schedules.some((schedule) => schedule.id === window.scheduleId &&
            (!schedule.availableFrom || schedule.availableFrom <= effectiveFrom))))
          throw Error("Lịch của một khung giờ chưa khả dụng vào ngày bắt đầu hiệu lực.");
        const minDetailMinutes = field(form,"minDetailMinutes") ? number(form,"minDetailMinutes") : null;
        list.forEach((window,index) => validatePolicyWindow(window,list.slice(0,index),minDetailMinutes));
        const limits = Object.fromEntries(limitFields.map(({ key }) => [key,number(form,key)]));
        const evidenceAssetId = asset(form,"annualEvidence");
        if (limits.yearMinutes > 12000 && !evidenceAssetId) throw Error("Cần mã chứng từ cho hạn mức trên 200 giờ/năm.");
        const conversions = contexts.map((dayContext) => {
          const evidenceAssetId = asset(form,"evidence-" + dayContext);
          if (!evidenceAssetId) throw Error("Cần mã chứng từ quy đổi ngày " + dayLabels[dayContext].toLowerCase() + ".");
          return { dayContext, creditMinutesPerOtMinute:decimal(field(form,"rate-" + dayContext)), evidenceAssetId };
        });
        setPublishing(true);
        try {
          await publish({
            requestKey, reason, previousPolicyId:existing?.id ?? null, code:field(form,"code"),name:field(form,"name"),
            effectiveFrom,effectiveTo, backdateDays:number(form,"backdateDays"),
            confirmationDeadlineMinutes:number(form,"confirmationDeadlineMinutes"),maxDetails:number(form,"maxDetails"),
            minDetailMinutes, limits:{ ...limits,evidenceAssetId }, windows:list, conversions,
          });
        } finally {
          setPublishing(false);
        }
        return "";
      }}>
      <div className="personal-ot-editor" inert={!!edit || publishing}>
        {existing && <p>{existing.code} v{existing.revision} · Bắt đầu {date(existing.effectiveFrom)}.
          Phiên mới giữ nguyên dữ liệu đã dùng trong các đơn trước.</p>}
        <div className="personal-ot-editor-grid">
          <label>Mã chính sách<input name="code" required pattern="[A-Za-z0-9][A-Za-z0-9_.\-]{0,49}"
            maxLength={50} readOnly={!!existing} defaultValue={existing?.code} /></label>
          <label>Tên chính sách<input name="name" required maxLength={150} defaultValue={existing?.name} /></label>
          <label htmlFor={id+"start"}>Bắt đầu hiệu lực
            <DateTimeField id={id+"start"} required name="effectiveFrom" defaultValue={start} onValue={setStart} />
          </label>
          <label htmlFor={id+"end"}>Hết hiệu lực (không bao gồm)
            <DateTimeField id={id+"end"} name="effectiveTo" />
          </label>
        </div>
        <fieldset className="personal-ot-editor">
          <legend>Giới hạn (phút)</legend>
          <div className="personal-ot-editor-grid">
            {limitFields.map(({key,label,max}) => <label key={key}>{label}
              <input name={key} type="number" min={0} max={max} required
                defaultValue={existing?.limits[key] ?? (key === "calendarMonthMinutes" ? 2400 : key === "yearMinutes" ? 12000 : undefined)}
                onChange={key === "yearMinutes" ? (event) => setYear(Number(event.target.value)) : undefined} />
            </label>)}
          </div>
          {year > 12000 && <label>Mã chứng từ ngoại lệ năm đã lưu
            <input name="annualEvidence" type="number" min={1} max={Number.MAX_SAFE_INTEGER} required />
          </label>}
        </fieldset>
        <div className="personal-ot-editor-grid">
          <label>Số khoảng tối đa mỗi đơn<input type="number" min={1} max={maxInteger} required
            name="maxDetails" defaultValue={existing?.maxDetails} /></label>
          <label>Số phút tối thiểu mỗi khoảng<input type="number" min={1} max={maxInteger}
            name="minDetailMinutes" defaultValue={existing?.minDetailMinutes ?? undefined} /></label>
          <label>Số ngày cho phép khai lùi<input type="number" min={0} max={maxInteger} required
            name="backdateDays" defaultValue={existing?.backdateDays} /></label>
          <label>Hạn xác nhận (phút)<input type="number" min={0} max={maxInteger} required
            name="confirmationDeadlineMinutes" defaultValue={existing?.confirmationDeadlineMinutes} /></label>
        </div>
        <fieldset className="personal-ot-editor">
          <legend>Khung giờ</legend>
          {windows.map((row) => {
            const { value } = row;
            const schedule = schedules.find((item) => item.id === value.scheduleId);
            return <div className="overtime-policy-window-row" key={row.key}>
              <div><strong>{dayLabels[value.dayContext]} · {windowTime(value.startTime)} – {windowTime(value.endTime)}</strong>
                <small>{schedule ? scheduleLabel(schedule) : "Lịch #" + value.scheduleId} · {types[value.compensationType]}</small></div>
              <div className="ws-tools">
                <button type="button" className="text-button" onClick={() => setEdit(row)}>Sửa</button>
                <button type="button" className="text-button" onClick={() => setWindows(windows.filter((item) => item.key !== row.key))}>Bỏ khung</button>
              </div>
            </div>;
          })}
          <input type="hidden" name="windows" value={JSON.stringify(windows.map(({ value }) => value))} />
          <button className="button button-secondary personal-ot-add" type="button" onClick={() => setEdit({
            key:crypto.randomUUID(),value:{ scheduleId:0,dayContext:"NORMAL_WORKING_DAY",compensationType:"PAID",
              startTime:"",endTime:"",paidMultiplier:null },
          })}>Thêm khung giờ</button>
        </fieldset>
        {contexts.length > 0 && <fieldset className="personal-ot-editor">
          <legend>Quy đổi nghỉ bù theo loại ngày</legend>
          {contexts.map((context) => <div className="actual-ot-fields" key={context}>
            <label>{dayLabels[context]} · Phút nghỉ bù / phút tăng ca
              <input name={"rate-"+context} inputMode="decimal" required maxLength={21} defaultValue={existing?.windows
                .find(({ window }) => window.dayContext === context && window.compensationType === "COMPENSATORY_LEAVE")?.conversionRateText ?? ""} />
            </label>
            <label>{dayLabels[context]} · Mã chứng từ đã lưu
              <input name={"evidence-"+context} type="number" required min={1} max={Number.MAX_SAFE_INTEGER} />
            </label>
          </div>)}
        </fieldset>}
      </div>
    </Command>
    {edit && <WindowEditor entry={edit} schedules={schedules} effectiveFrom={start}
      others={windows.filter((item) => item.key !== edit.key).map((item) => item.value)} close={() => setEdit(undefined)}
      save={(window) => {
        const changed = { ...edit, value:window };
        setWindows((before) => before.some((item) => item.key === edit.key)
          ? before.map((item) => item.key === edit.key ? changed : item) : [...before,changed]);
        setEdit(undefined);
      }} />}
  </>;
}

function WindowEditor({ entry, schedules, effectiveFrom, others, close, save }: {
  entry: DraftWindow; schedules: Schedule[]; effectiveFrom: string; others: PolicyWindow[];
  close: () => void; save: (window: PolicyWindow) => void;
}) {
  const { value } = entry;
  const id = useId();
  const [error, fail] = useState("");
  const [type, setType] = useState(value.compensationType);
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    try {
      const window = {
        scheduleId:number(form,"scheduleId"),dayContext:field(form,"dayContext"),compensationType:type,
        startTime:field(form,"startTime"),endTime:field(form,"endTime"),
        paidMultiplier:type === "PAID" ? decimal(field(form,"paidMultiplier")) : null,
      };
      validatePolicyWindow(window,others);
      save(window);
    } catch (err) {
      fail(message(err));
    }
  };
  return <Modal title={value.scheduleId ? "Sửa khung giờ" : "Thêm khung giờ"} containerClassName="management-ot-dialog" onClose={close}>
    <form className="personal-ot-detail" onSubmit={submit} onChange={() => fail("")}>
      <label>Loại ngày<select name="dayContext" defaultValue={value.dayContext}>
        {Object.entries(dayLabels).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
      <label>Lịch làm việc<select name="scheduleId" required defaultValue={value.scheduleId || ""}>
        <option value="">Chọn lịch làm việc</option>
        {schedules.map((schedule) => <option key={schedule.id} value={schedule.id}
          disabled={!!effectiveFrom && !!schedule.availableFrom && schedule.availableFrom > effectiveFrom}>
          {scheduleLabel(schedule)}{schedule.availableFrom && " · từ " + date(schedule.availableFrom)}
        </option>)}
      </select></label>
      <div className="actual-ot-fields">
        <label htmlFor={id+"from"}>Bắt đầu<DateTimeField id={id+"from"} required kind="time" name="startTime" defaultValue={value.startTime} /></label>
        <label htmlFor={id+"to"}>Kết thúc<DateTimeField id={id+"to"} required kind="time" name="endTime" defaultValue={value.endTime} /></label>
      </div>
      <label>Hình thức hưởng<select value={type} onChange={(event) => setType(event.target.value)}>
        {Object.entries(types).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
      {type === "PAID" && <label>Hệ số trả tiền<input name="paidMultiplier" inputMode="decimal" required maxLength={21}
        defaultValue={value.paidMultiplier ?? ""} /></label>}
      <p>Khung giờ áp dụng theo ngày hiệu lực của phiên chính sách, từ 06:00 đến 22:00 trong cùng ngày.</p>
      {error && <Alert>{error}</Alert>}
      <div className="ws-tools personal-ot-footer">
        <button type="button" className="button button-secondary" data-cancel onClick={close}>Quay lại</button>
        <button type="submit" className="button button-primary">Lưu khung giờ</button>
      </div>
    </form>
  </Modal>;
}
