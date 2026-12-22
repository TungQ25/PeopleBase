import { Compensatory } from "./Compensatory";
import { Annual } from "./Annual";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { Assignments } from "./Assignments";
import { Policies } from "./Policies";
import { useState } from "react";
import { Alert, PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { request } from "../../api/client";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";
type Type = {
  code: string;
  name: string;
  description: string | null;
  balanceTracking: boolean;
  balanceUnit: string;
  status: string;
};
export default function LeaveBalances() {
  const { can, account } = useAuth();
  const tabs = [
    { name: "Loại nghỉ", permission: "manage_policy" },
    { name: "Chính sách", permission: "manage_policy" },
    { name: "Phân công", permission: "manage_assignment" },
    { name: "Quỹ phép năm", permission: "administer_balance" },
    { name: "Quỹ nghỉ bù", permission: "view_compensatory" },
  ].filter((t) => can("leave." + t.permission, ["ORGANIZATION"]));
  const [tab, set] = useState(""),
    [notice, show] = useState(""),
    [revision, refresh] = useState(0);
  const active = tabs.find((t) => t.name === tab)?.name ?? tabs[0]?.name;
  function done(text: string) {
    show(text);
    refresh((n) => n + 1);
  }
  return (
    <div className="page ws am leave">
      <PageHeader
        title="Loại nghỉ và quỹ phép"
        description="Quản lý chính sách nghỉ và đối chiếu số dư theo nhân viên."
      />
      <nav className="page-tabs" aria-label="Quản lý nghỉ phép">
        {tabs.map((t) => (
          <button
            key={t.name}
            aria-current={t.name === active ? "page" : undefined}
            onClick={() => {
              show("");
              set(t.name);
            }}
          >
            {t.name}
          </button>
        ))}
      </nav>
      {notice && (
        <Alert type="success" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      <section
        key={JSON.stringify([account?.accountId, account?.grants, active])}
      >
        {active === "Chính sách" && (
          <Policies revision={revision} done={done} />
        )}
        {active === "Phân công" && (
          <EmployeePicker>
            {(id) => <Assignments id={id} revision={revision} done={done} />}
          </EmployeePicker>
        )}
        {active === "Quỹ phép năm" && (
          <EmployeePicker>
            {(id) => <Annual id={id} revision={revision} done={done} />}
          </EmployeePicker>
        )}
        {active === "Quỹ nghỉ bù" && (
          <EmployeePicker>
            {(id) => <Compensatory id={id} revision={revision} done={done} />}
          </EmployeePicker>
        )}
        {active === "Loại nghỉ" && <Types revision={revision} done={done} />}
      </section>
    </div>
  );
}
function Types({
  revision,
  done,
}: {
  revision: number;
  done: (s: string) => void;
}) {
  const { data, state } = useData<Type[]>("/api/leave/types", revision);
  const [item, edit] = useState<Type>(),
    [status, set] = useState(""),
    [filter, choose] = useState("");
  const visible = data?.filter((t) => !filter || filter === t.status);
  return (
    <div className="panel ws-panel">
      <div className="ws-tools">
        <h2>Loại nghỉ</h2>
        <label>
          Trạng thái
          <select value={filter} onChange={(e) => choose(e.target.value)}>
            <option value="">Tất cả</option>
            <option value="ACTIVE">Đang dùng</option>
            <option value="INACTIVE">Ngừng dùng</option>
          </select>
        </label>
      </div>
      {state}
      {visible && !visible.length && <p>Không có loại nghỉ phù hợp.</p>}
      {visible?.map((t) => (
        <div key={t.code} className="am-line">
          <span>
            <strong>{t.name}</strong>
            <small>{t.code}</small>
            {t.description}
          </span>
          <span>
            {t.balanceTracking
              ? t.balanceUnit === "DAY"
                ? "Theo dõi theo ngày"
                : "Theo dõi theo phút"
              : "Không theo dõi số dư"}
          </span>
          <b>{t.status === "ACTIVE" ? "Đang dùng" : "Ngừng dùng"}</b>
          <button
            className="text-button"
            onClick={() => {
              edit(t);
              set(t.status);
            }}
          >
            Chỉnh sửa
          </button>
        </div>
      ))}
      {item && (
        <Command
          title={"Chỉnh sửa · " + item.code}
          close={() => edit(undefined)}
          done={done}
          submit={async (f, _, reason) => {
            const name = field(f, "name");
            if (!name) throw new Error("Cần tên loại nghỉ.");
            await request("/api/leave/types/" + encodeURIComponent(item.code), {
              method: "PUT",
              body: JSON.stringify({
                name,
                description: field(f, "description") || null,
                status,
                reason,
              }),
            });
            return "Đã lưu loại nghỉ " + name;
          }}
        >
          <label>
            Tên loại nghỉ
            <input
              name="name"
              maxLength={150}
              defaultValue={item.name}
              required
            />
          </label>
          <label>
            Mô tả
            <textarea
              name="description"
              defaultValue={item.description ?? ""}
              maxLength={2000}
            />
          </label>
          <label>
            Trạng thái
            <select value={status} onChange={(e) => set(e.target.value)}>
              <option value="ACTIVE">Đang dùng</option>
              <option value="INACTIVE">Ngừng dùng</option>
            </select>
          </label>
          {status === "INACTIVE" && item.status === "ACTIVE" && (
            <Alert type="warning">
              Ngừng sử dụng loại nghỉ này ảnh hưởng đến các yêu cầu mới. Kiểm
              tra chính sách đang áp dụng trước khi xác nhận.
            </Alert>
          )}
        </Command>
      )}
    </div>
  );
}
