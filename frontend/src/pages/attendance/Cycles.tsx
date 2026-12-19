import { useRef, useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { Add, Table } from "../schedules/common";
import { date, root, scheduleName, useList } from "../schedules/data";
import type { Schedule } from "../schedules/Schedules";
import { WorkDays } from "../schedules/WorkDays";
import { CycleCoverageEditor, type CoverageTarget } from "./CycleCoverageEditor";
import { CycleEditor } from "./CycleEditor";
import { describeCycleRule } from "./cycleRules";
import type { Cycle } from "./periodRules";

export function Cycles() {
  const { can } = useAuth();
  const manageSchedules = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const canConfigure = can("attendance.configure_cycle_coverage", ["ORGANIZATION"]);
  const canRepair = can("attendance.repair_cycle_configuration", ["ORGANIZATION"]);
  const canCheck = can("attendance.preview_schedule", ["ORGANIZATION"]) ||
    can("attendance.view_schedule_source", ["TEAM", "DEPARTMENT", "ORGANIZATION"]);
  const [edit, setEdit] = useState<CoverageTarget | "create">();
  const [revision, refresh] = useState(0);
  const [notice, setNotice] = useState("");
  const [query, setQuery] = useState("");
  const [schedule, selectSchedule] = useState("");
  const [effectiveOn, setEffectiveOn] = useState("");
  const [selected, select] = useState<number>();
  const detailsHeading = useRef<HTMLHeadingElement>(null);
  const [checking, setChecking] = useState(false);
  const path = root + "cycles";
  const catalog = useList<Cycle[]>(path, revision);
  const detail = useList<Cycle>(selected ? path + "/" + selected : null, revision);
  const schedules = useList<Schedule[]>(manageSchedules ? root + "work-schedules" : null);
  const filters = new URLSearchParams();
  if (schedule) filters.set("scheduleId", schedule);
  if (effectiveOn) filters.set("effectiveOn", effectiveOn);
  const filtered = useList<Cycle[]>(filters.size ? path + "?" + filters : null, revision);
  const rows = (filters.size ? filtered.data : catalog.data)
    ?.filter(cycle => cycle.code.toLowerCase().includes(query.trim().toLowerCase()));
  const choices = new Map(schedules.data?.map(item => [item.id, scheduleName(item)]));
  for (const cycle of catalog.data ?? []) {
    for (const item of cycle.inclusions) {
      if (!choices.has(item.scheduleId)) choices.set(item.scheduleId, "Lịch #" + item.scheduleId);
    }
  }
  const name = (id: number) => choices.get(id) ?? "Lịch #" + id;

  function saved(id: number, text: string) {
    setEdit(undefined);
    setNotice(text);
    select(id);
    refresh(value => value + 1);
  }

  return (
    <div className="ws-cycles">
      <div className="ws-bar">
        <h2>Chu kỳ công</h2>
        <Add click={() => setEdit("create")}>Tạo chu kỳ</Add>
      </div>
      <div className="ws-tools ws-cycle-filters">
        <label>Tìm kiếm<input type="search" placeholder="Mã chu kỳ" value={query}
          onChange={event => setQuery(event.target.value)} /></label>
        <label>Lịch làm việc
          <select value={schedule} onChange={event => selectSchedule(event.target.value)}>
            <option value="">Tất cả lịch</option>
            {[...choices].map(([id, label]) => <option key={id} value={id}>{label}</option>)}
          </select>
        </label>
        <label>Hiệu lực tại ngày<DateTimeField onValue={setEffectiveOn} /></label>
      </div>
      {notice && <Alert type="success" onClose={() => setNotice("")}>{notice}</Alert>}
      {catalog.state}
      {schedules.state}
      {filtered.state}
      {rows && <Table label="Danh sách chu kỳ công" empty="Không có chu kỳ phù hợp"
        heads={["Chu kỳ", "Quy tắc ngày", "Lịch áp dụng", "Thao tác"]}
        rows={rows.map(cycle => (
          <tr key={cycle.id}>
            <td><strong>{cycle.code}</strong><small>v{cycle.revisionNo} · #{cycle.id}</small></td>
            <td>{describeCycleRule(cycle)}
              <small>{date(cycle.effectiveFrom)} · {cycle.effectiveTo ? "Đến trước " + date(cycle.effectiveTo) : "Không giới hạn"}</small>
            </td>
            <td>{[...new Set(cycle.inclusions.map(item => item.scheduleId))].map(id => (
              <div key={id}>{name(id)}</div>
            ))}</td>
            <td><button type="button" className="text-button" aria-label={"Xem " + cycle.code} onClick={() => {
              select(cycle.id);
              detailsHeading.current?.focus();
            }}>Xem</button></td>
          </tr>
        ))} />}
      <p className="ws-note">
        <strong>Hiệu lực lịch áp dụng. </strong>
        Thiếu chu kỳ tạo vấn đề chặn chốt công. Một phiên bản lịch chỉ thuộc một chu kỳ tại mỗi thời điểm.
      </p>
      <section className="panel ws-panel" aria-labelledby="ws-cycle-detail">
        <div className="ws-bar">
          <h2 id="ws-cycle-detail" ref={detailsHeading} tabIndex={-1}>Cấu hình và lịch sử chu kỳ</h2>
          {selected && <button type="button" className="text-button" onClick={() => select(undefined)}>Đóng chi tiết</button>}
        </div>
        {!selected && <p>Chọn chu kỳ để xem hiệu lực, lịch áp dụng và thông tin ghi nhận.</p>}
        {detail.state}
        {detail.data && (
          <>
            <p><strong>{detail.data.code} · v{detail.data.revisionNo}</strong> · {describeCycleRule(detail.data)}</p>
            <p>Múi giờ {detail.data.businessTimezone} · Thiết lập #{detail.data.organizationSettingsId}</p>
            <p>Ghi nhận {timestamp(detail.data.createdAt)} · {detail.data.createdById === null
              ? "Chưa có ID tài khoản" : "Tài khoản #" + detail.data.createdById}</p>
            <Table label="Các khoảng lịch áp dụng" empty="Chu kỳ chưa có lịch áp dụng"
              heads={["Phiên bản lịch", "Từ ngày", "Đến trước ngày"]}
              rows={detail.data.inclusions.map(item => (
                <tr key={item.id}>
                  <td>{name(item.scheduleId)}<small>Phạm vi #{item.id}</small></td>
                  <td>{date(item.effectiveFrom)}</td><td>{date(item.effectiveTo)}</td>
                </tr>
              ))} />
          </>
        )}
      </section>
      {(canConfigure || canRepair || canCheck) && (
        <section className="panel ws-panel" aria-labelledby="ws-cycle-check">
          <div className="ws-bar">
            <h2 id="ws-cycle-check">Kiểm tra hiệu lực, sinh lịch và đối soát</h2>
            <div className="ws-cycle-actions">
              {canConfigure && <button type="button" className="button button-secondary" disabled={!catalog.data}
                onClick={() => setEdit({ mode: "coverage", cycleId: selected })}>Bổ sung lịch áp dụng</button>}
              {canRepair && <button type="button" className="button button-secondary" disabled={!catalog.data}
                onClick={() => setEdit({ mode: "repair" })}>Xử lý thiếu chu kỳ</button>}
              {canCheck && <button type="button" className="button button-secondary"
                aria-expanded={checking} aria-controls="ws-cycle-workdays" onClick={() => setChecking(!checking)}>
                {checking ? "Ẩn kiểm tra" : "Kiểm tra lịch nhân viên"}
              </button>}
            </div>
          </div>
          {canCheck && <div id="ws-cycle-workdays" hidden={!checking}>
            {checking && <WorkDays key={revision} repairIssue={canRepair && catalog.data
              ? issueId => setEdit({ mode: "repair", issueId }) : undefined} />}
          </div>}
        </section>
      )}
      {edit === "create" && <CycleEditor schedules={schedules.data} close={() => setEdit(undefined)}
        saved={cycle => saved(cycle.id, "Đã tạo chu kỳ " + cycle.code + " · v" + cycle.revisionNo)} />}
      {edit && edit !== "create" && catalog.data && <CycleCoverageEditor target={edit}
        cycles={catalog.data} schedules={schedules.data} close={() => setEdit(undefined)}
        saved={receipt => saved(receipt.cycleId, (edit.mode === "repair" ? "Đã xử lý vấn đề thiếu chu kỳ" : "Đã bổ sung lịch áp dụng") +
          " · Chu kỳ #" + receipt.cycleId + " · Phạm vi #" + receipt.inclusion.id)} />}
    </div>
  );
}
