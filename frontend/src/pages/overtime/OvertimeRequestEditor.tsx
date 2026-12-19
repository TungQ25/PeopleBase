import { useId, useRef, useState, type FormEvent } from "react";
import { ApiRequestError, request } from "../../api/client";
import { Alert, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { field } from "../attendance/field";
import { message, post, useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { checkLines, dayLabels, overtimeDuration, timeSeconds, types, type Context, type Order, type RequestInterval } from "./model";

type Window = { startTime: string; endTime: string; compensationType: string };
type Day = { workDate: string; dayContext: string; policyId: number; maxDetails: number; earliestDate: string;
  minDetailMinutes: number | null; windows: Window[] };
type Row = { key: number; interval: RequestInterval };
type Draft = { id: number; version: number; requestCode: string; warnings: string[] };
const empty = { workDate: "", startTime: "", endTime: "" };

function matchingWindow(day: Day | undefined, interval: RequestInterval, type: string) {
  return day?.windows.find((window) => window.compensationType === type &&
    timeSeconds(window.startTime) <= timeSeconds(interval.startTime) &&
    timeSeconds(window.endTime) >= timeSeconds(interval.endTime));
}

export function OvertimeRequestEditor({ ctx, order, employeeLabel }: { ctx: Context; order?: Order; employeeLabel?: string }) {
  const { account } = useAuth();
  const [rows, setRows] = useState<Row[]>(() => order?.details.map((line, key) => ({
    key, interval: { workDate: line.workDate, startTime: line.requestedStart, endTime: line.requestedEnd },
  })) ?? [{ key: 0, interval: empty }]);
  const nextRow = useRef(rows.length);
  const [chosen, choose] = useState(order?.originalType);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState<Draft>();
  const [retry, setRetry] = useState<"draft" | "submit">();
  const lock = useRef(false);
  const lastSave = useRef<{ body: string; key: string; saved?: Draft }>(undefined);
  const lastSubmit = useRef<{ version: number; key: string }>(undefined);
  const workDates = [...new Set(rows.map(({ interval }) => interval.workDate).filter(Boolean))].sort();
  const query = new URLSearchParams(workDates.map((day) => ["date", day]));
  const contextPath = ctx.management ? ctx.url + "/editor-context" : "/api/me/overtime/editor-context";
  const context = useData<Day[]>(workDates.length ? contextPath + "?" + query : null);
  const allowed = Object.keys(types).filter((type) => context.data?.every((day) =>
    day.windows.some((window) => window.compensationType === type)));
  const selected = chosen ?? allowed[0] ?? "";
  const maxDetails = context.data?.length ? Math.min(...context.data.map((day) => day.maxDetails)) : undefined;
  const findDay = (value: string) => context.data?.find((day) => day.workDate === value);
  const total = rows.every(({ interval }) => interval.startTime && interval.endTime &&
    timeSeconds(interval.startTime) < timeSeconds(interval.endTime))
    ? rows.reduce((sum, { interval }) => sum + timeSeconds(interval.endTime) - timeSeconds(interval.startTime), 0)
    : null;

  const close = () => {
    if (lock.current) return;
    if (saved) ctx.done("Đã lưu nháp " + saved.requestCode + ".");
    else ctx.close();
  };

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (lock.current) return;
    const send = (event.nativeEvent as SubmitEvent).submitter?.getAttribute("value") === "send";
    const form = new FormData(event.currentTarget);
    setError("");
    try {
      const reason = field(form, "reason");
      if (!reason) throw Error("Nhập lý do tăng ca.");
      const details = checkLines(rows.map(({ key }) => ({
        workDate: field(form, "day" + key), startTime: field(form, "start" + key), endTime: field(form, "end" + key),
      })));
      if (!context.data) throw Error("Cần xác định khung tăng ca theo các ngày đã chọn.");
      if (new Set(context.data.map((day) => day.policyId)).size !== 1)
        throw Error("Các khoảng giờ cần cùng một phiên bản chính sách tăng ca.");
      if (maxDetails !== undefined && details.length > maxDetails)
        throw Error("Chính sách cho phép tối đa " + maxDetails + " khoảng giờ trong mỗi đơn.");
      if (!allowed.includes(selected)) throw Error("Chọn hình thức hưởng áp dụng cho tất cả ngày đã nhập.");
      for (const [index, interval] of details.entries()) {
        const day = findDay(interval.workDate);
        const start = timeSeconds(interval.startTime), end = timeSeconds(interval.endTime);
        const prefix = "Khoảng " + (index+1) + ". ";
        if (start < 21600 || end > 79200) throw Error(prefix + "Nhập giờ trong khoảng 06:00–22:00.");
        if (day && interval.workDate < day.earliestDate)
          throw Error(prefix + "Ngày làm thêm sớm nhất là " + date(day.earliestDate) + ".");
        if (day?.minDetailMinutes && end - start < day.minDetailMinutes * 60)
          throw Error(prefix + "Thời lượng tối thiểu là " + day.minDetailMinutes + " phút.");
        if (!matchingWindow(day, interval, selected))
          throw Error(prefix + "Giờ đề nghị phải nằm trọn trong một khung áp dụng cho hình thức đã chọn.");
      }
      lock.current = true;
      setBusy(true);
      const payload = { reason, details, compensationType: selected };
      const body = JSON.stringify(payload);
      if (lastSave.current?.body !== body) lastSave.current = { body, key: crypto.randomUUID() };
      const attempt = lastSave.current;
      if (!attempt.saved) {
        const draft = saved ?? order;
        try {
          attempt.saved = await request<Draft>(ctx.url + (draft ? "/" + draft.id : ""), {
            method: draft ? "PUT" : "POST",
            body: JSON.stringify({ ...payload, requestKey: attempt.key, expectedVersion: draft?.version }),
          });
        } catch (cause) {
          if (uncertain(cause)) setRetry("draft");
          throw cause;
        }
        setRetry(undefined);
        setSaved(attempt.saved);
      }
      const draft = attempt.saved;
      if (!send) {
        ctx.done(["Đã lưu nháp " + draft.requestCode + ".", ...draft.warnings].join(" "));
        return;
      }
      if (lastSubmit.current?.version !== draft.version) lastSubmit.current = { version: draft.version, key: crypto.randomUUID() };
      try {
        const submitted = await post<Draft>(ctx.url + "/" + draft.id + "/submit", {
          requestKey: lastSubmit.current.key, expectedVersion: draft.version,
        });
        ctx.done(["Đã gửi duyệt " + submitted.requestCode + ".", ...submitted.warnings].join(" "));
      } catch (cause) {
        setRetry(uncertain(cause) ? "submit" : undefined);
        setError("Đã lưu nháp " + draft.requestCode + ". Chưa xác nhận gửi duyệt. " + message(cause));
      }
    } catch (cause) {
      setError(message(cause));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  const employee = employeeLabel || (!ctx.management && [account?.fullName, account?.employeeCode].filter(Boolean).join(" · ")) || `#${ctx.employee}`;
  const title = order ? "Sửa đơn tăng ca" : ctx.management ? "Tạo đơn tăng ca thay" : "Tạo đơn tăng ca";
  return (
    <Modal title={title} containerClassName={ctx.management ? "management-ot-dialog" : "personal-ot-dialog"} onClose={close}>
      <div className="personal-ot-detail">
        {context.state}
        <form className="personal-ot-editor" onSubmit={save}>
          <fieldset className="personal-ot-editor" disabled={busy} inert={!!retry}>
            <dl className="personal-ot-facts personal-ot-interval">
              <div><dt>Nhân viên</dt><dd>{employee}</dd></div>
            </dl>
            <label>
              Hình thức hưởng
              <select value={selected} onChange={(event) => choose(event.target.value)} required disabled={!context.data}>
                <option value="" disabled>{context.data ? "Chọn hình thức hưởng" : "Chọn ngày làm thêm để xem hình thức hưởng"}</option>
                {Object.entries(types).map(([type,label]) => <option key={type} value={type} disabled={!allowed.includes(type)}>{label}</option>)}
              </select>
            </label>
            <section className="personal-ot-editor" aria-label="Các khoảng tăng ca">
              <h3>Các khoảng tăng ca</h3>
              <p>Mỗi khoảng nằm trong một ngày. {maxDetails !== undefined && `Tối đa ${maxDetails} khoảng theo chính sách áp dụng.`}</p>
              {rows.map(({ key, interval }, index) => (
                <IntervalFields key={key} id={key} index={index} interval={interval} day={findDay(interval.workDate)} type={selected}
                  original={order?.details[key]} remove={rows.length > 1 ? () => setRows(rows.filter((row) => row.key !== key)) : undefined}
                  change={(name,value) => setRows((current) => current.map((row) => row.key === key ?
                    { key, interval: { ...row.interval, [name]: value } } : row))} />
              ))}
              <button type="button" className="button button-secondary personal-ot-add" disabled={maxDetails !== undefined && rows.length >= maxDetails}
                onClick={() => setRows([...rows, { key: nextRow.current++, interval: empty }])}>Thêm khoảng giờ</button>
              <dl className="personal-ot-facts"><div><dt>Tổng thời lượng đề nghị</dt><dd><strong>{overtimeDuration(total)}</strong></dd></div></dl>
            </section>
            <label>Lý do<textarea name="reason" required maxLength={2000} defaultValue={order?.reason} /></label>
            <section className="personal-ot-interval">
              <h3>Luồng phê duyệt</h3>
              <p>Đơn qua một bước duyệt. Giờ thực tế được xác nhận sau khi làm thêm.</p>
              {ctx.management && <p>Thời hạn đăng ký hồi tố theo chính sách áp dụng cho ngày làm thêm.</p>}
              <p>Khi gửi, hệ thống kiểm lại hạn mức và các khoảng trùng lịch làm việc, tăng ca hoặc nghỉ phép.</p>
            </section>
          </fieldset>
          {saved?.warnings.map((warning) => <Alert type="warning" key={warning}>{warning}</Alert>)}
          {error && <Alert>{error}</Alert>}
          {retry && <Alert type="warning">Thử lại thao tác với dữ liệu đã nhập để kiểm tra kết quả trên máy chủ.</Alert>}
          <div className="ws-tools personal-ot-footer">
            <button type="button" className="button button-secondary" disabled={busy} data-cancel onClick={close}>Quay lại</button>
            {retry !== "submit" && <button type="submit" className="button button-secondary" disabled={busy}>Lưu nháp</button>}
            {retry !== "draft" && <button type="submit" value="send" className="button button-primary" disabled={busy}>{busy ? "Đang xử lý…" : "Gửi duyệt"}</button>}
          </div>
        </form>
      </div>
    </Modal>
  );
}

function uncertain(cause: unknown) {
  return !(cause instanceof ApiRequestError) || cause.status === 0 || cause.status >= 500;
}

function IntervalFields({ id, index, interval, day, type, original, remove, change }: {
  id: number; index: number; interval: RequestInterval; day?: Day; type: string; original?: Order["details"][number];
  remove?: () => void; change: (name: keyof RequestInterval, value: string) => void;
}) {
  const label = useId();
  const window = matchingWindow(day, interval, type);
  const seconds = timeSeconds(interval.endTime) - timeSeconds(interval.startTime);
  const fields = [
    { key: "workDate", name: "day", title: "Ngày làm việc", kind: "date", initial: original?.workDate },
    { key: "startTime", name: "start", title: "Bắt đầu", kind: "time", initial: original?.requestedStart },
    { key: "endTime", name: "end", title: "Kết thúc", kind: "time", initial: original?.requestedEnd },
  ] as const;
  return (
    <section className="personal-ot-interval" aria-labelledby={label}>
      <header><h4 id={label}>Khoảng {index+1}</h4>
        {remove && <button type="button" className="button button-secondary" onClick={remove}>Bỏ khoảng {index+1}</button>}
      </header>
      <div className="personal-ot-editor-grid">
        {fields.map(({ key,name,title,kind,initial }) => (
          <div key={key}>
            <label htmlFor={label + name}>{title}</label>
            <DateTimeField id={label + name} name={name + id} kind={kind} defaultValue={initial} required
              onValue={(value) => change(key, kind === "time" && initial?.slice(0,5) === value ? initial : value)} />
          </div>
        ))}
      </div>
      <dl className="personal-ot-facts personal-ot-editor-grid">
        <div><dt>Loại ngày</dt><dd>{day ? dayLabels[day.dayContext] : "—"}</dd></div>
        <div><dt>Khung áp dụng</dt><dd>{window ? `${time(window.startTime)} – ${time(window.endTime)}` : "—"}</dd></div>
        <div><dt>Thời lượng</dt><dd>{overtimeDuration(seconds > 0 ? seconds : null)}</dd></div>
      </dl>
    </section>
  );
}
