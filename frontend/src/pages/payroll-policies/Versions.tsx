import { Settings } from "./Settings";
import { rateCodes, root, names, latest, contains } from "./model";
import { span, range, type Period } from "./period";
import { useData } from "../my-attendance/data";
import { field } from "../attendance/field";
type Source = Period & {
  id: number;
  versionNo: number;
  decisionAssetId: number;
  approvedAt: string;
};
type Basis = Source & { basisComponentCodes: string[] };
type Pay = Source & {
  planCode: string;
  currency: string;
  roundingRule: string;
  workCreditPolicyId: number;
  overtimeBasisPolicyId: number;
};
export function BasisPolicies() {
  return (
    <Settings<Basis>
      path="overtime-basis-policies"
      permission="manage_overtime_basis_policy"
      title="Căn cứ tính tăng ca"
      detail={(row) => (
        <p>{row.basisComponentCodes.map((c) => names[c] ?? c).join(" · ")}</p>
      )}
      values={(f) => {
        const basisComponentCodes = f.getAll("codes");
        if (!basisComponentCodes.length)
          throw Error("Chọn ít nhất một khoản làm căn cứ tính tăng ca.");
        return { basisComponentCodes };
      }}
    >
      <fieldset>
        <legend>Khoản làm căn cứ tính OT</legend>
        {rateCodes.map((c) => (
          <label className="pp-check" key={c}>
            <input type="checkbox" name="codes" value={c} />
            {names[c]}
          </label>
        ))}
      </fieldset>
    </Settings>
  );
}
export function PayPolicies() {
  const work = useData<Source[]>(root + "work-credit-policies");
  const basis = useData<Basis[]>(root + "overtime-basis-policies");
  return (
    <Settings<Pay>
      path="policies"
      permission="manage_policy"
      title="Chính sách lương"
      version={(f, rows) => latest(rows, field(f, "plan"))}
      detail={(r) => (
        <p>
          <strong>{r.planCode}</strong> · Công #{r.workCreditPolicyId} · Căn cứ
          OT #{r.overtimeBasisPolicyId} · {r.currency} · {r.roundingRule}
        </p>
      )}
      values={(f) => {
        const planCode = field(f, "plan"),
          workCreditPolicyId = Number(field(f, "work")),
          overtimeBasisPolicyId = Number(field(f, "basis"));
        if (!planCode) throw Error("Nhập mã kế hoạch lương.");
        const span = range(f);
        if (
          !work.data?.some(
            (x) => x.id === workCreditPolicyId && contains(x, span),
          ) ||
          !basis.data?.some(
            (x) => x.id === overtimeBasisPolicyId && contains(x, span),
          )
        )
          throw Error(
            "Cả hai chính sách nguồn phải bao phủ toàn bộ khoảng hiệu lực.",
          );
        return { planCode, workCreditPolicyId, overtimeBasisPolicyId };
      }}
    >
      <label>
        Mã kế hoạch lương
        <input name="plan" maxLength={50} required />
      </label>
      {work.state}
      {basis.state}
      <label>
        Chính sách quy đổi công
        <select name="work" defaultValue="" required>
          <option value="">Chọn phiên bản công</option>
          {work.data?.map((w) => (
            <option key={w.id} value={w.id}>
              #{w.id} · Phiên {w.versionNo} · {span(w)}
            </option>
          ))}
        </select>
      </label>
      <label>
        Căn cứ OT
        <select name="basis" defaultValue="" required>
          <option value="">Chọn căn cứ OT</option>
          {basis.data?.map((w) => (
            <option key={w.id} value={w.id}>
              #{w.id} · Phiên {w.versionNo} · {span(w)}
            </option>
          ))}
        </select>
      </label>
      {(work.data?.length === 0 || basis.data?.length === 0) && (
        <p>Cần đăng ký cả chính sách công và căn cứ OT trước.</p>
      )}
    </Settings>
  );
}
