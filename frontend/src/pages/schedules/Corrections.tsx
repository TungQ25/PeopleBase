import { timestamp } from "../../utils/localDateTime";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, Modal } from "../../components/Common";
import { root, post, useList, date, slots, type Slot } from "./data";
import { Editor, type Saved } from "./common";

import { ScheduleField } from "./Assignments";
import type { Schedule } from "./Schedules";
import type { WorkDay } from "./WorkDays";
import { rangeForApi } from "./dates";

type Correction = {
  id: number;
  revisionNo: number;
  scheduleId: number;
  reason: string;
  createdAt: string;
  createdById: number;
  invalidations: { id: number; issueState: string; blocking: boolean }[];
  slots: { slot: Slot }[];
};
type Review = {
  id: number;
  correctionId: number;
  revisionNo: number;
  current: boolean;
  actorId: number;
  calculatedAt: string;
  reason: string;
  blockingIssueIds: number[];
  resolvedSourceIssueIds: number[];
  results: {
    slot: Slot;
    requirement: string;
    completion: string;
    presence: string;
  }[];
};
type Props = { path: string; day: WorkDay; canReconcileDate: boolean; done: Saved };
export function Corrections({ path, day, canReconcileDate, done }: Props) {
  const { can } = useAuth();
  const [mode, open] = useState<"correct" | "history" | "review">();
  const source = can("attendance.view_schedule_source", ["ORGANIZATION"]);
  const review = can("attendance.view_schedule_reconciliation", [
    "TEAM",
    "DEPARTMENT",
    "ORGANIZATION",
  ]);
  const catalog = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const choices = useList<Schedule[]>(
    mode === "correct" && catalog ? root + "work-schedules" : null,
  );
  const api = path + "/corrections";
  const query =
    "?" + new URLSearchParams(rangeForApi(day.workDate, day.workDate));
  const history = useList<Correction[]>(
    mode === "history" && source ? root + api + query : null,
  );
  const checks = useList<Review[]>(
    mode === "history" && review
      ? root + api + "/reconciliations" + query
      : null,
  );
  const close = () => open(undefined);
  return (
    <>
      {day.storedShifts.length > 0 &&
        can("attendance.correct_schedule_source", ["ORGANIZATION"]) && (
          <button className="text-button" onClick={() => open("correct")}>
            Hiệu chỉnh
          </button>
        )}
      {(source || review) && (
        <button className="text-button" onClick={() => open("history")}>
          Lịch sử
        </button>
      )}
      {day.sourceCorrectionId && canReconcileDate &&
        can("attendance.reconcile_schedule_source", ["ORGANIZATION"]) && (
          <button className="text-button" onClick={() => open("review")}>
            Đối soát
          </button>
        )}
      {mode === "history" && (
        <Modal
          title={"Lịch sử · " + date(day.workDate)}
          onClose={close}
          containerClassName="ws-dialog"
        >
          <div className="ws-stack">
            {history.state}
            {history.data && !history.data.length && <p>Chưa có hiệu chỉnh.</p>}
            {history.data?.map((h) => (
              <section key={h.id}>
                <strong>
                  v{h.revisionNo} · Lịch #{h.scheduleId} ·{" "}
                  {h.slots.map((s) => slots[s.slot]).join(", ") || "Nghỉ"}
                </strong>
                <p>{h.reason}</p>
                <small>
                  Người ghi #{h.createdById} · {timestamp(h.createdAt)}
                </small>
                {h.invalidations.map((i) => (
                  <p key={i.id}>
                    {i.blocking ? "Đang chặn" : "Trạng thái"} · {i.issueState}
                  </p>
                ))}
              </section>
            ))}
            {checks.state}
            {checks.data && !checks.data.length && (
              <p>Chưa có kết quả đối soát.</p>
            )}
            {checks.data?.map((r) => (
              <section key={r.id}>
                <strong>
                  Đối soát v{r.revisionNo} ·{" "}
                  {r.current ? "Hiện hành" : "Lịch sử"}
                </strong>
                <p>{r.reason}</p>
                <small>Tài khoản #{r.actorId} · {timestamp(r.calculatedAt)}</small>
                {r.results.map((x) => (
                  <p key={x.slot}>
                    {slots[x.slot]} · {x.requirement} · {x.completion} ·{" "}
                    {x.presence}
                  </p>
                ))}
                <small>
                  Đã xử lý {r.resolvedSourceIssueIds.length} · Còn chặn{" "}
                  {r.blockingIssueIds.length}
                </small>
              </section>
            ))}
          </div>
        </Modal>
      )}
      {mode === "correct" && (
        <Editor
          title={"Hiệu chỉnh lịch · " + date(day.workDate)}
          close={close}
          disabled={catalog && !choices.data}
          submit="Ghi hiệu chỉnh"
          save={async (v) => {
            const r = await post<Correction>(api, {
              workDate: day.workDate,
              expectedRevisionNo: day.sourceRevisionNo,
              expectedStoredShiftIds: day.storedShifts.map((s) => s.id),
              replacementScheduleId: Number(v.scheduleId),
              reason: v.reason,
            });
            done(
              "Đã ghi hiệu chỉnh v" +
                r.revisionNo +
                " cho " +
                date(day.workDate) +
                ". Kiểm tra lịch sử và yêu cầu đối soát.",
            );
          }}
        >
          <Alert type="warning">
            Lịch #{day.scheduleId} ·{" "}
            {day.candidates.map((c) => slots[c.slot]).join(", ")}. Thay nguồn
            cho ngày này có thể làm kết quả công cũ cần đối soát.
          </Alert>
          {choices.state}
          {(!catalog || choices.data) && <ScheduleField items={choices.data} />}
        </Editor>
      )}
      {mode === "review" && (
        <Editor
          title={"Đối soát · " + date(day.workDate)}
          close={close}
          submit="Ghi đối soát"
          save={async (v) => {
            const r = await post<Review>(
              api + "/reconcile?workDate=" + day.workDate,
              {
                reason: v.reason,
                expectedCorrectionId: day.sourceCorrectionId,
              },
            );
            done(
              "Đã đối soát v" +
                r.revisionNo +
                ". Số vấn đề còn chặn: " +
                r.blockingIssueIds.length,
            );
          }}
        >
          <p className="wide">
            Tính lại kết quả công theo hiệu chỉnh v{day.sourceRevisionNo} của
            ngày {date(day.workDate)}. Các điều kiện khóa vẫn được kiểm tra khi
            ghi.
          </p>
        </Editor>
      )}
    </>
  );
}
