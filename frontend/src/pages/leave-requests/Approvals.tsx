import { useSearchParams } from "react-router-dom";
import { useState } from "react";
import { PageHeader, Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { types, type Step, type Summary } from "./data";
import { Detail, Requests } from "./Requests";
import { EmployeePicker } from "../schedules/EmployeePicker";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";
type Item = { employeeId: number; request: Summary; step: Step };
export default function Approvals() {
  const { account } = useAuth();
  return (
    <Workspace key={JSON.stringify([account?.accountId, account?.grants])} />
  );
}
function Workspace() {
  const { can } = useAuth();
  const review = [
    "approve_hr",
    "approve_manager",
    "reject",
    "reroute",
    "cancel_approve",
  ].some((k) => can("leave." + k, nonSelfScopes));
  const [tab, set] = useState(review ? "Chờ duyệt" : "Tra cứu"),
    [revision, refresh] = useState(0),
    [notice, show] = useState("");
  const done = (text: string) => {
    show(text);
    refresh((n) => n + 1);
  };
  return (
    <div className="page ws am lr">
      <PageHeader
        title="Duyệt nghỉ phép"
        description="Kiểm tra ca nghỉ, bước xử lý và người được phân công."
      />
      <nav className="page-tabs" aria-label="Duyệt nghỉ phép">
        {[...(review ? ["Chờ duyệt", "Yêu cầu hủy"] : []), "Tra cứu"].map(
          (t) => (
            <button
              key={t}
              aria-current={t === tab ? "page" : undefined}
              onClick={() => {
                show("");
                set(t);
              }}
            >
              {t}
            </button>
          ),
        )}
      </nav>
      {notice && (
        <Alert type="info" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      {tab === "Tra cứu" ? (
        <EmployeePicker>
          {(employee) => (
            <Requests
              employee={employee}
              revision={revision}
              done={done}
              management
            />
          )}
        </EmployeePicker>
      ) : (
        <Queue
          cancellations={tab === "Yêu cầu hủy"}
          key={tab + revision}
          revision={revision}
          done={done}
        />
      )}
    </div>
  );
}
function Queue({
  cancellations,
  revision,
  done,
}: {
  cancellations: boolean;
  revision: number;
  done: (v: string) => void;
}) {
  const [params] = useSearchParams();
  const [pages, turn] = useState<number[]>([]),
    [item, select] = useState<Item>(),
    [mode, set] = useState(!cancellations && params.get("assigned") === "me" ? "mine" : "");
  const cursor = pages.at(-1);
  const { account } = useAuth();
  const { data, state } = useData<{
    items: Item[];
    nextBeforeId: number | null;
  }>(
    "/api/leave/approval-queue?cancellations=" +
      cancellations +
      "&" +
      (cursor ? "beforeId=" + cursor : ""),
    revision,
  );
  const visible = data?.items.filter((i) =>
    mode === "mine"
      ? i.step.assigned === account?.accountId
      : mode === "blocked"
        ? i.step.blocked || (!cancellations && !i.step.assigned)
        : true,
  );
  return (
    <div className="panel ws-panel">
      <div className="ws-tools">
        <label>
          Hiển thị trên trang
          <select value={mode} onChange={(e) => set(e.target.value)}>
            <option value="">Tất cả</option>
            <option value="mine">Giao cho tôi</option>
            <option value="blocked">Vướng định tuyến hoặc bị chặn</option>
          </select>
        </label>
        <button
          className="text-button"
          onClick={() => done("Đã tải lại hàng đợi")}
        >
          Tải lại
        </button>
      </div>
      {state}
      {visible && !visible.length && (
        <p>Không có đơn phù hợp trên trang này.</p>
      )}
      {visible?.map(({ employeeId, request: r, step }, i) => (
        <div className="am-line" key={step.workflowId}>
          <span>
            <strong>
              #{step.workflowId} · Nhân viên #{employeeId}
            </strong>
            <br />
            {types[r.leaveType]} · {r.requestedDays} ngày · {date(r.firstDate)}{" "}
            – {date(r.lastDate)}
          </span>
          <span>
            {step.code === "HR"
              ? "Nhân sự"
              : step.code === "CANCELLATION"
                ? "Duyệt hủy"
                : "Quản lý"}{" "}
            ·{" "}
            {step.assigned
              ? "Tài khoản #" + step.assigned
              : cancellations
                ? "Theo quyền duyệt hủy"
                : "Chưa phân công"}{" "}
            {step.blocked && "· Bị chặn"}
          </span>
          <button className="text-button" onClick={() => select(visible[i])}>
            Chi tiết
          </button>
        </div>
      ))}
      <div className="ws-tools">
        {cursor && (
          <button
            className="text-button"
            onClick={() => turn(pages.slice(0, -1))}
          >
            Trước
          </button>
        )}
        {data?.nextBeforeId && (
          <button
            className="text-button"
            onClick={() => turn([...pages, data.nextBeforeId!])}
          >
            Sau
          </button>
        )}
      </div>
      {item && (
        <Detail
          employee={item.employeeId}
          id={item.request.id}
          management
          revision={revision}
          done={done}
          close={() => select(undefined)}
        />
      )}
    </div>
  );
}
