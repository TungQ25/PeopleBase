import { useState } from "react";
import { Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { date, label } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "./Command";
import type { PeriodProps } from "./Periods";
import type { Period } from "./periodRules";

type History = {
  period: Period;
  versions: {
    periodVersionId: number;
    versionNo: number;
    sealed: boolean;
    reviewedById: number;
    reviewedAt: string;
    finalizedById: number | null;
    finalizedAt: string | null;
  }[];
  reopens: {
    versionNo: number;
    reopenedById: number;
    reopenedAt: string;
    reason: string;
  }[];
  events: {
    action: string;
    occurredAt: string;
    actorId: number;
    reason: string;
    periodVersionId: number | null;
  }[];
};
const names: Record<string, string> = {
  ATTENDANCE_PERIOD_CREATED: "Tạo kỳ",
  ATTENDANCE_PERIOD_REVIEW_STARTED: "Rà soát",
  ATTENDANCE_PERIOD_FINALIZED: "Chốt kỳ",
  ATTENDANCE_PERIOD_REOPENED: "Mở lại kỳ",
  ATTENDANCE_PERIOD_RECONCILIATION_QUEUED: "Yêu cầu tính lại",
};
export function PeriodHistory({ p, done }: PeriodProps) {
  const { can } = useAuth();
  const [mode, set] = useState<"history" | "reopen">();
  const close = () => set(undefined);
  const path = "/api/attendance/periods/" + p.id;
  const { data, state } = useData<History>(
    mode === "history" ? path + "/history" : null,
  );
  const allowed =
    p.state === "FINALIZED" && can("attendance.reopen_period", nonSelfScopes);
  return (
    <div className="ws-tools">
      <button className="text-button" onClick={() => set("history")}>
        Lịch sử phiên bản
      </button>
      {allowed && (
        <button
          className="button button-secondary"
          onClick={() => set("reopen")}
        >
          Mở lại kỳ
        </button>
      )}
      {allowed && mode === "reopen" && (
        <Command
          title={"Mở lại kỳ #" + p.id}
          close={close}
          done={done}
          submit={async (_, __, reason) => {
            await post(path + "/reopen", {
              expectedVersion: p.version,
              reason,
            });
            return (
              "Đã mở lại kỳ #" +
              p.id +
              ". Phiên " +
              p.currentFinalizedVersionNo +
              " vẫn được lưu. Cần rà soát lại trước khi chốt."
            );
          }}
        >
          <p>
            {date(p.startDate)} – {date(p.endDate)} · Phiên{" "}
            {p.currentFinalizedVersionNo}
          </p>
          <p>
            Chỉ mở lại khi có căn cứ điều chỉnh. Máy chủ kiểm tra các nguồn đã
            khóa và dữ liệu phụ thuộc trước khi cho sửa công.
          </p>
        </Command>
      )}
      {mode === "history" && (
        <Modal title={"Lịch sử kỳ #" + p.id} onClose={close}>
          <div className="am-detail">
            {state}
            {data && (
              <>
                <h3>
                  {date(p.startDate)} – {date(p.endDate)} ·{" "}
                  {label(data.period.state)}
                </h3>
                {!data.versions.length && <p>Kỳ chưa có phiên rà soát.</p>}
                {data.versions.map((v) => (
                  <section key={v.periodVersionId}>
                    <h3>
                      Phiên {v.versionNo} ·{" "}
                      {v.sealed ? "Đã chốt" : "Đang rà soát"}{" "}
                      {v.sealed &&
                        v.versionNo === data.period.currentFinalizedVersionNo &&
                        data.period.state === "FINALIZED" &&
                        "· Hiện hành"}
                    </h3>
                    <p>
                      Rà soát bởi #{v.reviewedById} · {timestamp(v.reviewedAt)}
                    </p>
                    {v.finalizedAt && (
                      <p>
                        Chốt bởi #{v.finalizedById} · {timestamp(v.finalizedAt)}
                      </p>
                    )}
                    {data.reopens
                      .filter((r) => r.versionNo === v.versionNo)
                      .map((r) => (
                        <p key={r.reopenedAt}>
                          Mở lại bởi #{r.reopenedById} ·{" "}
                          {timestamp(r.reopenedAt)} · {r.reason}
                        </p>
                      ))}
                  </section>
                ))}
                <h3>Nhật ký xử lý</h3>
                {data.events.map((e, i) => (
                  <p key={i}>
                    {timestamp(e.occurredAt)} · {names[e.action] ?? e.action} ·
                    #{e.actorId} · {e.reason}
                  </p>
                ))}
              </>
            )}
          </div>
        </Modal>
      )}
    </div>
  );
}
