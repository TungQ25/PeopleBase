import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import type { Context } from "./model";
type Version = {
  snapshotId: number;
  version: number;
  current: boolean;
  sealed: boolean;
  preparedAt: string;
  sealedAt: string | null;
  policyId: number;
  workCreditPolicyId: number;
  overtimeBasisPolicyId: number;
  formatVersion: number | null;
  fingerprint: string | null;
  referenceCount: number | null;
  dayCount: number | null;
};
type History = {
  periodId: number;
  status: string;
  historyUnknown: boolean;
  latestVersion: number | null;
  currentSnapshotId: number | null;
  firstLockedAt: string | null;
  items: Version[];
  nextBeforeVersion: number | null;
};
type Detail = {
  periodId: number;
  snapshot: Version;
  sources: { kind: string; count: number }[];
  attendance: {
    attendancePeriodId: number;
    finalizedVersionId: number;
    version: number;
    employeeDays: number;
  }[];
  events: { action: string; actorId: number; occurredAt: string }[];
};
export function Snapshots({ ctx }: { ctx: Context }) {
  const [pages, page] = useState<number[]>([]),
    [selected, set] = useState<Version>();
  const path = ctx.path + "/snapshots";
  const { state, data: h } = useData<History>(
    path + (pages.length ? "?beforeVersion=" + pages.at(-1) : ""),
  );
  return (
    <>
      {state}
      {h && (
        <>
          <h3>
            Bản chụp nguồn ·{" "}
            {h.currentSnapshotId
              ? "Đang dùng #" + h.currentSnapshotId
              : "Chưa có bản đang dùng"}
          </h3>
          {h.historyUnknown && (
            <Alert>Cần đối soát lịch sử khóa trước khi tiếp tục.</Alert>
          )}
          {h.firstLockedAt && (
            <p>Khóa lần đầu · {timestamp(h.firstLockedAt)}</p>
          )}
          {!h.items.length && <p>Chưa có bản chụp dữ liệu.</p>}
          {h.items.map((s) => (
            <div className="pr-row" key={s.snapshotId}>
              <strong>
                #{s.snapshotId} · Phiên {s.version}
              </strong>
              <span>
                {s.current ? "Đang dùng" : "Lịch sử"} ·{" "}
                {s.sealed ? "Đã niêm phong" : "Chưa niêm phong"}
              </span>
              <span>{timestamp(s.preparedAt)}</span>
              <button className="text-button" onClick={() => set(s)}>
                Xem bản chụp
              </button>
            </div>
          ))}
          <div className="ws-tools">
            {pages.length > 0 && (
              <button
                className="text-button"
                onClick={() => page(pages.slice(0, -1))}
              >
                Trang trước
              </button>
            )}
            {h.nextBeforeVersion && (
              <button
                className="text-button"
                onClick={() => page([...pages, h.nextBeforeVersion!])}
              >
                Trang sau
              </button>
            )}
          </div>
          {selected && (
            <Snapshot
              path={path}
              period={ctx.period.id}
              row={selected}
              close={() => set(undefined)}
            />
          )}
        </>
      )}
    </>
  );
}
function Snapshot({
  path,
  period,
  row,
  close,
}: {
  path: string;
  period: number;
  row: Version;
  close: () => void;
}) {
  const { state, data } = useData<Detail>(path + "/" + row.version);
  const s = data?.snapshot;
  return (
    <Modal
      title={"Bản chụp #" + row.snapshotId + " · Phiên " + row.version}
      onClose={close}
    >
      {state}
      {s &&
        data &&
        (data.periodId !== period ||
        s.version !== row.version ||
        s.snapshotId !== row.snapshotId ? (
          <Alert>Phiên không khớp. Hãy tải lại kỳ.</Alert>
        ) : (
          <div className="am-detail">
            <strong>
              {s.current ? "Đang dùng" : "Lịch sử"} ·{" "}
              {s.sealedAt
                ? "Niêm phong " + timestamp(s.sealedAt)
                : "Chưa niêm phong"}
            </strong>
            <p>
              Chính sách lương #{s.policyId} · Công #{s.workCreditPolicyId} ·
              Căn cứ OT #{s.overtimeBasisPolicyId}
            </p>
            <p>
              Định dạng {s.formatVersion ?? "—"} · {s.referenceCount ?? "—"}{" "}
              tham chiếu · {s.dayCount ?? "—"} ngày
            </p>
            <code style={{ overflowWrap: "anywhere" }}>
              {s.fingerprint ?? "Chưa có dấu kiểm tra"}
            </code>
            {data.sources.map((x) => (
              <p key={x.kind}>
                {x.kind} · {x.count}
              </p>
            ))}
            {data.attendance.map((x) => (
              <p key={x.finalizedVersionId}>
                Kỳ công #{x.attendancePeriodId} · Phiên {x.version} (#
                {x.finalizedVersionId}) · {x.employeeDays} ngày nhân viên
              </p>
            ))}
            {data.events.map((x, i) => (
              <p key={i}>
                {timestamp(x.occurredAt)} · {x.action} · Tài khoản #{x.actorId}
              </p>
            ))}
          </div>
        ))}
    </Modal>
  );
}
