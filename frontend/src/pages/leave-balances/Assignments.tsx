import { useState } from "react";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useAuth } from "../../context/AuthContext";
import { useData, post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { DateTimeField } from "../../components/DateTimeField";
import { policies, type Policy, type Props } from "./Policies";
export type EmployeeProps = Props & { id: number };
type Assignment = {
  id: number;
  policyId: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  checkStatus: string;
  blockingIssue: string | null;
};
const statuses: Record<string, string> = {
  NOT_REQUIRED: "Không cần xác minh",
  PENDING: "Chờ xác minh",
  VERIFIED: "Đã xác minh",
  BLOCKED: "Bị chặn",
};
export function Assignments({ id, revision, done }: EmployeeProps) {
  const { can } = useAuth();
  const url = "/api/leave/employees/" + id + "/policy-assignments";
  const { data, state } = useData<Assignment[]>(url, revision);
  const directory = can("leave.manage_policy", ["ORGANIZATION"]);
  const list = useData<Policy[]>(directory ? policies : null, revision);
  const [action, set] = useState<{
    title: string;
    row?: Assignment;
    close?: boolean;
  }>();
  return (
    <>
      <div className="ws-tools">
        <h3>Phân công chính sách</h3>
        {data && !data.some((r) => !r.effectiveTo) && (
          <button
            className="button button-primary"
            onClick={() => set({ title: "Gán chính sách" })}
          >
            Gán chính sách
          </button>
        )}
      </div>
      {state}
      {list.state}
      {data && !data.length && <p>Chưa có phân công.</p>}
      {data?.map((r) => (
        <div key={r.id} className="am-line">
          <span>
            <strong>
              {list.data?.find((p) => p.id === r.policyId)?.code} · Chính sách #
              {r.policyId}
            </strong>
            <small>
              {date(r.effectiveFrom)}{" "}
              {r.effectiveTo ? "đến trước " + date(r.effectiveTo) : "trở đi"}
            </small>
            {statuses[r.checkStatus] ?? r.checkStatus} {r.blockingIssue}
          </span>
          {!r.effectiveTo && (
            <>
              {["NOT_REQUIRED", "VERIFIED"].includes(r.checkStatus) && (
                <button
                  className="text-button"
                  onClick={() => set({ title: "Thay chính sách", row: r })}
                >
                  Thay chính sách
                </button>
              )}
              <button
                className="text-button"
                onClick={() => set({ title: "Ngừng gán", row: r, close: true })}
              >
                Ngừng gán
              </button>
            </>
          )}
        </div>
      ))}
      {action && (
        <Command
          title={action.title + " · Nhân viên #" + id}
          close={() => set(undefined)}
          done={done}
          submit={async (f, _, reason) => {
            const day = field(f, "day");
            if (action.row && day <= action.row.effectiveFrom)
              throw new Error("Ngày mới phải sau ngày bắt đầu phân công cũ.");
            if (action.close && action.row)
              await post(url + "/" + action.row.id + "/close", {
                reason,
                effectiveTo: day,
              });
            else
              await post(url, {
                reason,
                effectiveFrom: day,
                policyId: Number(field(f, "policy")),
                replacesAssignmentId: action.row?.id,
              });
            return action.title + " thành công · Nhân viên #" + id;
          }}
        >
          {action.row && (
            <p>
              Chính sách #{action.row.policyId} kết thúc trước ngày đã chọn.
            </p>
          )}
          {!action.close && (
            <label>
              Chính sách
              {directory ? (
                <select name="policy" required>
                  <option value="">Chọn chính sách</option>
                  {list.data
                    ?.filter(
                      (p) => !p.effectiveTo && p.id !== action.row?.policyId,
                    )
                    .map((p) => (
                      <option value={p.id} key={p.id}>
                        {p.code} · Phiên {p.revisionNo} · Từ{" "}
                        {date(p.effectiveFrom)}
                      </option>
                    ))}
                </select>
              ) : (
                <input
                  name="policy"
                  min="1"
                  required
                  type="number"
                  placeholder="ID chính sách"
                />
              )}
            </label>
          )}
          <label>
            {action.close ? "Đến trước ngày" : "Hiệu lực từ"}
            <DateTimeField name="day" required />
          </label>
        </Command>
      )}
    </>
  );
}
