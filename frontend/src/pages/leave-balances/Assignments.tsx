import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { AssignmentEditor } from "./AssignmentEditor";
import {
  assignmentStatusLabels, assignmentUrl, employeeLabel, isEffective, issueLabel, policyLabel, timelineStatus,
  type AssignmentAction, type AssignmentRoster, type AssignmentWorkspace,
} from "./assignmentData";
import type { Props } from "./Policies";

export type EmployeeProps = Props & { id: number };

const events: Record<string, string> = {
  LEAVE_POLICY_ASSIGNED: "Phân công",
  LEAVE_POLICY_REPLACED: "Thay thế",
  LEAVE_ASSIGNMENT_CLOSED: "Ngừng áp dụng",
};

export function Assignments({ revision, done }: Props) {
  const { can } = useAuth();
  const directory = can("employee.view");
  const [filters, setFilters] = useState(new URLSearchParams());
  const [page, setPage] = useState(0);
  const [dateKey, resetDate] = useState(0);
  const [employee, select] = useState<number>();
  const [action, edit] = useState<AssignmentAction>();
  const query = new URLSearchParams(filters);
  query.set("page", String(page));
  const roster = useData<AssignmentRoster>(directory ? "/api/leave/policy-assignments?" + query : null, revision);
  const detail = useData<AssignmentWorkspace>(
    employee ? assignmentUrl(employee) + "/workspace" : null, revision,
  );
  const workspace = detail.data;
  const latest = workspace?.timeline[0];
  const current = workspace?.timeline.find(({ assignment }) => isEffective(assignment, workspace.businessDate));
  const canClose = latest && latest === current && latest.assignment.effectiveTo === null &&
    (latest.assignment.checkStatus === "NOT_REQUIRED" || latest.assignment.checkStatus === "VERIFIED");
  const canAssign = workspace?.annualLeaveActive && !workspace.eligibilityIssue &&
    (!latest || latest.assignment.effectiveTo !== null) && workspace.candidates.length > 0;
  const canReplace = canClose && workspace?.annualLeaveActive && !workspace.eligibilityIssue &&
    workspace.candidates.some((policy) => policy.id !== latest.assignment.policyId);

  function clearSelection() {
    select(undefined);
    edit(undefined);
  }

  return (
    <section className="leave-assignments" aria-label="Phân công chính sách phép năm">
      {directory ? (
        <form className="leave-assignment-filters" onSubmit={(event) => {
          event.preventDefault();
          const next = new URLSearchParams();
          for (const [name, value] of new FormData(event.currentTarget)) {
            if (String(value).trim()) next.set(name, String(value).trim());
          }
          setFilters(next);
          setPage(0);
          clearSelection();
        }} onReset={() => {
          setFilters(new URLSearchParams());
          setPage(0);
          resetDate((value) => value + 1);
          clearSelection();
        }}>
          <label>
            Tìm kiếm
            <input name="search" type="search" placeholder="Nhân viên hoặc chính sách" maxLength={150} />
          </label>
          <label>
            Tại ngày
            <DateTimeField key={dateKey} name="effectiveOn" />
          </label>
          <label>
            Trạng thái
            <select name="status">
              <option value="">Tất cả trong phạm vi</option>
              {Object.entries(assignmentStatusLabels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
            </select>
          </label>
          <div className="leave-assignment-filter-actions">
            <button type="submit" className="button button-secondary">Áp dụng bộ lọc</button>
            <button type="reset" className="text-button">Xóa bộ lọc</button>
          </div>
        </form>
      ) : (
        <form className="leave-assignment-toolbar" onSubmit={(event) => {
          event.preventDefault();
          const id = Number(field(new FormData(event.currentTarget), "employee"));
          if (Number.isSafeInteger(id) && id > 0) select(id);
        }}>
          <label>
            ID nhân viên
            <input type="number" name="employee" min="1" step="1" required />
          </label>
          <button type="submit" className="button button-secondary">Tra cứu phân công</button>
        </form>
      )}

      <div className="leave-assignment-toolbar">
        <button type="button" className="button button-primary" disabled={!canAssign && !canReplace}
          onClick={() => edit(canReplace ? { mode: "replace", row: latest } : { mode: "assign" })}>
          {canReplace ? "Thay thế chính sách" : "Phân công chính sách"}
        </button>
        {canClose && (
          <button type="button" className="button button-secondary" onClick={() => edit({ mode: "close", row: latest })}>
            Ngừng áp dụng
          </button>
        )}
        {roster.data && (
          <span>{roster.data.effectiveOn > roster.data.businessDate ? "Dự kiến tại ngày " : "Phân công tại ngày "}
            {date(roster.data.effectiveOn)}</span>
        )}
      </div>

      {roster.state}
      {roster.data && (roster.data.items.length ? (
        <TableScroll className="leave-type-table" label="Danh sách phân công chính sách">
          <table>
            <thead><tr>
              {["Nhân viên", "Chính sách", "Hiệu lực từ", "Trạng thái", "Thao tác"].map((title) => (
                <th key={title} scope="col">{title}</th>
              ))}
            </tr></thead>
            <tbody>
              {roster.data.items.map((item) => (
                <tr key={item.employee.id}>
                  <td><strong>{item.employee.name}</strong><small>{item.employee.code}</small></td>
                  <td>{item.policy ? <>{item.policy.name}<small>{item.policy.code} · Phiên {item.policy.revisionNo}</small></> : "—"}</td>
                  <td>{item.effectiveFrom ? date(item.effectiveFrom) : "—"}</td>
                  <td>{assignmentStatusLabels[item.status]}</td>
                  <td>
                    <button type="button" className="text-button" aria-label={"Xem lịch sử " + employeeLabel(item.employee)}
                      aria-pressed={employee === item.employee.id}
                      onClick={() => select(item.employee.id)}>
                      Xem lịch sử
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      ) : <EmptyState title="Không tìm thấy phân công phù hợp" description="Thử thay đổi từ khóa, ngày tra cứu hoặc trạng thái." />)}
      {roster.data && (page > 0 || roster.data.total > roster.data.size) && (
        <Pagination label="Phân trang phân công"
          onPrevious={page > 0 ? () => { setPage(page - 1); clearSelection(); } : undefined}
          onNext={(page + 1) * roster.data.size < roster.data.total ? () => { setPage(page + 1); clearSelection(); } : undefined}>
          Trang {page + 1} / {Math.max(1, Math.ceil(roster.data.total / roster.data.size))} · {roster.data.total} nhân viên
        </Pagination>
      )}
      {detail.state}
      <section className="panel leave-assignment-history" aria-label="Lịch sử phân công">
        <h2>Lịch sử phân công</h2>
        {workspace ? <History workspace={workspace} /> : !employee && <p>Chọn nhân viên để xem lịch sử và thao tác trên phân công.</p>}
      </section>
      {workspace && action && (
        <AssignmentEditor key={workspace.employee.id} workspace={workspace} action={action}
          minimumStart={latest?.assignment.effectiveTo ?? undefined} close={() => edit(undefined)} done={done} />
      )}
    </section>
  );
}

function History({ workspace }: { workspace: AssignmentWorkspace }) {
  return (
    <>
      <h3>{employeeLabel(workspace.employee)}</h3>
      {workspace.eligibilityIssue && <Alert type="warning">{issueLabel(workspace.eligibilityIssue)}</Alert>}
      {!workspace.annualLeaveActive && <Alert type="warning">Loại phép năm đã ngừng hoạt động.</Alert>}
      {workspace.timeline.length === 0 ? <p>Nhân viên chưa có phân công phép năm.</p> : (
        <TableScroll label="Các lần phân công của nhân viên">
          <table>
            <thead><tr>
              {["Chính sách", "Khoảng hiệu lực", "Trạng thái", "Lý do phân công"].map((title) => (
                <th key={title} scope="col">{title}</th>
              ))}
            </tr></thead>
            <tbody>
              {workspace.timeline.map(({ assignment, policy, assignedAt, reason }) => (
                <tr key={assignment.id}>
                  <td>{policyLabel(policy)}<small>Lần gán #{assignment.id}</small></td>
                  <td>
                    {date(assignment.effectiveFrom)}{assignment.effectiveTo ? " đến trước " + date(assignment.effectiveTo) : " trở đi"}
                  </td>
                  <td>
                    {timelineStatus(assignment, workspace.businessDate)}
                    {assignment.blockingIssue && <small>{issueLabel(assignment.blockingIssue)}</small>}
                  </td>
                  <td className="leave-assignment-reason">{reason}<small>{timestamp(assignedAt)}</small></td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}
      {workspace.events.length > 0 && (
        <details>
          <summary>Nhật ký thao tác</summary>
          <ul className="leave-assignment-events">
            {workspace.events.map((event, index) => (
              <li key={event.assignmentId + "/" + event.action + "/" + index}>
                <strong>{events[event.action] ?? event.action} · Lần gán #{event.assignmentId}</strong>
                <small>{timestamp(event.occurredAt)}{event.actorId ? " · Tài khoản #" + event.actorId : ""}</small>
                <span>{event.reason}</span>
              </li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}
