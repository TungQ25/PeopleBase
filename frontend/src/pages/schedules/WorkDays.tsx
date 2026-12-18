import { DateTimeField } from "../../components/DateTimeField";
import { Corrections } from "./Corrections";
import { useState } from "react";
import { request, errorMessage } from "../../api/client";
import { useAuth } from "../../context/AuthContext";
import { Alert, LoadingState } from "../../components/Common";
import { EmployeePicker } from "./EmployeePicker";
import { root, post, date, slots, type Slot } from "./data";
import { Table, Editor } from "./common";

import { rangeForApi, diagnostics } from "./dates";
export type WorkDay = {
  workDate: string;
  patternContext: string;
  contexts: string[];
  scheduleId: number | null;
  cycle: { cycleId: number; inclusionId: number; effectiveFrom: string; effectiveTo: string | null } | null;
  configurationIssues: { id: number; state: string; blocking: boolean }[];
  pendingCorrectionIssueIds: number[];
  calendar: { id: number; type: string } | null;
  candidates: {
    slot: Slot;
    shiftId: number;
    revision: { startTime: string; endTime: string } | null;
  }[];
  storedShifts: {
    id: number;
    slot: Slot;
    matchesPreviewSources: boolean | null;
  }[];
  diagnostics: { code: string }[];
  sourceCorrectionId: number | null;
  sourceRevisionNo: number;
};
type Projection = { days: WorkDay[]; businessDate: string };
type Generated = { shifts: { created: boolean }[] };
type RepairIssue = (issueId: number) => void;
export function WorkDays({ employeeId, repairIssue }: { employeeId?: number; repairIssue?: RepairIssue }) {
  if (employeeId !== undefined) return <Days key={employeeId} id={employeeId} repairIssue={repairIssue} />;
  return <EmployeePicker>{(id) => <Days id={id} repairIssue={repairIssue} />}</EmployeePicker>;
}
function Days({ id, repairIssue }: { id: number; repairIssue?: RepairIssue }) {
  const { can } = useAuth();
  const path = "employees/" + id + "/scheduled-shifts";
  const preview = can("attendance.preview_schedule", ["ORGANIZATION"]),
    view = can("attendance.view_schedule_source", [
      "TEAM",
      "DEPARTMENT",
      "ORGANIZATION",
    ]);
  const [result, display] = useState<{
    projection: Projection;
    trial: boolean;
  }>();
  const [busy, wait] = useState(false),
    [error, fail] = useState(""),
    [notice, message] = useState("");
  const [from, start] = useState(""),
    [last, end] = useState(""),
    [generate, confirm] = useState(false);
  function reset() {
    display(undefined);
    fail("");
    message("");
  }
  async function load(trial: boolean) {
    reset();
    wait(true);
    try {
      const period = rangeForApi(from, last);
      const projection = trial
        ? await post<Projection>(path + "/preview", period)
        : await request<Projection>(
            root + path + "/effective?" + new URLSearchParams(period),
          );
      display({ trial, projection });
    } catch (e) {
      fail(errorMessage(e));
    } finally {
      wait(false);
    }
  }
  const days = result?.projection.days ?? [];
  const count = days.reduce((n, d) => n + d.candidates.length, 0);
  const blocked = days.some(
    (d) => d.diagnostics.length || d.sourceCorrectionId,
  );
  const canGenerate = result?.trial && can("attendance.generate_schedule", ["ORGANIZATION"]);
  return (
    <>
      <div className="ws-tools">
        <label>
          Từ ngày
          <DateTimeField
            name="from"
            kind="date"
            required
            disabled={busy}
            onValue={(value) => {
              reset();
              start(value);
            }}
          />
        </label>
        <label>
          Đến hết ngày
          <DateTimeField
            name="last"
            kind="date"
            required
            disabled={busy}
            onValue={(value) => {
              reset();
              end(value);
            }}
          />
        </label>
        {preview && (
          <button
            className="button button-primary"
            disabled={busy || !from || !last}
            onClick={() => load(true)}
          >
            Xem trước
          </button>
        )}
        {view && (
          <button
            className="button button-secondary"
            disabled={busy || !from || !last}
            onClick={() => load(false)}
          >
            Lịch hiệu lực
          </button>
        )}
      </div>
      {busy && <LoadingState label="Đang kiểm tra lịch…" />}
      {error && <Alert>{error}</Alert>}
      {notice && <Alert type="success">{notice}</Alert>}
      {result && (
        <>
          <div className="ws-bar">
            <h2>
              {result.trial
                ? "Bản xem trước · Chưa ghi"
                : "Nguồn lịch hiệu lực"}
            </h2>
            {canGenerate && (
              <button
                disabled={blocked || !count}
                className="button button-primary"
                onClick={() => confirm(true)}
              >
                Sinh lịch
              </button>
            )}
          </div>
          <p className="ws-note">
            {days.length} ngày · {count} ca theo nguồn ·{" "}
            {days.reduce((n, d) => n + d.storedShifts.length, 0)} ca gốc đã lưu.
            Ngày nghỉ vẫn giữ ca theo lịch để đối chiếu.
          </p>
          {blocked && (
            <Alert type="warning">
              Có vấn đề nguồn hoặc ngày đã hiệu chỉnh. Kiểm tra chi tiết từng
              ngày trước khi tiếp tục.
            </Alert>
          )}
          <Table
            label="Lịch theo ngày của nhân viên"
            heads={[
              "Ngày",
              "Nguồn",
              "Ca theo nguồn",
              "Ca gốc đã lưu",
              "Cảnh báo",
              ...(result.trial ? [] : ["Thao tác"]),
            ]}
            rows={days.map((d) => (
              <tr key={d.workDate}>
                <td>
                  {date(d.workDate)}
                  <small>
                    {diagnostics[d.patternContext] ?? d.patternContext}
                  </small>
                </td>
                <td>
                  {d.calendar
                    ? (diagnostics[d.calendar.type] ?? d.calendar.type)
                    : d.contexts.map((c) => diagnostics[c] ?? c).join(", ") ||
                      "—"}
                  <small>
                    {d.scheduleId && "Lịch #" + d.scheduleId}{" "}
                    {d.sourceCorrectionId &&
                      " · Hiệu chỉnh v" + d.sourceRevisionNo}
                  </small>
                  {d.cycle && (
                    <small>Chu kỳ #{d.cycle.cycleId} · Phạm vi #{d.cycle.inclusionId}<br />
                      {date(d.cycle.effectiveFrom)} · {d.cycle.effectiveTo
                        ? "Đến trước " + date(d.cycle.effectiveTo) : "Không giới hạn"}</small>
                  )}
                </td>
                <td>
                  {d.candidates.length
                    ? d.candidates.map((c) => (
                        <div key={c.slot}>
                          {slots[c.slot]} ·{" "}
                          {c.revision
                            ? c.revision.startTime.slice(0, 5) +
                              " – " +
                              c.revision.endTime.slice(0, 5)
                            : "Thiếu phiên bản"}
                        </div>
                      ))
                    : "—"}
                </td>
                <td>
                  {d.storedShifts.map((s) => (
                    <div key={s.id}>
                      {slots[s.slot]} #{s.id}
                      {s.matchesPreviewSources === false ? " · Khác nguồn" : ""}
                    </div>
                  ))}
                  {!d.storedShifts.length && "—"}
                </td>
                <td>
                  {d.diagnostics.map((x, i) => (
                    <div key={i}>{diagnostics[x.code] ?? x.code}</div>
                  ))}
                  {d.configurationIssues.filter(issue => issue.blocking && issue.state === "OPEN").map(issue => (
                    <div key={issue.id}>
                      Vấn đề chu kỳ #{issue.id}
                      {repairIssue && !result.trial && <button type="button" className="text-button"
                        onClick={() => repairIssue(issue.id)}>Xử lý #{issue.id}</button>}
                    </div>
                  ))}
                  {d.pendingCorrectionIssueIds.length > 0 && <small>
                    Vấn đề nguồn cần đối soát {d.pendingCorrectionIssueIds.map(id => "#" + id).join(", ")}
                  </small>}
                  {!d.diagnostics.length && "—"}
                </td>
                {!result.trial && (
                  <td>
                    <Corrections
                      path={path}
                      day={d}
                      canReconcileDate={d.workDate <= result.projection.businessDate}
                      done={async (msg) => {
                        await load(false);
                        message(msg);
                      }}
                    />
                  </td>
                )}
              </tr>
            ))}
          />
        </>
      )}
      {generate && (
        <Editor
          title="Sinh lịch chính thức"
          submit="Xác nhận sinh lịch"
          close={() => confirm(false)}
          save={async (v) => {
            const r = await post<Generated>(path + "/generate", {
              ...rangeForApi(from, last),
              reason: v.reason,
            });
            const created = r.shifts.filter((s) => s.created).length;
            confirm(false);
            display(undefined);
            message(
              "Đã tạo " +
                created +
                " ca, giữ nguyên " +
                (r.shifts.length - created) +
                " ca. Hãy tải lại lịch để kiểm tra.",
            );
          }}
        >
          <p className="wide">
            Nhân viên #{id} · {date(from)} – {date(last)} · {count} ca theo
            nguồn. Hệ thống sẽ kiểm tra lại dữ liệu và ghi lịch chính thức.
          </p>
        </Editor>
      )}
    </>
  );
}
