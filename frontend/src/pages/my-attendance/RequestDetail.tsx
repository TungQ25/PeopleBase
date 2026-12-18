import { useRef, useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert, Modal } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { date, label } from "./format";
import { message, post, root, useData } from "./data";
import type { Change } from "./Devices";

import { applicationText, approvalText, requestTypes, type RequestRow } from "./requestModel";

type Event = { action: string; occurredAt: string; reason: string | null };
type DeviceDetail = {
  request: Change;
  reason: string;
  events: Event[];
  decision: { reason: string | null } | null;
  appliedAt: string | null;
};
type MissingDetail = {
  request: { proposedEventAt: string; version: number; intakeSource: "SELF_SERVICE" | "HR_ON_BEHALF"; receivedAt: string };
  reason: string;
  logId: number | null;
  runId: number | null;
};

const events: Record<string, string> = {
  RECEIVED: "Tiếp nhận",
  SUBMITTED: "Gửi đơn",
  APPROVE: "Duyệt",
  APPROVED: "Duyệt",
  REJECT: "Từ chối",
  REJECTED: "Từ chối",
  APPLIED: "Áp dụng",
  WITHDRAWN: "Rút đơn",
  DEVICE_CHANGE_DRAFT: "Tạo nháp",
  DEVICE_CHANGE_SUBMIT: "Gửi đơn",
  DEVICE_CHANGE_CANCEL: "Hủy đơn đổi thiết bị",
  DEVICE_CHANGE_APPROVE: "Duyệt",
  DEVICE_CHANGE_REJECT: "Từ chối",
};

const actions = {
  WITHDRAW: { title: "Rút đơn", confirm: "Xác nhận rút đơn", done: "Đã rút đơn" },
  CANCEL: { title: "Hủy đơn đổi thiết bị", confirm: "Xác nhận hủy đơn", done: "Đã hủy đơn đổi thiết bị" },
  SUBMIT: { title: "Gửi bản nháp", confirm: "Xác nhận gửi đơn", done: "Đã gửi đơn đổi thiết bị" },
};
type Action = keyof typeof actions;

export function RequestDetail({ row, timezone, close, reload, saved }: {
  row: RequestRow;
  timezone: string;
  close: () => void;
  reload: () => void;
  saved: (text: string) => void;
}) {
  const id = row.requestId;
  const device = row.type === "DEVICE_CHANGE";
  const path = root + "missing-requests/" + id;
  const change = useData<DeviceDetail>(device ? root + "device-change-requests/" + id : null);
  const missing = useData<MissingDetail>(device ? null : path);
  const history = useData<{version: number; events: Event[]}>(device ? null : path + "/history");
  const [action, act] = useState<Action>();
  const [busy, wait] = useState(false);
  const lock = useRef(false);
  const detail = change.data ?? missing.data;
  const timeline = change.data?.events ?? history.data?.events;
  const stale = detail?.request.version !== row.version || (!device && history.data?.version !== row.version);
  const rejection = change.data?.decision?.reason ?? timeline?.find(e => e.action === "REJECT" || e.action === "REJECTED")?.reason;
  const when = (value: string) => timestamp(value, timezone);

  return (
    <Modal title={requestTypes[row.type] + " #" + id} containerClassName="ma-form ma-request-form"
      onClose={() => {if (!lock.current) close();}}>
      <div className="ma-request-fields ma-request-detail">
        {change.state ?? missing.state ?? history.state ?? (stale ? (
          <Alert>Đơn đã thay đổi. <button className="text-button" onClick={reload}>Tải lại danh sách</button></Alert>
        ) : (
          <>
            <dl className="ma-detail">
              <dt>Trạng thái duyệt</dt><dd>{approvalText(row)}</dd>
              <dt>Kết quả áp dụng</dt><dd>{applicationText(row)}</dd>
              <dt>Thời điểm gửi</dt><dd>{row.submittedAt ? when(row.submittedAt) : "Chưa gửi"}</dd>
              {missing.data && (
                <>
                  <dt>Ca đề nghị</dt><dd>{date(row.workDate)} · {label(row.slot)}</dd>
                  <dt>{label(row.eventType)} đề nghị</dt><dd>{when(missing.data.request.proposedEventAt)}</dd>
                  {missing.data.request.intakeSource === "HR_ON_BEHALF" && (
                    <><dt>Tiếp nhận qua nhân sự</dt><dd>{when(missing.data.request.receivedAt)}</dd></>
                  )}
                </>
              )}
              {change.data && (
                <>
                  <dt>Thiết bị lúc tạo đơn</dt>
                  <dd>{change.data.request.oldDeviceId ? "#" + change.data.request.oldDeviceId : "Chưa có"}</dd>
                  <dt>Thiết bị đề nghị</dt><dd>#{change.data.request.newDeviceId}</dd>
                </>
              )}
              <dt>Lý do đề nghị</dt><dd>{detail?.reason}</dd>
              {change.data?.appliedAt && <><dt>Đã áp dụng lúc</dt><dd>{when(change.data.appliedAt)}</dd></>}
              {missing.data?.logId && <><dt>Lượt đã ghi</dt><dd>#{missing.data.logId}</dd></>}
              {missing.data?.runId && <><dt>Lần tính công khi áp dụng</dt><dd>#{missing.data.runId}</dd></>}
            </dl>
            {row.approvalStatus === "REJECTED" && (
              <Alert type="warning">Lý do từ chối · {rejection || "Chưa có thông tin"}</Alert>
            )}
            {timeline && timeline.length > 0 && (
              <>
                <h3>Lịch sử xử lý</h3>
                <ol className="ma-request-events">
                  {timeline.map((event, index) => (
                    <li key={index}>
                      <div><strong>{events[event.action] ?? label(event.action)}</strong>
                        <time dateTime={event.occurredAt}>{when(event.occurredAt)}</time></div>
                      {event.reason && event.reason !== rejection && event.reason !== detail?.reason && <p>{event.reason}</p>}
                    </li>
                  ))}
                </ol>
              </>
            )}
            {action ? (
              <RequestCommand key={action} action={action} row={row} initialReason={action === "SUBMIT" ? detail?.reason : ""}
                cancel={() => act(undefined)} saved={saved} reload={reload}
                submitting={value => {lock.current = value; wait(value);}} />
            ) : (
              <div className="ma-toolbar">
                {row.canWithdraw && <button className="button button-secondary" onClick={() => act("WITHDRAW")}>Rút đơn</button>}
                {row.canSubmit && <button className="button button-secondary" onClick={() => act("SUBMIT")}>Gửi bản nháp</button>}
                {row.canCancel && <button className="button button-secondary" onClick={() => act("CANCEL")}>Hủy đơn đổi thiết bị</button>}
              </div>
            )}
          </>
        ))}
        <footer className="ma-toolbar">
          <button data-cancel className="button button-secondary" onClick={close} disabled={busy}>Đóng</button>
        </footer>
      </div>
    </Modal>
  );
}

function RequestCommand({ action, row, initialReason, cancel, reload, saved, submitting }: {
  action: Action;
  row: RequestRow;
  initialReason?: string;
  cancel: () => void;
  reload: () => void;
  saved: (text: string) => void;
  submitting: (busy: boolean) => void;
}) {
  const [reason, setReason] = useState(initialReason ?? "");
  const [busy, wait] = useState(false);
  const [error, fail] = useState("");
  const [unconfirmed, keepKey] = useState(false);
  const [conflict, markConflict] = useState(false);
  const pending = useRef<{ reason: string; key: string } | null>(null);
  const lock = useRef(false);
  const wording = actions[action];

  return (
    <form className="ma-request-command" onSubmit={async event => {
      event.preventDefault();
      if (lock.current || conflict) return;
      const text = reason.trim();
      if (!text) {fail("Cần nhập lý do."); return;}
      if (pending.current?.reason !== text) pending.current = {reason: text, key: crypto.randomUUID()};
      const body = {requestKey: pending.current.key, expectedVersion: row.version, reason: text};
      lock.current = true;
      wait(true);
      submitting(true);
      fail("");
      try {
        if (action === "WITHDRAW") {
          await post(`/api/attendance/missing-requests/${row.requestId}/workflow`, {...body, operation: action});
        } else {
          await post(`/api/attendance/device-change-requests/${row.requestId}/commands`, {...body, action});
        }
        saved(wording.done + " #" + row.requestId + ".");
      } catch (error) {
        keepKey(error instanceof ApiRequestError && (error.status === 0 || error.status >= 500));
        markConflict(error instanceof ApiRequestError && error.status === 409);
        fail(message(error));
      } finally {
        lock.current = false;
        wait(false);
        submitting(false);
      }
    }}>
      <h3>{wording.title}</h3>
      <label>Lý do<textarea autoFocus required maxLength={2000} rows={2} value={reason} disabled={busy}
        readOnly={unconfirmed || conflict} onChange={e => {setReason(e.target.value); fail("");}} /></label>
      {error && <Alert>{error}{conflict && <> <button type="button" className="text-button" onClick={reload}>Tải lại danh sách</button></>}</Alert>}
      {unconfirmed && <p>Chưa nhận được xác nhận. Gửi lại sẽ dùng cùng mã yêu cầu.</p>}
      <div className="ma-toolbar">
        <button type="button" className="button button-secondary" disabled={busy} onClick={cancel}>Quay lại</button>
        <button className="button button-primary" disabled={busy || conflict}>{busy ? "Đang xử lý…" : wording.confirm}</button>
      </div>
    </form>
  );
}
