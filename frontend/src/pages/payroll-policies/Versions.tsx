import { useState } from "react";
import { Link } from "react-router-dom";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Settings } from "./Settings";
import { rateCodes, root, names, latest, contains } from "./model";
import { span, range, type Period } from "./period";
import { useData } from "../my-attendance/data";
import { field } from "../attendance/field";
import { date } from "../my-attendance/format";
import { dayLabels } from "../overtime/model";
import { windowTime, type Policy as OvertimePolicy } from "../overtime/policyModel";
import { OvertimePayPreview } from "./OvertimePayPreview";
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
type PayrollPeriod = { id: number; policyId: number; code: string; startDate: string; endDate: string; payoutTargetDate: string };

export function BasisPolicies() {
  const { can } = useAuth();
  const configuration = can("payroll.view", organizationScope);
  const manageRates = can("overtime.manage_policy", organizationScope);
  const [preview, open] = useState(false);
  const button = can("payroll.view", nonSelfScopes) && can("payroll.view_compensation", nonSelfScopes)
    ? <button type="button" className="button button-secondary" onClick={() => open(true)}>Xem thử tiền OT</button> : null;
  return <div className="pp-catalog">
    {configuration ? <Settings<Basis>
      path="overtime-basis-policies"
      permission="manage_overtime_basis_policy"
      title="Căn cứ tính tăng ca"
      editorTitle="Phiên bản căn cứ tính tăng ca"
      actions={button}
      detail={(row) => (
        <dl className="pp-catalog-facts">
          <div><dt>Khoản đủ điều kiện</dt><dd>{row.basisComponentCodes.map((c) => names[c] ?? c).join(", ")}</dd></div>
          <div><dt>Mẫu số</dt><dd>Giờ làm việc thông thường thực tế trong tháng</dd></div>
          <div><dt>Hệ số</dt><dd>Theo loại ngày, lịch và khung giờ tăng ca đã duyệt</dd></div>
        </dl>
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
      <label>Mẫu số<input readOnly value="Giờ làm việc thông thường thực tế trong tháng" /></label>
      <Alert type="info">Loại ngày và hệ số được xác định theo phiên chính sách và khung giờ tăng ca đã duyệt.
        {manageRates && <> <Link to="/overtime">Mở quản lý tăng ca</Link></>}
      </Alert>
    </Settings> : <div>{button}</div>}
    {manageRates && <OvertimeRates />}
    <Alert type="info">Tiền OT xem thử dựa trên thời lượng xác nhận hưởng tiền, đơn giá giờ và hệ số đúng phiên nguồn.
      Đơn giá giờ dùng thu nhập đủ điều kiện chia giờ làm việc thông thường thực tế của tháng.</Alert>
    {preview && <OvertimePayPreview pickPeriod={configuration} close={() => open(false)} />}
  </div>;
}

function OvertimeRates() {
  const { data, state } = useData<OvertimePolicy[]>("/api/overtime/policies");
  const [selected, select] = useState<number>();
  const policy = data?.find((row) => row.id === selected) ?? data?.[0];
  const windows = policy?.windows.filter((row) => row.window.compensationType === "PAID") ?? [];
  return <section className="pp-catalog" aria-label="Hệ số khung giờ tăng ca">
    <div className="ws-tools"><h2>Hệ số khung giờ tăng ca</h2><Link to="/overtime" className="text-button">Quản lý chính sách tăng ca</Link></div>
    {state}
    {policy && <label className="pp-policy-version">Chính sách tăng ca / Hiệu lực
      <select value={policy.id} onChange={(event) => select(Number(event.target.value))}>
        {data?.map((row) => <option key={row.id} value={row.id}>{row.code} · v{row.revision} · {span(row)}</option>)}
      </select>
    </label>}
    {data && (!windows.length ? <EmptyState title="Chưa có khung giờ trả tiền trong phiên này"
      description="Chọn phiên chính sách khác hoặc mở Quản lý tăng ca để tra cứu cấu hình." /> :
      <PolicyTable label="Hệ số theo loại ngày và khung giờ" headers={["Loại ngày", "Lịch", "Khung giờ", "Hệ số"]}
        rows={windows.map((row) => [dayLabels[row.window.dayContext] ?? row.window.dayContext,
          "#" + row.window.scheduleId, windowTime(row.window.startTime) + " – " + windowTime(row.window.endTime),
          row.paidMultiplierText ?? "Chưa xác định"])} />)}
  </section>;
}

export function PayPolicies() {
  const work = useData<Source[]>(root + "work-credit-policies");
  const basis = useData<Basis[]>(root + "overtime-basis-policies");
  const periods = useData<PayrollPeriod[]>(root + "periods");
  return <div className="pp-catalog">
    <Settings<Pay>
      path="policies"
      permission="manage_policy"
      title="Chính sách kỳ lương"
      editorTitle="Phiên bản chính sách kỳ lương"
      version={(f, rows) => latest(rows, field(f, "plan"))}
      detail={(r) => (
        <dl className="pp-catalog-facts">
          <div><dt>Kế hoạch / Loại kỳ</dt><dd>{r.planCode} · Tháng dương lịch</dd></div>
          <div><dt>Tiền tệ / Làm tròn</dt><dd>{r.currency} · {r.roundingRule} đến đồng</dd></div>
          <div><dt>Quy đổi công</dt><dd>#{r.workCreditPolicyId}</dd></div>
          <div><dt>Căn cứ OT</dt><dd>#{r.overtimeBasisPolicyId}</dd></div>
        </dl>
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
      <dl className="pp-box pp-preview-facts">
        <div><dt>Loại kỳ</dt><dd>Tháng dương lịch</dd></div>
        <div><dt>Ngày dự kiến trả</dt><dd>Chọn khi tạo kỳ lương, từ ngày cuối kỳ trở đi.</dd></div>
        <div><dt>Tiền tệ / Làm tròn</dt><dd>VND · HALF_UP đến đồng</dd></div>
      </dl>
      {work.state}
      {basis.state}
      <label>
        Chính sách quy đổi công
        <select name="work" aria-label="Chính sách quy đổi công" defaultValue="" required>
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
        <select name="basis" aria-label="Căn cứ OT" defaultValue="" required>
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
    <h2>Phạm vi kỳ lương và kỳ công</h2>
    <PolicyTable label="Quy tắc lấy nguồn theo kỳ" headers={["Nguồn", "Phạm vi", "Quy tắc"]}
      rows={[
        ["Kỳ lương", "Tháng dương lịch", "Ngày dự kiến trả chọn khi tạo từng kỳ."],
        ["Kỳ công", "Các ngày làm việc nằm trong kỳ lương", "Lấy kết quả đã chốt theo ngày, giữ phiên nguồn của từng kỳ công."],
      ]} />
    {periods.state}
    {!!periods.data?.length && <PolicyTable label="Kỳ lương đã tạo" headers={["Kỳ lương", "Khoảng áp dụng", "Dự kiến trả", "Chính sách"]}
      rows={periods.data.map((row) => [row.code, date(row.startDate) + " – " + date(row.endDate),
        date(row.payoutTargetDate), "#" + row.policyId])} />}
    <h2>Đầu vào thuế và bảo hiểm nhân viên</h2>
    <PolicyTable label="Cột nhập thuế và bảo hiểm" headers={["Cột nhập", "Ý nghĩa"]}
      rows={[
        ["employee_code", "Mã nhân viên"], ["bhxh_amount", "Bảo hiểm xã hội"], ["bhyt_amount", "Bảo hiểm y tế"],
        ["bhtn_amount", "Bảo hiểm thất nghiệp"], ["pit_amount", "Thuế thu nhập cá nhân"],
      ]} />
    <Alert type="info">Nhập và xác nhận số tiền tại Quản lý bảng lương. Giá trị 0 cũng cần xác nhận.
      Dữ liệu thiếu, trùng, sai hoặc chưa xác nhận sẽ chặn khóa nguồn.</Alert>
  </div>;
}

function PolicyTable({ label, headers, rows }: { label: string; headers: string[]; rows: string[][] }) {
  return <div className="panel pp-catalog-table">
    <TableScroll label={label}>
      <table><thead><tr>{headers.map((header) => <th key={header} scope="col">{header}</th>)}</tr></thead>
        <tbody>{rows.map((row) => <tr key={row.join("|")}>
          {row.map((cell, index) => <td key={index}>{cell}</td>)}
        </tr>)}</tbody>
      </table>
    </TableScroll>
  </div>;
}
