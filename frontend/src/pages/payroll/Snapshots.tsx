import { Command } from "../attendance/Command";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { post } from "../my-attendance/data";
import { expectedVersion, lockReady } from "./model";
import type { Ready } from "./Sources";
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
          {!pages.length && <Lock ctx={ctx} h={h} />}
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
function Lock({ ctx, h }: { ctx: Context; h: History }) {
  const { can } = useAuth();
  const [open, set] = useState(false);
  const lock = ctx.period.status === "OPEN";
  const allowed =
    (lock || ctx.period.status === "INPUT_LOCKED") &&
    can(
      lock ? "payroll.lock_input" : "payroll.unlock_input",
      organizationScope,
    );
  const version = expectedVersion(ctx.period.id, ctx.period.status, h);
  const { state, data } = useData<Ready>(
    allowed && version !== null && lock ? ctx.path + "/source-readiness" : null,
  );
  if (!allowed) return null;
  if (version === null)
    return (
      <Alert>
        Trạng thái hoặc phiên bản chưa khớp. Tải lại kỳ để đối soát.
      </Alert>
    );
  const title = lock ? "Khóa đầu vào" : "Mở khóa đầu vào";
  const disabled = lock && (!data || !lockReady(data));
  return (
    <div className="pr-box">
      {state}
      {disabled && data && (
        <p>Chưa đủ điều kiện khóa. Mở Nguồn dữ liệu để xem lý do.</p>
      )}
      <div>
        <button
          className="button button-primary"
          disabled={disabled}
          onClick={() => set(true)}
        >
          {title}
        </button>
      </div>
      {open && !disabled && (
        <Command
          title={title + " · " + ctx.period.code}
          close={() => set(false)}
          done={ctx.done}
          submit={async (_, __, reason) => {
            const result = await post<{
              version: number;
              snapshotId: number;
              status: string;
            }>(ctx.path + (lock ? "/input-lock" : "/input-unlock"), {
              expectedVersion: version,
              reason,
            });
            return (
              (lock ? "Đã khóa" : "Đã mở khóa") +
              " · Bản chụp #" +
              result.snapshotId +
              " · Phiên " +
              result.version
            );
          }}
        >
          <p>
            {lock
              ? "Ghi và niêm phong bản chụp nguồn mới cho toàn kỳ. Đầu vào sẽ ngừng nhận chỉnh sửa."
              : "Mở lại để chỉnh đầu vào. Bản chụp cũ được giữ trong lịch sử. Máy chủ kiểm tra kỳ chưa có lần tính lương."}
          </p>
          <p>
            Phiên đối chiếu {version} · {ctx.period.planCode}
          </p>
        </Command>
      )}
    </div>
  );
}
