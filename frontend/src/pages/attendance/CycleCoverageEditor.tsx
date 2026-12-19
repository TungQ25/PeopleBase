import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { Editor } from "../schedules/common";
import { date, post } from "../schedules/data";
import type { Schedule } from "../schedules/Schedules";
import { CycleRuleFields, CycleScheduleField } from "./CycleEditor";
import { checkCycleRange, readCycleRule } from "./cycleRules";
import type { Cycle, CycleInclusion } from "./periodRules";

export type CoverageTarget =
  | { mode: "coverage"; cycleId?: number }
  | { mode: "repair"; issueId?: number };
type CycleChoice = { cycleId: number } | { newCycle: ReturnType<typeof readCycleRule> };
type Input = CycleChoice & (
  | { scheduleId: number; from: string; to: string }
  | { issueId: number; effectiveTo: string }
);
type Impact = ({ from: string; to: string } | { effectiveFrom: string; effectiveTo: string }) & {
  scheduleId: number;
  cycleId: number | null;
  createsCycle: boolean;
  existingInclusion?: CycleInclusion | null;
  affectedAssignments: {
    employeeId: number; assignmentId: number; effectiveFrom: string; effectiveTo: string;
  }[];
  sourceSettings: { effectiveFrom: string; effectiveTo: string; settingsId: number; timezone: string }[];
};
type Receipt = { cycleId: number; inclusion: CycleInclusion };

export function CycleCoverageEditor({ target, cycles, schedules, close, saved }: {
  target: CoverageTarget;
  cycles: Cycle[];
  schedules?: Schedule[];
  close: () => void;
  saved: (receipt: Receipt) => void;
}) {
  const repairing = target.mode === "repair";
  const title = repairing ? "Xử lý thiếu chu kỳ công" : "Bổ sung lịch áp dụng";
  const path = repairing ? "cycle-configuration-repairs" : "cycle-coverages";
  const [create, setCreate] = useState(cycles.length === 0);
  const [review, setReview] = useState<{ input: Input; impact: Impact }>();
  const impact = review?.impact;
  const period = impact && ("from" in impact
    ? { from: impact.from, to: impact.to }
    : { from: impact.effectiveFrom, to: impact.effectiveTo });
  return (
    <Editor title={title} close={close} submit={review ? "Xác nhận ghi cấu hình" : "Kiểm tra cấu hình"}
      hint={review ? "Hệ thống kiểm tra lại nguồn, phạm vi quyền và điều kiện khóa trước khi ghi." : undefined}
      save={async (values) => {
        if (review) {
          saved(await post<Receipt>(path, { ...review.input, reason: values.reason }));
          return;
        }
        const choice = create ? { newCycle: readCycleRule(values) } : { cycleId: Number(values.cycleId) };
        if (!repairing) checkCycleRange(values.from, values.to);
        const input = repairing
          ? { ...choice, issueId: Number(values.issueId), effectiveTo: values.to }
          : { ...choice, scheduleId: Number(values.scheduleId), from: values.from, to: values.to };
        const impact = await post<Impact>(path + "/preview", input);
        setReview({ input, impact });
      }}>
      <fieldset className="wide ws-cycle-group" disabled={!!review}>
        <legend>Phạm vi áp dụng</legend>
        {repairing ? (
          <label className="wide">ID vấn đề thiếu chu kỳ
            <input type="number" name="issueId" min={1} max={Number.MAX_SAFE_INTEGER} required defaultValue={target.issueId} />
          </label>
        ) : (
          <>
            <CycleScheduleField schedules={schedules} name="scheduleId" />
            <label>Từ ngày<DateTimeField name="from" required /></label>
          </>
        )}
        <label>Đến trước ngày<DateTimeField name="to" required /></label>
        <label className="wide">Chu kỳ áp dụng
          <select value={create ? "new" : "existing"} onChange={event => setCreate(event.target.value === "new")}>
            {cycles.length > 0 && <option value="existing">Chu kỳ đã tạo</option>}
            <option value="new">Tạo chu kỳ mới</option>
          </select>
        </label>
        {create ? <CycleRuleFields /> : (
          <label className="wide">Mã chu kỳ đã tạo
            <select name="cycleId" required defaultValue={target.mode === "coverage" ? target.cycleId ?? "" : ""}>
              <option value="">Chọn chu kỳ</option>
              {cycles.map(cycle => <option key={cycle.id} value={cycle.id}>
                {cycle.code} · v{cycle.revisionNo} · #{cycle.id}
              </option>)}
            </select>
          </label>
        )}
      </fieldset>
      {impact && period && (
        <section className="wide ws-note ws-cycle-impact" aria-label="Kết quả kiểm tra cấu hình" aria-live="polite">
          <h3>Kiểm tra đạt · Chưa ghi</h3>
          <p>Lịch #{impact.scheduleId} · {impact.createsCycle ? "Tạo chu kỳ mới" : "Chu kỳ #" + impact.cycleId}
            {" · "}{impact.existingInclusion ? "Dùng phạm vi hiện có" : "Bổ sung phạm vi áp dụng"}</p>
          <p>Từ {date(period.from)} đến trước {date(period.to)}</p>
          <p>{impact.affectedAssignments.length} phân công trong phạm vi</p>
          <ul>{impact.affectedAssignments.map(assignment => (
            <li key={assignment.assignmentId}>Phân công #{assignment.assignmentId} · Nhân viên #{assignment.employeeId}
              {" · "}{date(assignment.effectiveFrom)} đến trước {date(assignment.effectiveTo)}</li>
          ))}</ul>
          {impact.sourceSettings.map(source => (
            <p key={source.effectiveFrom}>
              Thiết lập #{source.settingsId} · {source.timezone} · {date(source.effectiveFrom)} đến trước {date(source.effectiveTo)}
            </p>
          ))}
          <button type="button" className="text-button" onClick={() => setReview(undefined)}>Sửa thông tin kiểm tra</button>
        </section>
      )}
    </Editor>
  );
}
