import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Alert } from "../../components/Common";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import { root, names, readRate, unit, rateCodes } from "./model";
import { Decision, Dates, Filter } from "./shared";
import { range, span, type Period } from "./period";
import { Changes } from "./Changes";
const url = root + "compensation/";
type Rate = Period & {
  id: number;
  componentCode: string;
  contractId: number;
  rate: number;
  decisionAssetId: number;
};
export function Assignments() {
  return <EmployeePicker>{(id) => <Rates key={id} id={id} />}</EmployeePicker>;
}
function Rates({ id }: { id: number }) {
  const { account, can } = useAuth();
  const [allowance, setAllowance] = useState("MEAL_ALLOWANCE");
  const write =
    account?.employeeId !== id &&
    can("payroll.manage_compensation", nonSelfScopes);
  const [on, filter] = useState(""),
    [rev, refresh] = useState(0),
    [notice, show] = useState(""),
    [add, choose] = useState("");
  const { data, state } = useData<Rate[]>(
    url + "assignments?employeeId=" + id + (on ? "&effectiveOn=" + on : ""),
    rev,
  );
  function done(s: string) {
    show(s);
    refresh((x) => x + 1);
  }
  return (
    <section className="panel ws-panel">
      <h2>Mức hưởng · Nhân viên #{id}</h2>
      <Filter
        onChange={(v) => {
          filter(v);
          show("");
          refresh((x) => x + 1);
        }}
      />
      {notice && <Alert type="success">{notice}</Alert>}
      {state}
      {data && (
        <>
          {write && (
            <div className="ws-tools">
              <button
                className="button button-primary"
                onClick={() => choose("BASE_SALARY")}
              >
                Gán lương cơ bản
              </button>
            </div>
          )}
          {write && (
            <div className="ws-tools">
              <label>
                Loại phụ cấp
                <select
                  value={allowance}
                  onChange={(e) => setAllowance(e.target.value)}
                >
                  {rateCodes.slice(1).map((k) => (
                    <option value={k} key={k}>
                      {names[k]}
                    </option>
                  ))}
                </select>
              </label>
              <button
                className="button button-secondary"
                onClick={() => choose(allowance)}
              >
                Gán phụ cấp
              </button>
            </div>
          )}
          {!data.length && <p>Chưa có mức hưởng trong phạm vi tra cứu.</p>}
          <h2>Phân đoạn theo hiệu lực</h2>
          <small>
            Đây là mức áp dụng từng khoảng, chưa tính tiền thực nhận theo công.
          </small>
          {[...data]
            .sort(
              (a, b) =>
                a.componentCode.localeCompare(b.componentCode) ||
                a.effectiveFrom.localeCompare(b.effectiveFrom),
            )
            .map((r) => (
              <div key={r.id} className="pp-row">
                <div>
                  <strong>{names[r.componentCode]}</strong>
                  <small>
                    #{r.id} · Hợp đồng #{r.contractId}
                  </small>
                </div>
                <strong>
                  {Number.isSafeInteger(r.rate)
                    ? r.rate.toLocaleString("vi-VN") +
                      " ₫ / " +
                      unit(r.componentCode)
                    : "Mức tiền vượt giới hạn hiển thị chính xác"}
                </strong>
                <span>{span(r)}</span>
                <div className="ws-tools">
                  <small>Quyết định #{r.decisionAssetId}</small>
                  <Changes
                    path={url + "assignments/" + r.id}
                    row={r}
                    employee={id}
                    label={names[r.componentCode]}
                    done={done}
                    write={write}
                  />
                </div>
              </div>
            ))}
        </>
      )}
      {add && (
        <Command
          title={names[add] + " · Nhân viên #" + id}
          close={() => choose("")}
          done={done}
          submit={async (f, _, reason) => {
            const body = {
              employeeId: id,
              rate: readRate(field(f, "rate")),
              ...range(f),
              decisionAssetId: Number(field(f, "asset")),
              reason,
            };
            const r = await post<{ id: number }>(
              url +
                (add === "BASE_SALARY" ? "base-salaries" : "allowances/" + add),
              body,
            );
            return "Đã gán " + names[add] + " #" + r.id + ". " + span(body);
          }}
        >
          <label>
            Mức tiền (VND / {unit(add)})
            <input name="rate" inputMode="numeric" required />
          </label>
          <Dates />
          <Decision />
          <small>
            Hệ thống xác định hợp đồng bao phủ toàn bộ khoảng hiệu lực.
          </small>
        </Command>
      )}
    </section>
  );
}
