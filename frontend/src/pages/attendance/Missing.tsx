import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { date, label, proposedInstant } from "../my-attendance/format";
import { useData, post } from "../my-attendance/data";
import { Command } from "./Command";
import { field } from "./field";
import { Pager, type Page, type Context } from "./Management";

const root = "/api/attendance/missing-requests";
type Summary = {
  requestId: number;
  status: string;
  version: number;
  workDate: string;
  scheduledShiftId: number;
  eventType: string;
  proposedEventAt: string;
  receivedAt: string;
  intakeSource: string;
};
type Detail = {
  request: Summary;
  requesterId: number;
  assignedToId: number | null;
  reason: string;
  evidenceAssetId: number | null;
  logId: number | null;
};
type Day = {
  workDate: string;
  sourceCorrectionId: number | null;
  storedShifts: { id: number; slot: string }[];
};
const actions = {
  APPROVE: "Duyệt đơn",
  REJECT: "Từ chối đơn",
  APPLY: "Áp dụng vào công",
  WITHDRAW: "Rút đơn tạo hộ",
};
type Operation = keyof typeof actions;

export function Missing(ctx: Context) {
  const { can, account } = useAuth();
  const [page, turn] = useState(0),
    [status, filter] = useState(""),
    [id, select] = useState(0),
    [create, open] = useState(false);
  const url = root + "/employees/" + ctx.id;
  const list = useData<Page<Summary>>(
    url +
      "?" +
      ctx.period +
      "&page=" +
      page +
      (status ? "&status=" + status : ""),
  );
  return (
    <>
      <div className="ws-tools">
        <label>
          Trạng thái đơn
          <select
            value={status}
            onChange={(e) => {
              filter(e.target.value);
              turn(0);
            }}
          >
            <option value="">Tất cả</option>
            {["PENDING", "APPROVED", "REJECTED", "CANCELLED"].map((s) => (
              <option key={s} value={s}>
                {label(s)}
              </option>
            ))}
          </select>
        </label>
        {account?.employeeId !== ctx.id &&
          can("attendance.create_missing_request", nonSelfScopes) && (
            <button
              className="button button-primary"
              onClick={() => open(true)}
            >
              Tạo hộ
            </button>
          )}
      </div>
      {list.state}
      {list.data && (
        <>
          {!list.data.total && <p>Không có đơn quên công phù hợp.</p>}
          {list.data.items.map((r) => (
            <div className="am-line" key={r.requestId}>
              <span>
                #{r.requestId} · {label(r.eventType)} ·{" "}
                {timestamp(r.proposedEventAt)} · {label(r.status)}
              </span>
              <button
                className="text-button"
                onClick={() => select(r.requestId)}
              >
                Xem đơn
              </button>
            </div>
          ))}
          <Pager data={list.data} page={page} change={turn} />
        </>
      )}
      {id > 0 && (
        <Review ctx={ctx} url={url + "/" + id} close={() => select(0)} />
      )}
      {create && <Create ctx={ctx} url={url} close={() => open(false)} />}
    </>
  );
}
type Props = { ctx: Context; url: string; close: () => void };
function Create({ ctx, url, close }: Props) {
  const { can } = useAuth();
  const preview = can("attendance.view_schedule_source", nonSelfScopes);
  const shifts = useData<{ days: Day[] }>(
    preview ? ctx.base + "/scheduled-shifts/effective?" + ctx.period : null,
  );
  const options =
    shifts.data?.days.flatMap((d) =>
      d.storedShifts.map((s) => ({
        ...s,
        day: d.workDate,
        correction: d.sourceCorrectionId,
      })),
    ) ?? [];
  return (
    <Command
      title={"Tạo hộ nhân viên #" + ctx.id}
      close={close}
      done={ctx.done}
      submit={async (f, requestKey, reason) => {
        const scheduledShiftId = Number(field(f, "shift")),
          source = options.find((s) => s.id === scheduledShiftId);
        if (preview && !source)
          throw new Error("Chọn ca đã sinh trong khoảng đang tra cứu.");
        const proposedEventAt = proposedInstant(
          source?.day ?? field(f, "day"),
          field(f, "clock"),
          "+07:00",
        );
        const receivedAt = proposedInstant(
          field(f, "received"),
          field(f, "hour"),
          "+07:00",
        );
        if (receivedAt < proposedEventAt)
          throw new Error("Thời điểm tiếp nhận không thể trước giờ đề nghị.");
        const r = await post<{ requestId: number }>(url, {
          request: {
            requestKey,
            scheduledShiftId,
            sourceCorrectionId:
              source?.correction ?? (Number(field(f, "source")) || undefined),
            eventType: field(f, "type"),
            proposedEventAt,
            reason,
          },
          receivedAt,
          evidenceAssetId: Number(field(f, "asset")),
        });
        return (
          "Đã tạo hộ đơn #" + r.requestId + ". Người tạo không được tự duyệt."
        );
      }}
    >
      {preview ? (
        <>
          {shifts.state}
          <label>
            Ca đã sinh
            <select name="shift" required>
              <option value="">Chọn ca</option>
              {options.map((s) => (
                <option key={s.id} value={s.id}>
                  {date(s.day)} · {label(s.slot)} · #{s.id}
                </option>
              ))}
            </select>
          </label>
        </>
      ) : (
        <>
          <label>
            ID ca đã sinh
            <input required name="shift" type="number" min="1" />
          </label>
          <label>
            Ngày công
            <DateTimeField name="day" required />
          </label>
          <label>
            ID hiệu chỉnh (nếu có)
            <input name="source" type="number" min="1" />
          </label>
        </>
      )}
      <label>
        Lượt thiếu
        <select name="type">
          <option value="CHECK_IN">Giờ vào</option>
          <option value="CHECK_OUT">Giờ ra</option>
        </select>
      </label>
      <label>
        Giờ đề nghị
        <DateTimeField kind="time" name="clock" required />
      </label>
      <label>
        Ngày tiếp nhận
        <DateTimeField name="received" required />
      </label>
      <label>
        Giờ tiếp nhận
        <DateTimeField name="hour" kind="time" required />
      </label>
      <label>
        ID minh chứng chấm công đã lưu
        <input
          name="asset"
          type="number"
          required
          min="1"
          max={Number.MAX_SAFE_INTEGER}
        />
      </label>
    </Command>
  );
}
function Review({ ctx, url, close }: Props) {
  const { account, can } = useAuth();
  const [op, set] = useState<Operation>();
  const { data, state } = useData<Detail>(url);
  const history = useData<{
    events: { action: string; occurredAt: string; reason: string }[];
  }>(data ? url + "/history" : null);
  const r = data?.request;
  const self = data?.requesterId === account?.accountId;
  const allowed =
    !!data &&
    can("attendance.approve_missing_request", nonSelfScopes) &&
    account?.employeeId !== ctx.id &&
    !self;
  const choices: Operation[] = [];
  if (r?.status === "PENDING") {
    if (
      allowed &&
      (!data?.assignedToId || data.assignedToId === account?.accountId)
    )
      choices.push("APPROVE", "REJECT");
    if (
      self &&
      r.intakeSource === "HR_ON_BEHALF" &&
      can("attendance.create_missing_request", nonSelfScopes)
    )
      choices.push("WITHDRAW");
  }
  if (allowed && r?.status === "APPROVED" && !data?.logId)
    choices.push("APPLY");
  if (op && r && choices.includes(op))
    return (
      <Command
        title={actions[op] + " #" + r.requestId}
        close={() => set(undefined)}
        done={ctx.done}
        submit={async (_, requestKey, reason) => {
          await post(root + "/" + r.requestId + "/workflow", {
            requestKey,
            expectedVersion: r.version,
            operation: op,
            reason,
          });
          return (
            actions[op] +
            " #" +
            r.requestId +
            " thành công." +
            (op === "APPROVE" ? " Mở lại đơn để áp dụng vào công." : "")
          );
        }}
      >
        <p>
          Nhân viên #{ctx.id} · {label(r.eventType)} ·{" "}
          {timestamp(r.proposedEventAt)}
        </p>
        {op === "APPLY" && <p>Thao tác này ghi lượt công chính thức.</p>}
      </Command>
    );
  return (
    <Modal title="Đơn quên chấm công" onClose={close}>
      <div className="am-detail">
        {state}
        {data && r && (
          <>
            <h3>
              #{r.requestId} · {label(r.status)}{" "}
              {r.status === "APPROVED" &&
                (data.logId ? "· Đã áp dụng #" + data.logId : "· Chưa áp dụng")}
            </h3>
            <p>
              Ca #{r.scheduledShiftId} · {label(r.eventType)} ·{" "}
              {timestamp(r.proposedEventAt)}
            </p>
            <p>
              Tiếp nhận {timestamp(r.receivedAt)} ·{" "}
              {r.intakeSource === "HR_ON_BEHALF" ? "Tạo hộ" : "Nhân viên gửi"}
            </p>
            <p>Lý do · {data.reason}</p>
            {data.evidenceAssetId && <p>Minh chứng #{data.evidenceAssetId}</p>}
            <h3>Lịch sử xử lý</h3>
            {history.state}
            {history.data?.events.map((e, i) => (
              <p key={i}>
                {timestamp(e.occurredAt)} ·{" "}
                {actions[e.action as Operation] ?? e.action} · {e.reason}
              </p>
            ))}
            {self && <p>Người tạo không được tự duyệt.</p>}
            <div className="ws-tools">
              {choices.map((o) => (
                <button
                  key={o}
                  className="button button-secondary"
                  onClick={() => set(o)}
                >
                  {actions[o]}
                </button>
              ))}
            </div>
          </>
        )}
      </div>
    </Modal>
  );
}
