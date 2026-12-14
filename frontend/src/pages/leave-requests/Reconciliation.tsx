import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { date } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { path, units, type Context, type Details, type Shift } from "./data";
import { canCorrect } from "./rules";
type Slot = Shift & {
  revision: number;
  correctionId: number | null;
  blockers: string[];
};
type Info = {
  employeeStatus: string;
  actualJoinDate: string | null;
  terminationDate: string | null;
  slots: Slot[];
};
const blockers: Record<string, string> = {
  EMPLOYMENT_CONTEXT_INVALID: "Cần xác minh ngày vào làm",
  AFTER_TERMINATION: "Sau ngày nghỉ việc",
  AFTER_APPROVED_LWD: "Sau ngày làm việc cuối",
  TEMPORARILY_INACTIVE: "Tạm nghỉ",
  SCHEDULE_SOURCE_REQUIRES_RECONCILIATION: "Lịch đã hiệu chỉnh, cần đối soát",
  DOWNSTREAM_CORRECTION_REQUIRED: "Đã dùng trong lương hoặc KPI",
  ATTENDANCE_REOPEN_REQUIRED: "Cần mở lại kỳ công",
};
export function History({ data }: { data: Details }) {
  return (
    <>
      {data.corrections.length > 0 && (
        <>
          <h3>Hiệu chỉnh đã ghi</h3>
          {data.corrections.map((c) => (
            <p key={c.revision}>
              Phiên {c.revision} · {timestamp(c.recordedAt)}
              <br />
              {date(c.before.date)} · {units[c.before.unit]} →{" "}
              {date(c.after.date)} · {units[c.after.unit]}
            </p>
          ))}
        </>
      )}
      {data.effectiveShifts.length > 0 && (
        <>
          <h3>Ca có hiệu lực</h3>
          {data.effectiveShifts.map((s) => (
            <p key={s.scheduledShiftId}>
              {date(s.date)} · {units[s.unit]} · #{s.scheduledShiftId}
            </p>
          ))}
        </>
      )}
    </>
  );
}
export function Check({
  ctx,
  data,
  allow,
  select,
}: {
  ctx: Context;
  data: Details;
  allow: boolean;
  select: (s: Shift) => void;
}) {
  const [show, set] = useState(false);
  const { state, data: info } = useData<Info>(
    show
      ? path(ctx.employee) + "/" + data.request.id + "/reconciliation"
      : null,
  );
  const today = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(new Date());
  const effective = new Set(
    data.effectiveShifts.map((s) => s.scheduledShiftId),
  );
  return (
    <>
      <button className="button button-secondary" onClick={() => set(!show)}>
        {show ? "Ẩn đối soát" : "Đối soát công"}
      </button>
      {state}
      {info && (
        <>
          <h3>Đối soát theo ca</h3>
          <p>
            Vào làm {date(info.actualJoinDate)} · Nghỉ việc{" "}
            {date(info.terminationDate)}
          </p>
          {!info.slots.length && <p>Chưa có ca để đối soát.</p>}
          {info.slots.map((s) => (
            <div key={s.scheduledShiftId}>
              <p>
                #{s.scheduledShiftId} · {date(s.date)} · {units[s.unit]} · Phiên{" "}
                {s.revision}
              </p>
              {!s.blockers.length ? (
                <p>Không có cảnh báo đối soát từ nguồn.</p>
              ) : (
                s.blockers.map((c) => (
                  <Alert key={c} type="warning">
                    {blockers[c] ?? c}
                  </Alert>
                ))
              )}
              {allow &&
                effective.has(s.scheduledShiftId) &&
                canCorrect(
                  data.request.status,
                  s.date,
                  today,
                  s.blockers,
                  data.steps.length,
                ) && (
                  <button className="text-button" onClick={() => select(s)}>
                    Hiệu chỉnh ca
                  </button>
                )}
            </div>
          ))}
          {allow && (
            <p>
              Chỉ hiệu chỉnh từng ca đã bắt đầu của đơn đã duyệt. Máy chủ kiểm
              tra lại quỹ, kỳ công và các nguồn liên quan.
            </p>
          )}
        </>
      )}
    </>
  );
}
export function Correction({
  ctx,
  data,
  source,
  close,
}: {
  ctx: Context;
  data: Details;
  source: Shift;
  close: () => void;
}) {
  return (
    <Command
      title={"Hiệu chỉnh đơn #" + data.request.id}
      close={close}
      done={ctx.done}
      submit={async (f, requestKey, reason) => {
        const replacement = { date: field(f, "date"), unit: field(f, "unit") };
        if (
          replacement.date === source.date &&
          replacement.unit === source.unit
        )
          throw new Error("Cần chọn ca khác ca gốc.");
        const r = await post<{ revision: number }>(
          path(ctx.employee) + "/" + data.request.id + "/corrections",
          {
            requestKey,
            expectedRevision: data.corrections.at(-1)?.revision ?? 0,
            sourceShiftId: source.scheduledShiftId,
            replacement,
            evidenceAssetId: Number(field(f, "asset")),
            reason,
          },
        );
        return (
          "Đã ghi hiệu chỉnh phiên " +
          r.revision +
          ". Mở lại chi tiết để kiểm tra ca hiệu lực và đối soát."
        );
      }}
    >
      <p>
        Nhân viên #{ctx.employee} · {date(source.date)} · {units[source.unit]}
      </p>
      <label>
        Ngày thay thế
        <DateTimeField name="date" required />
      </label>
      <label>
        Ca thay thế
        <select name="unit">
          <option value="MORNING_SHIFT">Ca sáng</option>
          <option value="AFTERNOON_SHIFT">Ca chiều</option>
        </select>
      </label>
      <label>
        ID minh chứng đã lưu
        <input
          type="number"
          name="asset"
          required
          min="1"
          max={Number.MAX_SAFE_INTEGER}
        />
      </label>
    </Command>
  );
}
