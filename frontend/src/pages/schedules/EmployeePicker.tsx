import { useState, type ReactNode } from "react";
import { useAuth } from "../../context/AuthContext";
import type { Employee, PageResult } from "../../types";
import { useList } from "./common";
export function EmployeePicker({
  children,
}: {
  children: (id: number) => ReactNode;
}) {
  const { can } = useAuth();
  const [search, setSearch] = useState(""),
    [page, setPage] = useState(0),
    [target, choose] = useState<{ id: number; label: string }>();
  const directory = can("employee.view");
  const people = useList<PageResult<Employee>>(
    directory
      ? "/api/employees?page=" + page + "&search=" + encodeURIComponent(search)
      : null,
  );
  return (
    <>
      <div className="panel ws-panel">
        <form
          className="ws-tools"
          onSubmit={(e) => {
            e.preventDefault();
            const value = String(
              new FormData(e.currentTarget).get("person"),
            ).trim();
            if (directory) {
              setSearch(value);
              setPage(0);
              choose(undefined);
            } else if (Number.isSafeInteger(+value))
              choose({ id: +value, label: "ID " + value });
          }}
        >
          <label>
            {directory ? "Tìm nhân viên" : "ID nhân viên"}
            <input
              type={directory ? "search" : "number"}
              min="1"
              required={!directory}
              name="person"
              placeholder={
                directory
                  ? "Tên hoặc mã nhân viên"
                  : "Nhập ID được phép tra cứu"
              }
            />
          </label>
          <button className="button button-secondary">
            {directory ? "Tìm kiếm" : "Tra cứu"}
          </button>
        </form>
        {people.state}
        {people.data && (
          <div className="ws-tools">
            <label>
              Nhân viên
              <select
                value={target?.id ?? ""}
                onChange={(e) => {
                  const person = people.data?.items.find(
                    (x) => x.id === +e.target.value,
                  );
                  choose(
                    person
                      ? {
                          id: person.id,
                          label: person.fullName + " · " + person.employeeCode,
                        }
                      : undefined,
                  );
                }}
              >
                <option value="">
                  {people.data.items.length
                    ? "Chọn nhân viên"
                    : "Không có kết quả"}
                </option>
                {people.data.items.map((x) => (
                  <option key={x.id} value={x.id}>
                    {x.fullName} · {x.employeeCode}
                  </option>
                ))}
              </select>
            </label>
            {page > 0 && (
              <button
                className="text-button"
                onClick={() => {
                  choose(undefined);
                  setPage(page - 1);
                }}
              >
                Trang trước
              </button>
            )}
            {(page + 1) * people.data.size < people.data.total && (
              <button
                className="text-button"
                onClick={() => {
                  choose(undefined);
                  setPage(page + 1);
                }}
              >
                Trang sau
              </button>
            )}
          </div>
        )}
      </div>
      {target && (
        <div key={target.id} className="panel ws-panel">
          <h2>{target.label}</h2>
          {children(target.id)}
        </div>
      )}
    </>
  );
}
