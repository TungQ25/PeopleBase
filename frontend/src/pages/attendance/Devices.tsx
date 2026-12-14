import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { label } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { Command } from "./Command";
type Change = {
  id: number;
  employeeId: number;
  requesterId: number;
  oldDeviceId: number | null;
  newDeviceId: number;
  status: string;
  version: number;
  submittedAt: string | null;
  decidedAt: string | null;
};
type Review = {
  request: Change;
  reason: string;
  decisionReason: string | null;
  applied: boolean;
};
const root = "/api/attendance/device-change-requests";
export function Devices() {
  const [pages, set] = useState<number[]>([]),
    [id, select] = useState(0),
    [notice, show] = useState(""),
    [revision, refresh] = useState(0);
  const before = pages.at(-1);
  const { data, state } = useData<Change[]>(
    root + "?limit=21" + (before ? "&beforeId=" + before : ""),
    revision,
  );
  return (
    <div className="panel ws-panel">
      <h2>Yêu cầu đổi thiết bị</h2>
      {notice && (
        <Alert type="success" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      {state}
      {data && !data.length && <p>Chưa có yêu cầu trong phạm vi được xem.</p>}
      {data?.slice(0, 20).map((r) => (
        <div className="am-line" key={r.id}>
          <span>
            #{r.id} · Nhân viên #{r.employeeId} ·{" "}
            {r.submittedAt ? timestamp(r.submittedAt) : "Chưa gửi"} ·{" "}
            {label(r.status)}
          </span>
          <button className="text-button" onClick={() => select(r.id)}>
            Xem yêu cầu
          </button>
        </div>
      ))}
      <div className="ws-tools">
        {before && (
          <button
            className="text-button"
            onClick={() => set(pages.slice(0, -1))}
          >
            Trước
          </button>
        )}
        {data && data.length > 20 && (
          <button
            className="text-button"
            onClick={() => set([...pages, data[19].id])}
          >
            Sau
          </button>
        )}
      </div>
      {id > 0 && (
        <DeviceDetail
          id={id}
          close={() => select(0)}
          done={(s) => {
            select(0);
            show(s);
            refresh((n) => n + 1);
          }}
        />
      )}
    </div>
  );
}
function DeviceDetail({
  id,
  close,
  done,
}: {
  id: number;
  close: () => void;
  done: (s: string) => void;
}) {
  const { account } = useAuth();
  const path = root + "/" + id;
  const { data, state } = useData<Review>(path + "/review");
  const [action, set] = useState<"APPROVE" | "REJECT">();
  const r = data?.request;
  const allowed =
    r &&
    r.status === "PENDING" &&
    r.employeeId !== account?.employeeId &&
    r.requesterId !== account?.accountId;
  const approve = action === "APPROVE";
  if (action && allowed)
    return (
      <Command
        title={(approve ? "Duyệt" : "Từ chối") + " yêu cầu #" + id}
        close={() => set(undefined)}
        done={done}
        submit={async (_, requestKey, reason) => {
          const result = await post<Change>(path + "/commands", {
            requestKey,
            expectedVersion: r.version,
            action,
            reason,
          });
          return "Yêu cầu #" + id + " · " + label(result.status);
        }}
      >
        <p>
          Nhân viên #{r.employeeId} · Thiết bị mới #{r.newDeviceId}
        </p>
        <p>
          {approve
            ? "Thiết bị mới sẽ thay thế thiết bị hiện hành."
            : "Giữ nguyên thiết bị hiện hành."}
        </p>
      </Command>
    );
  return (
    <Modal title={"Đổi thiết bị #" + id} onClose={close}>
      <div className="am-detail">
        {state}
        {data && r && (
          <>
            <h3>
              Nhân viên #{r.employeeId} · {label(r.status)}
            </h3>
            <p>
              Thiết bị cũ {r.oldDeviceId ? "#" + r.oldDeviceId : "—"} → Thiết bị
              mới #{r.newDeviceId}
            </p>
            <p>Lý do yêu cầu · {data.reason}</p>
            {r.decidedAt && <p>Quyết định lúc {timestamp(r.decidedAt)}</p>}
            {data.decisionReason && <p>Lý do xử lý · {data.decisionReason}</p>}
            {r.status === "APPROVED" && (
              <p>{data.applied ? "Đã áp dụng" : "Chưa áp dụng"}</p>
            )}
            {allowed && (
              <div className="ws-tools">
                <button
                  className="button button-secondary"
                  onClick={() => set("REJECT")}
                >
                  Từ chối
                </button>
                <button
                  className="button button-primary"
                  onClick={() => set("APPROVE")}
                >
                  Duyệt đổi thiết bị
                </button>
              </div>
            )}
          </>
        )}
      </div>
    </Modal>
  );
}
