import { useState } from "react";
import { EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import type { EmployeeDirectory } from "../../types";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { AnnualAccount } from "./AnnualAccount";
import { AnnualInitialize } from "./AnnualDialogs";
import { employeeLabel } from "./assignmentData";
import { days, signedDays, type AnnualRoster, type AnnualSelection } from "./annualData";
import type { Props } from "./Policies";

export function Annual({ revision, done, reconcile }: Props & { reconcile: (selection: AnnualSelection) => void }) {
  const { can } = useAuth();
  const directory = can("employee.view");
  const [filters, setFilters] = useState(new URLSearchParams());
  const [page, turn] = useState(0);
  const [selected, select] = useState<AnnualSelection>();
  const [opening, showOpen] = useState<AnnualSelection | "new">();
  const query = new URLSearchParams(filters);
  query.set("page", String(page));
  const roster = useData<AnnualRoster>(directory && !selected ? "/api/leave/annual-balances?" + query : null, revision);
  const employeeDirectory = useData<Pick<EmployeeDirectory, "units">>(directory && !selected ? "/api/employees?size=1" : null);
  const departments = new Map(employeeDirectory.data?.units.map((unit) => [unit.departmentId, unit.departmentName]));
  const data = roster.data;

  function navigate(selection: AnnualSelection | undefined) {
    select(selection);
    window.scrollTo(0, 0);
  }

  return (
    <>
      {selected ? (
        <AnnualAccount key={selected.id + "/" + selected.start} selection={selected} revision={revision} done={done}
          back={() => navigate(undefined)} initialize={() => showOpen(selected)} reconcile={() => reconcile(selected)} />
      ) : (
        <section className="annual-account" aria-label="Danh sách quỹ phép năm">
          {directory ? (
            <form className="leave-assignment-filters"
              onReset={() => { setFilters(new URLSearchParams()); turn(0); }}
              onSubmit={(event) => {
                event.preventDefault();
                const next = new URLSearchParams();
                for (const [key, value] of new FormData(event.currentTarget)) {
                  if (String(value).trim()) next.set(key, String(value).trim());
                }
                setFilters(next);
                turn(0);
              }}>
              <label>Tìm kiếm<input type="search" name="search" placeholder="Tên hoặc mã nhân viên" maxLength={150} /></label>
              <label>Năm bắt đầu kỳ phép<input type="number" name="year" placeholder="Tất cả năm" min="1" max="9998" step="1" /></label>
              <label>
                Phòng ban hiện tại
                <select name="departmentId">
                  <option value="">Tất cả trong phạm vi</option>
                  {[...departments].map(([id, name]) => <option key={id} value={id}>{name}</option>)}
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
              const form = new FormData(event.currentTarget);
              const id = Number(field(form, "employee"));
              const start = field(form, "start");
              if (Number.isSafeInteger(id) && id > 0 && start) navigate({ id, start });
            }}>
              <label>ID nhân viên<input name="employee" type="number" min="1" step="1" required /></label>
              <label>Ngày đầu năm phép<DateTimeField name="start" required /></label>
              <button type="submit" className="button button-secondary">Tra cứu quỹ</button>
            </form>
          )}
          {employeeDirectory.state}
          <div>
            <button type="button" className="button button-primary" onClick={() => showOpen("new")}>Khởi tạo quỹ phép năm</button>
          </div>
          {roster.state}
          {data && (data.items.length ? (
            <TableScroll className="leave-type-table" label="Các quỹ phép năm đã ghi nhận">
              <table>
                <thead>
                  <tr>
                    {["Nhân viên", "Năm phép", "Tích lũy", "Chuyển sang", "Điều chỉnh", "Đã dùng", "Đang giữ chỗ", "Khả dụng"].map((label) => (
                      <th scope="col" key={label}>{label}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {data.items.map(({ employee, balance }) => (
                    <tr key={balance.entitlementId}>
                      <td>
                        <button type="button" className="text-button annual-person-link"
                          aria-label={"Xem quỹ " + employeeLabel(employee) + " từ " + date(balance.yearStart)}
                          onClick={() => navigate({ id: employee.id, start: balance.yearStart })}>{employee.name}</button>
                        <small>{employee.code}</small>
                      </td>
                      <td>Từ {date(balance.yearStart)}<small>Đến trước {date(balance.nextYearStart)}</small></td>
                      <td>{days(balance.entitled)}</td>
                      <td>{days(balance.carryForward)}</td>
                      <td>{signedDays(balance.adjustment)}</td>
                      <td>{days(balance.used)}</td>
                      <td>{days(balance.pending)}</td>
                      <td><strong>{days(balance.available)}</strong></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </TableScroll>
          ) : <EmptyState title="Không có quỹ phép phù hợp" description="Thử thay đổi bộ lọc hoặc khởi tạo kỳ phép cho nhân viên đủ điều kiện." />)}
          {data && (page > 0 || data.total > data.size) && (
            <Pagination label="Phân trang quỹ phép"
              onPrevious={page > 0 ? () => turn(page - 1) : undefined}
              onNext={(page + 1) * data.size < data.total ? () => turn(page + 1) : undefined}>
              Trang {page + 1} / {Math.max(1, Math.ceil(data.total / data.size))} · {data.total} kỳ phép
            </Pagination>
          )}
        </section>
      )}
      {opening && (
        <AnnualInitialize initial={opening === "new" ? undefined : opening} close={() => showOpen(undefined)}
          opened={navigate} done={done} />
      )}
    </>
  );
}
