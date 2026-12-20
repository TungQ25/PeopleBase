import { Command } from "../attendance/Command";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { post } from "../my-attendance/data";
import { expectedVersion, lockReady } from "./model";
import type { Ready } from "./readiness";
import { useEffect, useRef, useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { date } from "../my-attendance/format";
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
  const historyHeading = useRef<HTMLHeadingElement>(null);
  const returning = useRef(false);
  useEffect(() => {
    if (!selected && returning.current) {
      historyHeading.current?.focus();
      returning.current = false;
    }
  }, [selected]);
  if (h && h.periodId !== ctx.period.id) return <Alert>Kỳ của lịch sử bản chụp không khớp. Hãy tải lại kỳ.</Alert>;
  if (selected) {
    return <Snapshot path={path} ctx={ctx} row={selected} close={() => {
      returning.current = true;
      set(undefined);
    }} />;
  }
  return (
    <section className="pr-periods" aria-label="Bản chụp dữ liệu">
      {state}
      {h && (
        <>
          <h3 tabIndex={-1} ref={historyHeading}>Bản chụp dữ liệu</h3>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Bản chụp đang dùng</dt><dd>{h.currentSnapshotId ? "#" + h.currentSnapshotId : "Chưa có"}</dd></div>
            <div><dt>Phiên mới nhất</dt><dd>{h.latestVersion ?? "—"}</dd></div>
            <div><dt>Khóa đầu vào lần đầu</dt><dd>{h.firstLockedAt ? timestamp(h.firstLockedAt) : "—"}</dd></div>
          </dl>
          {!pages.length && <Lock ctx={ctx} h={h} />}
          {h.historyUnknown && (
            <Alert>Cần đối soát lịch sử khóa trước khi tiếp tục.</Alert>
          )}
          {h.items.length > 0 ? <div className="pr-period-table">
            <TableScroll label="Lịch sử phiên bản chụp">
              <table>
                <thead><tr><th scope="col">Bản chụp / Phiên</th><th scope="col">Trạng thái</th><th scope="col">Thời điểm</th><th scope="col">Thao tác</th></tr></thead>
                <tbody>{h.items.map((s) => <tr key={s.snapshotId}>
                  <th scope="row">#{s.snapshotId} · Phiên {s.version}</th>
                  <td>{s.current ? "Đang dùng" : "Lịch sử"}<small>{s.sealed ? "Đã niêm phong" : "Chưa niêm phong"}</small></td>
                  <td>{timestamp(s.sealedAt ?? s.preparedAt)}<small>{s.sealedAt ? "Niêm phong" : "Chuẩn bị"}</small></td>
                  <td><button type="button" className="text-button" onClick={() => set(s)}
                    aria-label={`Xem bản chụp #${s.snapshotId}, phiên ${s.version}`}>Xem bản chụp</button></td>
                </tr>)}</tbody>
              </table>
            </TableScroll>
          </div> : <EmptyState title="Chưa có bản chụp dữ liệu" description="Nguồn đã khóa sẽ xuất hiện theo từng phiên tại đây." />}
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
                onClick={() => {
                  const cursor = h.nextBeforeVersion;
                  if (cursor != null) page([...pages, cursor]);
                }}
              >
                Trang sau
              </button>
            )}
          </div>
        </>
      )}
    </section>
  );
}

const sourceLabels: Record<string, string> = {
  EMPLOYMENT: "Phân công nhân sự",
  CONTRACT: "Hợp đồng",
  COMPENSATION: "Lương và phụ cấp",
  LEAVE: "Nghỉ phép",
  PAID_OT: "Tăng ca trả lương",
  DEDUCTION: "Thuế TNCN / BH người lao động",
  KPI_BONUS: "Thưởng KPI",
  MANUAL: "Khoản nhập theo nguồn duyệt",
};
const eventLabels: Record<string, string> = {
  PAYROLL_SNAPSHOT_SEAL: "Niêm phong bản chụp",
  PAYROLL_LOCK_INPUT: "Khóa đầu vào",
  PAYROLL_RELOCK_INPUT: "Khóa lại đầu vào",
  PAYROLL_UNLOCK_INPUT: "Mở khóa đầu vào",
};
function Snapshot({
  path,
  ctx,
  row,
  close,
}: {
  path: string;
  ctx: Context;
  row: Version;
  close: () => void;
}) {
  const { state, data } = useData<Detail>(path + "/" + row.version);
  const s = data?.snapshot;
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  const seal = data?.events.find((event) => event.action === "PAYROLL_SNAPSHOT_SEAL");
  return (
    <section className="pr-periods" aria-label="Chi tiết phiên bản chụp">
      <div className="ws-tools">
        <button type="button" className="text-button" onClick={close}>Về lịch sử bản chụp</button>
        <h3 tabIndex={-1} ref={heading}>Bản chụp #{row.snapshotId} · Phiên {row.version}</h3>
      </div>
      {state}
      {s &&
        data &&
        (data.periodId !== ctx.period.id ||
        s.version !== row.version ||
        s.snapshotId !== row.snapshotId ? (
          <Alert>Phiên không khớp. Hãy tải lại kỳ.</Alert>
        ) : (
          <>
            <dl className="pr-period-facts pr-source-cards">
              <div><dt>Trạng thái phiên</dt><dd>{s.current ? "Đang dùng" : "Lịch sử"} · {s.sealed ? "Đã niêm phong" : "Chưa niêm phong"}</dd></div>
              <div><dt>Dấu nhận diện bộ dữ liệu</dt><dd>{s.fingerprint ? <code>{s.fingerprint}</code> : "Chưa có dấu nhận diện"}</dd></div>
              <div><dt>Niêm phong bởi / lúc</dt><dd>{seal ? "Tài khoản #" + seal.actorId : "—"}<small>{s.sealedAt ? timestamp(s.sealedAt) : "—"}</small></dd></div>
            </dl>
            <div className="pr-period-table">
              <TableScroll label="Tham chiếu nguồn đã chụp">
                <table>
                  <thead><tr><th scope="col">Nguồn</th><th scope="col">Tham chiếu đã lưu</th><th scope="col">Phạm vi đã chụp</th></tr></thead>
                  <tbody>
                    <tr><th scope="row">Chính sách</th><td>Lương #{s.policyId} · Công #{s.workCreditPolicyId} · Căn cứ OT #{s.overtimeBasisPolicyId}</td>
                      <td>Định dạng bản chụp {s.formatVersion ?? "—"}</td></tr>
                    {data.sources.map((source) => <tr key={source.kind}>
                      <th scope="row">{sourceLabels[source.kind] ?? source.kind}</th>
                      <td>Theo bản chụp #{s.snapshotId}, phiên {s.version}</td><td>{source.count} tham chiếu</td>
                    </tr>)}
                    {data.attendance.map((source) => <tr key={source.finalizedVersionId}>
                      <th scope="row">Chấm công · Kỳ #{source.attendancePeriodId}</th>
                      <td>Phiên {source.version} (#{source.finalizedVersionId})</td><td>{source.employeeDays} ngày nhân viên</td>
                    </tr>)}
                  </tbody>
                </table>
              </TableScroll>
            </div>
            {!data.attendance.length && <Alert type="info">Bản chụp này chưa có tham chiếu phiên công đã chốt.</Alert>}
            <Alert type="info">
              Phạm vi kỳ {date(ctx.period.startDate)} – {date(ctx.period.endDate)} · {s.dayCount ?? "—"} ngày nhân viên
              · {s.referenceCount ?? "—"} tham chiếu. Các phiên công được đối chiếu theo ngày thuộc kỳ lương.
            </Alert>
            {data.events.length > 0 && <details>
              <summary>Lịch sử thao tác bản chụp</summary>
              <ul>{data.events.map((event, i) => <li key={i}>
                {timestamp(event.occurredAt)} · {eventLabels[event.action] ?? event.action} · Tài khoản #{event.actorId}
              </li>)}</ul>
            </details>}
          </>
        ))}
    </section>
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
  const disabled = lock && (!data || data.periodId !== ctx.period.id || data.scope !== "ORGANIZATION" || !lockReady(data));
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
