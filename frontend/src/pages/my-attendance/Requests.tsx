import { useRef, useState } from "react";
import { Alert, EmptyState, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { date, label, nextDate, range } from "./format";
import { message, post, root, useData } from "./data";
import { DeviceCommand, type Change } from "./Devices";

const names = {
  MISSING_ATTENDANCE: "Bổ sung chấm công",
  DEVICE_CHANGE: "Đổi thiết bị",
};
type Kind = keyof typeof names;
type Entry = {
  requestId: number;
  type: Kind;
  workDate: string | null;
  slot: string | null;
  eventType: string | null;
  createdAt: string;
  submittedAt: string | null;
  status: string;
  version: number;
  applied: boolean;
  canWithdraw: boolean;
  canSubmit: boolean;
  canCancel: boolean;
};
type List = {
  availableTypes: Kind[];
  requests: { total: number; items: Entry[] };
};
type Event = { action: string; occurredAt: string; reason: string | null };
type DeviceDetail = {
  request: Change;
  reason: string;
  events: Event[];
  decision: { action: string; reason: string } | null;
  appliedAt: string | null;
};
type MissingDetail = {
  request: { proposedEventAt: string; version: number };
  reason: string;
  logId: number | null;
};
type Props = { today: string; revision: number; saved: (text: string) => void };
const events: Record<string, string> = {
  RECEIVED: "Tiếp nhận",
  SUBMITTED: "Gửi đơn",
  APPROVE: "Duyệt",
  REJECT: "Từ chối",
  APPLIED: "Áp dụng",
  WITHDRAWN: "Rút đơn",
  DEVICE_CHANGE_DRAFT: "Tạo nháp",
  DEVICE_CHANGE_SUBMIT: "Gửi đơn",
  DEVICE_CHANGE_CANCEL: "Hủy đơn",
  DEVICE_CHANGE_APPROVE: "Duyệt",
  DEVICE_CHANGE_REJECT: "Từ chối",
};
function outcome(row: Entry) {
  if (row.applied) return "Đã áp dụng";
  if (row.status === "APPROVED") return "Đã duyệt, chưa áp dụng";
  return "Chưa áp dụng";
}
export function Requests({ today, revision, saved }: Props) {
  const [filters, set] = useState({
    from: nextDate(today, -30),
    to: nextDate(today),
    type: "ALL",
    status: "",
  });
  const [page, go] = useState(0),
    [selected, open] = useState<Entry>(),
    [error, fail] = useState("");
  const query = new URLSearchParams({
    ...filters,
    page: String(page),
    size: "10",
  });
  if (!filters.status) query.delete("status");
  const { data, state } = useData<List>(root + "requests?" + query, revision);
  const rows = data?.requests;
  return (
    <section className="panel ma-panel ma-history ma-requests">
      <h2>Lịch sử đơn</h2>
      <p>Đơn bổ sung chấm công và yêu cầu đổi thiết bị của bạn.</p>
      <form
        className="ma-toolbar"
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget);
          try {
            set({
              ...range(String(f.get("from")), String(f.get("last"))),
              type: String(f.get("type")),
              status: String(f.get("status")),
            });
            go(0);
            fail("");
          } catch (err) {
            fail(message(err));
          }
        }}
      >
        <select
          aria-label="Loại đơn"
          name="type"
          value={filters.type}
          onChange={(e) => {
            set({ ...filters, type: e.target.value });
            go(0);
          }}
        >
          <option value="ALL">Tất cả loại đơn</option>
          {Object.entries(names).map(([k, v]) => (
            <option
              key={k}
              value={k}
              disabled={!!data && !data.availableTypes.includes(k as Kind)}
            >
              {v}
            </option>
          ))}
        </select>
        <select
          aria-label="Trạng thái"
          name="status"
          value={filters.status}
          onChange={(e) => {
            set({ ...filters, status: e.target.value });
            go(0);
          }}
        >
          <option value="">Tất cả trạng thái</option>
          {["DRAFT", "PENDING", "APPROVED", "REJECTED", "CANCELLED"].map(
            (k) => (
              <option key={k} value={k}>
                {label(k)}
              </option>
            ),
          )}
        </select>
        <details className="ma-dates">
          <summary>
            Ngày tạo · {date(filters.from)} – {date(nextDate(filters.to, -1))}
          </summary>
          <div className="ma-toolbar">
            {" "}
            <label>
              Tạo từ ngày
              <DateTimeField name="from" defaultValue={filters.from} required />
            </label>
            <label>
              Đến hết ngày
              <DateTimeField
                name="last"
                defaultValue={nextDate(filters.to, -1)}
                required
              />
            </label>
            <button className="button button-primary">Lọc đơn</button>
          </div>
        </details>{" "}
      </form>
      {error && <Alert>{error}</Alert>}
      {state ??
        (rows && (
          <>
            {rows.items.length ? (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      {[
                        "Mã đơn",
                        "Loại đơn / Ngày công",
                        "Thời điểm tạo",
                        "Phê duyệt",
                        "Áp dụng",
                        "Chi tiết",
                      ].map((h) => (
                        <th key={h}>{h}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {rows.items.map((r) => (
                      <tr key={r.requestId}>
                        <td data-label="Mã đơn">
                          <strong>#{r.requestId}</strong>
                        </td>
                        <td data-label="Loại đơn / Ngày công">
                          {names[r.type]}{" "}
                          {r.workDate && " · " + date(r.workDate)}
                          {r.slot && (
                            <small>
                              {label(r.slot)} · {label(r.eventType)}
                            </small>
                          )}
                        </td>
                        <td data-label="Thời điểm tạo">
                          {timestamp(r.createdAt)}
                        </td>
                        <td data-label="Phê duyệt">{label(r.status)}</td>
                        <td data-label="Áp dụng">{outcome(r)}</td>
                        <td data-label="Chi tiết">
                          <button
                            className="text-button"
                            onClick={() => open(r)}
                          >
                            {r.status === "REJECTED" ? "Xem lý do" : "Chi tiết"}
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <EmptyState
                title="Không có đơn phù hợp"
                description="Thử thay đổi khoảng ngày tạo hoặc bộ lọc."
              />
            )}
            <p>
              Phê duyệt và áp dụng là hai bước riêng. Đơn bổ sung đã duyệt trong
              kỳ đã chốt cần chờ mở lại kỳ trước khi áp dụng.
            </p>
            <div className="ma-toolbar ma-pager">
              <span>
                {rows.total > 0 &&
                  `${page * 10 + 1}–${page * 10 + rows.items.length} / `}
                {rows.total} đơn
              </span>
              <button
                className="button button-secondary"
                disabled={!page}
                onClick={() => go(page - 1)}
              >
                Trước
              </button>
              <button
                className="button button-secondary"
                disabled={(page + 1) * 10 >= rows.total}
                onClick={() => go(page + 1)}
              >
                Sau
              </button>
            </div>
          </>
        ))}
      {selected && (
        <Detail
          row={selected}
          close={() => open(undefined)}
          saved={(text) => {
            open(undefined);
            go(0);
            saved(text);
          }}
        />
      )}
    </section>
  );
}

function Detail({
  row,
  close,
  saved,
}: {
  row: Entry;
  close: () => void;
  saved: Props["saved"];
}) {
  const id = row.requestId;
  const path = root + "missing-requests/" + id;
  const device = row.type === "DEVICE_CHANGE";
  const change = useData<DeviceDetail>(
    device ? root + "device-change-requests/" + id : null,
  );
  const missing = useData<MissingDetail>(device ? null : path);
  const history = useData<{ version: number; events: Event[] }>(
    device ? null : path + "/history",
  );
  const [command, act] = useState(false);
  const [busy, wait] = useState(false),
    [error, fail] = useState("");
  const pending = useRef<{ reason: string; key: string } | null>(null),
    lock = useRef(false);
  const detail = change.data ?? missing.data;
  const timeline = change.data?.events ?? history.data?.events;
  const stale =
    detail?.request.version !== row.version ||
    (!device && history.data?.version !== row.version);
  const rejection =
    change.data?.decision?.reason ??
    timeline?.find((e) => e.action === "REJECT" || e.action === "REJECTED")
      ?.reason;
  if (command && change.data)
    return (
      <DeviceCommand change={change.data.request} saved={saved} close={close} />
    );
  return (
    <Modal
      title={names[row.type] + " #" + id}
      containerClassName="ma-dialog ma-form"
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <div className="ma-request">
        {change.state ??
          missing.state ??
          history.state ??
          (stale ? (
            <Alert>
              Đơn đã thay đổi. Đóng hộp thoại và lọc lại để lấy trạng thái mới.
            </Alert>
          ) : (
            <>
              <dl className="ma-detail">
                <dt>Trạng thái</dt>
                <dd>
                  {label(row.status)} · {outcome(row)}
                </dd>
                <dt>Thời điểm gửi</dt>
                <dd>
                  {row.submittedAt ? timestamp(row.submittedAt) : "Chưa gửi"}
                </dd>
                {missing.data && (
                  <>
                    <dt>{label(row.eventType)}</dt>
                    <dd>
                      {timestamp(missing.data.request.proposedEventAt)} ·{" "}
                      {label(row.slot)}
                    </dd>
                  </>
                )}
                {change.data && (
                  <>
                    <dt>Thiết bị</dt>
                    <dd>
                      {change.data.request.oldDeviceId
                        ? "#" + change.data.request.oldDeviceId + " → "
                        : "Đăng ký lần đầu · "}
                      #{change.data.request.newDeviceId}
                    </dd>
                  </>
                )}
                <dt>Lý do đề nghị</dt>
                <dd>{detail?.reason}</dd>
                {change.data?.appliedAt && (
                  <>
                    <dt>Đã áp dụng lúc</dt>
                    <dd>{timestamp(change.data.appliedAt)}</dd>
                  </>
                )}
                {missing.data?.logId && (
                  <>
                    <dt>Lượt đã ghi</dt>
                    <dd>#{missing.data.logId}</dd>
                  </>
                )}
              </dl>
              {row.status === "REJECTED" && (
                <Alert type="warning">
                  Lý do từ chối: {rejection || "Chưa có thông tin"}
                </Alert>
              )}
              <h3>Lịch sử xử lý</h3>
              {timeline?.map((e, i) => (
                <div key={i} className="ma-shift">
                  <strong>{events[e.action] ?? label(e.action)}</strong> ·{" "}
                  {timestamp(e.occurredAt)}
                  {e.reason && <p>{e.reason}</p>}
                </div>
              ))}
              {(row.canSubmit || row.canCancel) && (
                <button
                  className="button button-secondary"
                  onClick={() => act(true)}
                >
                  {row.canSubmit ? "Gửi hoặc hủy đơn" : "Hủy đơn"}
                </button>
              )}
              {row.canWithdraw &&
                (!command ? (
                  <button
                    className="button button-secondary"
                    onClick={() => act(true)}
                  >
                    Rút đơn
                  </button>
                ) : (
                  <form
                    onSubmit={async (e) => {
                      e.preventDefault();
                      if (lock.current) return;
                      const reason = String(
                        new FormData(e.currentTarget).get("reason"),
                      ).trim();
                      if (!reason) {
                        fail("Cần nhập lý do rút đơn.");
                        return;
                      }
                      if (pending.current?.reason !== reason)
                        pending.current = { reason, key: crypto.randomUUID() };
                      lock.current = true;
                      wait(true);
                      fail("");
                      try {
                        await post(
                          "/api/attendance/missing-requests/" +
                            id +
                            "/workflow",
                          {
                            requestKey: pending.current.key,
                            expectedVersion: row.version,
                            operation: "WITHDRAW",
                            reason,
                          },
                        );
                        saved("Đã rút đơn #" + id);
                      } catch (err) {
                        fail(message(err));
                      } finally {
                        lock.current = false;
                        wait(false);
                      }
                    }}
                  >
                    <label>
                      Lý do rút đơn
                      <textarea
                        name="reason"
                        required
                        maxLength={2000}
                        disabled={busy}
                      />
                    </label>
                    {error && <Alert>{error}</Alert>}
                    <button className="button button-primary" disabled={busy}>
                      Xác nhận rút đơn
                    </button>
                  </form>
                ))}
            </>
          ))}
        <footer>
          <button
            className="button button-secondary"
            onClick={close}
            disabled={busy}
          >
            Đóng
          </button>
        </footer>
      </div>
    </Modal>
  );
}
