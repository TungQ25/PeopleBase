import { useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import type { Employee, PageResult } from "../../types";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { assignmentRate, compensationUrl, employeeName, readAssignmentRate, type AssignmentRow } from "./assignmentData";
import { names, rateCodes, unit, validatePeriod } from "./model";
import { range, span } from "./period";
import { Decision, Dates } from "./shared";

export function AssignmentEditor({ operation = "new",current,lockedThrough,close,done }: {
  operation?: "new" | "revise" | "end"; current?: AssignmentRow; lockedThrough?: string | null;
  close: () => void; done: (notice: string,employee: number,id?: number) => void;
}) {
  const [component, choose] = useState(current?.assignment.componentCode ?? "BASE_SALARY");
  const receipt = useRef<{ employee: number; id?: number } | undefined>(undefined);
  const old = current?.assignment;
  const label = operation === "revise" ? "Tạo mức kế tiếp" : operation === "end" ? "Kết thúc hiệu lực" : "Tạo phân bổ";
  return <Command title={label} containerClassName="pp-catalog-dialog pp-assignment-dialog" close={close} done={(notice) => {
    if (receipt.current) done(notice,receipt.current.employee,receipt.current.id);
  }}
    submitLabel={operation === "end" ? "Kết thúc hiệu lực" : "Lưu phân bổ"}
    submit={async (form,_,reason) => {
      const employeeId = current?.employee.id ?? Number(field(form,"employee"));
      if (!Number.isSafeInteger(employeeId) || employeeId <= 0) throw Error("Nhập ID nhân viên hợp lệ.");
      const decisionAssetId = Number(field(form,"asset"));
      const path = old ? compensationUrl + "assignments/" + old.id : "";
      const changeDate = field(form,operation === "end" ? "to" : "from");
      if (lockedThrough && changeDate && changeDate <= lockedThrough)
        throw Error("Chọn ngày sau " + date(lockedThrough) + " để giữ nguyên dữ liệu kỳ lương được bảo vệ.");
      if (operation === "end" && old) {
        const effectiveTo = field(form,"to");
        validatePeriod(old.effectiveFrom,effectiveTo);
        await post(path + "/end",{ employeeId,expectedFrom:old.effectiveFrom,effectiveTo,decisionAssetId,reason });
        receipt.current = { employee:employeeId };
        return "Đã kết thúc phân bổ #" + old.id + " trước " + date(effectiveTo) + ".";
      }
      const contract = field(form,"contract");
      const payload = {
        employeeId,rate:readAssignmentRate(field(form,"rate")),...range(form),decisionAssetId,reason,
        ...(contract ? { contractId:Number(contract) } : {}),
      };
      if (operation === "revise" && old) validatePeriod(old.effectiveFrom,payload.effectiveFrom);
      const result = await post<{ id: number }>(operation === "revise" && old ? path + "/revisions"
        : compensationUrl + (component === "BASE_SALARY" ? "base-salaries" : "allowances/" + component),
      operation === "revise" && old ? { expectedFrom:old.effectiveFrom,replacement:payload } : payload);
      receipt.current = { employee:employeeId,id:result.id };
      return "Đã ghi " + names[component] + " #" + result.id + ". " + span(payload);
    }}>
    {current ? <p>{employeeName(current.employee)} · {names[component]} · Phân bổ #{old?.id}</p> : <AssignmentEmployee />}
    {lockedThrough && <p className="pp-note">Ngày thay đổi phải sau {date(lockedThrough)} do khoảng cũ có kỳ đã khóa hoặc đã có bản chụp.</p>}
    {current && old && <dl className="pp-catalog-facts pp-assignment-compare">
      <div><dt>Mức hiện tại</dt><dd>{assignmentRate(current.rateText,component)}</dd></div>
      <div><dt>Hiệu lực hiện tại</dt><dd>{span(old)}</dd></div>
    </dl>}
    {operation === "end" ? <label>Đến trước ngày<DateTimeField name="to" required /></label> : <>
      <label>ID hợp đồng (tùy chọn)<input name="contract" type="number" min="1" max={Number.MAX_SAFE_INTEGER}
        placeholder="Để trống để hệ thống xác định hợp đồng" /></label>
      {!current && <label>Khoản trả<select aria-label="Khoản trả" value={component} onChange={(event) => choose(event.target.value)}>
        {rateCodes.map((code) => <option key={code} value={code}>{names[code]}</option>)}
      </select></label>}
      <div className="pp-assignment-form-grid">
        <label>{operation === "revise" ? "Mức mới" : "Mức hưởng"} / {unit(component)}
          <input name="rate" inputMode="numeric" pattern="[0-9]{1,18}" maxLength={18} required />
        </label>
        <label>Tiền tệ<input readOnly value="VND" /></label>
      </div>
      <Dates />
      {operation === "revise" && <p>Mức cũ kết thúc ngay trước ngày bắt đầu mức mới. Hệ thống lưu lại cả hai phân bổ.</p>}
    </>}
    <Decision />
  </Command>;
}

export function AssignmentEmployee() {
  const { can } = useAuth();
  const [employee, select] = useState("");
  const [text, type] = useState("");
  const [search, find] = useState("");
  const result = useData<PageResult<Employee>>(can("employee.view") && search
    ? "/api/employees?" + new URLSearchParams({ search,size:"10" }) : null);
  return <>
    {can("employee.view") && <div className="pp-assignment-person">
      <label>Tìm nhân viên<input type="search" value={text} maxLength={150} onChange={(event) => type(event.target.value)} /></label>
      <button type="button" className="button button-secondary" disabled={!text.trim()} onClick={() => find(text.trim())}>Tìm</button>
    </div>}
    {result.state}
    {result.data && <label>Kết quả tìm nhân viên<select aria-label="Kết quả tìm nhân viên" value={employee}
      onChange={(event) => select(event.target.value)}>
      <option value="">{result.data.items.length ? "Chọn nhân viên" : "Không tìm thấy nhân viên"}</option>
      {result.data.items.map((person) => <option key={person.id} value={person.id}>{person.fullName} · {person.employeeCode}</option>)}
    </select></label>}
    <label>ID nhân viên<input name="employee" type="number" value={employee} onChange={(event) => select(event.target.value)}
      min="1" max={Number.MAX_SAFE_INTEGER} required /></label>
  </>;
}
