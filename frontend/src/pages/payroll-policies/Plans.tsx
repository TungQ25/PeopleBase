import { useState } from "react";
import { Alert } from "../../components/Common";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { Dates, Decision, Filter } from "./shared";
import { range, span, type Period } from "./period";
import { Changes } from "./Changes";
import { root } from "./model";
type Plan = Period & {
  id: number;
  sourcePolicyId: number;
  planCode: string;
  sourcePolicyVersion: number;
};
type Policy = Period & { id: number; planCode: string; versionNo: number };
const url = root + "plan-assignments";
export function Plans() {
  return (
    <EmployeePicker>{(id) => <Membership key={id} id={id} />}</EmployeePicker>
  );
}
function Membership({ id }: { id: number }) {
  const { account, can } = useAuth();
  const [on, filter] = useState(""),
    [rev, refresh] = useState(0),
    [open, set] = useState(false),
    [notice, show] = useState("");
  const { state, data } = useData<Plan[]>(
    url + "?employeeId=" + id + (on ? "&effectiveOn=" + on : ""),
    rev,
  );
  const write =
    account?.employeeId !== id &&
    can("payroll.manage_plan_assignment", nonSelfScopes);
  const policies = useData<Policy[]>(
    open && can("payroll.view", organizationScope) ? root + "policies" : null,
  );
  function done(s: string) {
    show(s);
    refresh((n) => n + 1);
  }
  return (
    <section className="panel ws-panel">
      <h2>Phân bổ kế hoạch lương · Nhân viên #{id}</h2>
      <Filter
        onChange={(v) => {
          filter(v);
          show("");
          refresh((n) => n + 1);
        }}
      />
      {state}
      {notice && <Alert type="success">{notice}</Alert>}
      {data && write && (
        <div>
          <button className="button button-primary" onClick={() => set(true)}>
            Phân bổ kế hoạch
          </button>
        </div>
      )}
      {data?.length === 0 && <p>Chưa có phân bổ phù hợp.</p>}
      {data?.map((r) => (
        <div className="pp-row" key={r.id}>
          <strong>
            {r.planCode} · #{r.id}
          </strong>
          <span>
            Chính sách #{r.sourcePolicyId} · Phiên {r.sourcePolicyVersion}
          </span>
          <span>{span(r)}</span>
          <div className="ws-tools">
            <Changes
              row={r}
              employee={id}
              write={write}
              path={url + "/" + r.id}
              done={done}
              label={r.planCode}
            />
          </div>
        </div>
      ))}
      {open && (
        <Command
          title={"Phân bổ kế hoạch · Nhân viên #" + id}
          done={done}
          close={() => set(false)}
          submit={async (f, _, reason) => {
            const sourcePolicyId = Number(field(f, "policy"));
            if (!sourcePolicyId)
              throw Error("Chọn chính sách lương có hiệu lực.");
            const x = await post<{ id: number }>(url, {
              employeeId: id,
              sourcePolicyId,
              ...range(f),
              reason,
              decisionAssetId: Number(field(f, "asset")),
            });
            return "Đã phân bổ kế hoạch #" + x.id;
          }}
        >
          {policies.state}
          <label>
            Chính sách nguồn
            {can("payroll.view", organizationScope) ? (
              <select name="policy" required defaultValue="">
                <option value="">Chọn chính sách</option>
                {policies.data?.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.planCode} · #{p.id} · {span(p)}
                  </option>
                ))}
              </select>
            ) : (
              <input name="policy" type="number" min="1" required />
            )}
          </label>
          {policies.data?.length === 0 && (
            <p>Cần đăng ký chính sách lương trước.</p>
          )}
          <Dates />
          <Decision />
        </Command>
      )}
    </section>
  );
}
