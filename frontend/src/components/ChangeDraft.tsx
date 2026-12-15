import { useEffect, useState } from "react";
import { ApiRequestError, errorMessage } from "../api/client";
import { personnelApi, type Detail, type Draft, type Options } from "../api/personnelChanges";
import type { ManagementLevel } from "../types";
import { levels } from "../locale/labels";
import { Alert, LoadingState, Modal } from "./Common";

const forms = [
  ["TEAM_TRANSFER","Chuyển nhóm"], ["DEPARTMENT_TRANSFER","Chuyển phòng ban"],
  ["LEVEL","Thăng / giáng cấp"], ["COMBINED","Chuyển phòng ban và thay đổi cấp"],
];
const ladder: ManagementLevel[] = ["EMPLOYEE","TEAM_MANAGER","DEPARTMENT_MANAGER"];

interface Props {
  detail?: Detail;
  saved: (value: Detail) => void;
  close: () => void;
  reload?: () => void;
}

export function ChangeDraft({detail, saved, close, reload}: Props) {
  const id = detail?.entry.id;
  const initial = detail?.entry.kind ?? "TEAM_TRANSFER";
  const [kind,setKind] = useState<string>(initial === "PROMOTION" || initial === "DEMOTION" ? "LEVEL" : initial);
  const [employee,setEmployee] = useState(detail?.entry.employee.employeeId ?? 0);
  const [unit,setUnit] = useState(detail?.proposed.departmentId ?? 0);
  const [team,setTeam] = useState(detail?.proposed.teamId ?? 0);
  const [level,setLevel] = useState<ManagementLevel | "">(detail?.proposed.level ?? "");
  const [search,setSearch] = useState("");
  const [page,setPage] = useState(0);
  const [options,setOptions] = useState<Options>();
  const [failure,setFailure] = useState<unknown>();
  const [refresh,setRefresh] = useState(0);
  const [error,setError] = useState<unknown>();
  const [busy,setBusy] = useState(false);
  const stale = error instanceof ApiRequestError && error.status === 409;
  const errors = error instanceof ApiRequestError ? error.fieldErrors : {};

  useEffect(() => {
    let active = true;
    const timer = window.setTimeout(() => {
      personnelApi.options(search,page,id).then(result => { if (active) setOptions(result); },
        e => { if (active) setFailure(e); });
    },180);
    return () => { active = false; window.clearTimeout(timer); };
  }, [search,page,id,refresh]);

  function resetFields() { setUnit(0); setTeam(0); setLevel(""); setError(undefined); }
  function find(value: string, index: number) {
    setOptions(undefined); setFailure(undefined); setSearch(value); setPage(index); setEmployee(0); resetFields();
  }
  const current = options?.candidates.find(c => c.employee.employeeId === employee)?.source;
  const changingLevel = kind === "LEVEL" || kind === "COMBINED";
  const moving = kind !== "LEVEL";
  const department = kind === "TEAM_TRANSFER" ? current?.departmentId : unit;
  const destinations = options?.destinations ?? [];
  const departments = new Map(destinations.filter(d => d.departmentId !== current?.departmentId)
    .map(d => [d.departmentId,d.department]));
  const teams = destinations.filter(d => d.departmentId === department && d.teamId !== current?.teamId);
  const index = current ? ladder.indexOf(current.level) : -1;
  const transitions = ladder.filter((_,i) => index >= 0 && Math.abs(i-index) === 1);
  const ready = current && (!moving || teams.some(t => t.teamId === team))
    && (!changingLevel || level && transitions.includes(level));
  const field = (key:string) => errors[key] ? <small className="field-error">{errors[key]}</small> : null;

  async function submit(form: HTMLFormElement) {
    if (!ready || !current || busy || stale) return;
    const values = new FormData(form);
    const actions: Draft["actions"] = [];
    if (moving && department) actions.push({type: kind === "TEAM_TRANSFER" ? "TEAM_TRANSFER" : "DEPARTMENT_TRANSFER",
      departmentId: department, teamId: team});
    if (changingLevel && level) actions.push({type: ladder.indexOf(level)>index ? "PROMOTION" : "DEMOTION", level});
    setBusy(true); setError(undefined);
    try {
      const result = await personnelApi.save({employeeId:employee,fromAssignmentId:current.id,version:detail?.version,
        proposedEffectiveDate:String(values.get("proposedEffectiveDate")),reason:String(values.get("reason")).trim(),actions},id);
      saved(result);
    } catch(e) { setError(e); } finally { setBusy(false); }
  }

  return <Modal title={id ? "Sửa bản nháp" : "Tạo đề xuất"} description="Lưu nháp chưa gửi duyệt và chưa thay đổi phân công."
    onClose={() => { if (!busy) close(); }}>
    <form className="pc-form" onSubmit={e => { e.preventDefault(); void submit(e.currentTarget); }}>
      <fieldset disabled={busy || stale}>
        <label>Loại đề xuất<select name="kind" value={kind} onChange={e => { setKind(e.target.value); resetFields(); }}>
          {forms.map(([v,name]) => <option key={v} value={v}>{name}</option>)}</select></label>
        {!id && <label>Tìm nhân viên<input type="search" maxLength={150} value={search} placeholder="Tên hoặc mã nhân viên"
          onChange={e => find(e.target.value,0)} /></label>}
        {failure ? <Alert>{errorMessage(failure)} <button className="text-button" type="button"
          onClick={() => { setFailure(undefined); setRefresh(r => r+1); }}>Thử lại</button></Alert> :
          !options ? <LoadingState /> : <>
            <label>Nhân viên<select required name="employeeId" disabled={!!id} value={employee || ""}
              onChange={e => { setEmployee(Number(e.target.value)); resetFields(); }}>
              <option value="">Chọn nhân viên</option>{options.candidates.map(({employee:p}) =>
                <option key={p.employeeId} value={p.employeeId}>{p.employeeCode} · {p.fullName}</option>)}
            </select>{field("employeeId")}</label>
            {!options.candidates.length && <Alert type="info">Không có nhân viên đủ điều kiện trong phạm vi được phép.</Alert>}
            {(page>0 || options.more) && <div className="pc-pagination">
              <button className="text-button" type="button" disabled={!page} onClick={() => find(search,page-1)}>Trước</button>
              <span>Trang {page+1}</span>
              <button className="text-button" type="button" disabled={!options.more} onClick={() => find(search,page+1)}>Sau</button>
            </div>}
            {current && <>
              <div className="pc-source"><b>Phân công hiện tại</b>
                <p>{current.department} / {current.team} · {current.position} · {levels[current.level]}</p></div>
              {moving && kind !== "TEAM_TRANSFER" && <label>Phòng ban mới<select name="departmentId" required
                value={departments.has(unit) ? unit : ""} onChange={e => { setUnit(Number(e.target.value)); setTeam(0); }}>
                <option value="">{departments.size ? "Chọn phòng ban" : "Không có phòng ban phù hợp"}</option>
                {Array.from(departments, ([key,name]) => <option key={key} value={key}>{name}</option>)}</select>{field("departmentId")}</label>}
              {moving && <label>Nhóm mới<select name="teamId" required value={teams.some(t => t.teamId === team) ? team : ""}
                disabled={!department} onChange={e => setTeam(Number(e.target.value))}>
                <option value="">{!department ? "Chọn phòng ban trước" : teams.length ? "Chọn nhóm" : "Không có nhóm phù hợp"}</option>
                {teams.map(t => <option key={t.teamId} value={t.teamId}>{t.team}</option>)}</select>{field("teamId")}</label>}
              {changingLevel && <label>Cấp quản lý mới<select name="level" required value={level && transitions.includes(level) ? level : ""}
                onChange={e => setLevel(e.target.value as ManagementLevel)}>
                <option value="">Chọn cấp</option>{transitions.map(l => <option key={l} value={l}>
                  {ladder.indexOf(l)>index ? "Thăng cấp" : "Giáng cấp"} · {levels[l]}</option>)}</select>{field("level")}</label>}
              <label>Ngày đề xuất hiệu lực<input type="date" name="proposedEffectiveDate" required min={options.businessDate}
                defaultValue={detail?.entry.proposedEffectiveDate} />{field("proposedEffectiveDate")}</label>
              <label>Lý do<textarea name="reason" required maxLength={2000} rows={3} defaultValue={detail?.reason ?? ""} />{field("reason")}</label>
              {field("actions")}
            </>}
          </>}
      </fieldset>
      {!!error && <Alert>{errorMessage(error)} {stale && <button type="button" className="text-button" onClick={reload ?? close}>Tải lại</button>}</Alert>}
      <div className="pc-pagination"><button className="button button-secondary" type="button" onClick={close} disabled={busy}>Đóng</button>
        <button className="button button-primary" type="submit" disabled={!ready || busy || stale}>{busy ? "Đang lưu…" : "Lưu bản nháp"}</button></div>
    </form>
  </Modal>;
}
