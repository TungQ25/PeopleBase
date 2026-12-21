import { useId, useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { dayLabels, overtimeDuration, types } from "./model";
import { PolicyEditor } from "./PolicyEditor";
import { limitFields, policyStatus, scheduleLabel, windowTime, type Policy, type Schedule } from "./policyModel";

const endpoint = "/api/overtime/policies";
type PolicyContext = { businessDate: string; schedules: Schedule[] };

export function PolicyDesk() {
  const [revision, refresh] = useState(0);
  const [on, setDate] = useState<string>();
  const [all, showAll] = useState(false);
  const [selected, select] = useState<number>();
  const [editor, edit] = useState<Policy | "new">();
  const [closing, close] = useState<Policy>();
  const [notice, show] = useState("");
  const filterDate = useId();
  const context = useData<PolicyContext>(endpoint + "/context");
  const result = useData<Policy[]>(endpoint,revision);
  const businessDate = context.data?.businessDate;
  const effectiveOn = on ?? businessDate;
  const policies = result.data?.filter((policy) => all || !effectiveOn || policyStatus(policy,effectiveOn) === "Đang áp dụng");
  const policy = policies?.find((item) => item.id === selected) ?? policies?.[0];
  const latest = policy && !result.data?.some((item) => item.code === policy.code && item.revision > policy.revision);
  const schedules = context.data?.schedules ?? [];
  const done = (updated: Policy,text: string) => {
    select(updated.id);
    showAll(true);
    show(text);
    refresh((value) => value+1);
  };
  return <section className="management-ot-detail" aria-label="Chính sách và khung giờ tăng ca">
    {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
    {context.state}{result.state}
    {businessDate && effectiveOn && <div className="panel ws-panel overtime-policy-filter">
      <form className="management-ot-target" onSubmit={(event) => {
        event.preventDefault();
        setDate(field(new FormData(event.currentTarget),"on"));
      }}>
        <label htmlFor={filterDate}>Ngày tra cứu
          <DateTimeField id={filterDate} name="on" required defaultValue={effectiveOn} />
        </label>
        <button type="submit" className="button button-secondary">Tra cứu</button>
      </form>
      <label className="check"><input type="checkbox" checked={all} onChange={(event) => showAll(event.target.checked)} />Mọi phiên bản</label>
      {result.data && <button type="button" className="button button-primary" onClick={() => edit("new")}>Tạo chính sách</button>}
    </div>}
    {result.data && businessDate && effectiveOn && (policy ? <>
      <label className="overtime-policy-selection">Phiên bản chính sách
        <select value={policy.id} onChange={(event) => select(Number(event.target.value))}>
          {policies?.map((item) => <option key={item.id} value={item.id}>
            {item.code} · v{item.revision} · {item.name}
          </option>)}
        </select>
      </label>
      <section className="management-ot-detail">
        <div className="ws-tools overtime-policy-heading">
          <h2>Khung giờ tăng ca</h2>
          {latest && <button type="button" className="button button-secondary" onClick={() => edit(policy)}>Tạo phiên bản mới</button>}
          {latest && !policy.effectiveTo && <button type="button" className="button button-secondary" onClick={() => close(policy)}>Đóng hiệu lực</button>}
        </div>
        <div className="panel management-ot-list">
          <TableScroll label="Khung giờ áp dụng">
            <table><thead><tr>{["Loại ngày","Khung giờ","Lịch làm việc / Hiệu lực","Trạng thái"].map((column) =>
              <th scope="col" key={column}>{column}</th>)}</tr></thead>
              <tbody>{policy.windows.map(({ id,window,paidMultiplierText,conversionRateText }) => {
                const schedule = schedules.find((item) => item.id === window.scheduleId);
                return <tr key={id}>
                  <td>{dayLabels[window.dayContext]}</td>
                  <td>{windowTime(window.startTime)} – {windowTime(window.endTime)}<small>{types[window.compensationType]}
                    {paidMultiplierText && " · ×" + paidMultiplierText}
                    {conversionRateText && " · ×" + conversionRateText}</small></td>
                  <td>{schedule ? scheduleLabel(schedule) : "Lịch #" + window.scheduleId}
                    <small>Từ {date(policy.effectiveFrom)}{policy.effectiveTo ? " đến trước " + date(policy.effectiveTo) : " · Không giới hạn ngày kết thúc"}</small></td>
                  <td>{policyStatus(policy,effectiveOn)}</td>
                </tr>;
              })}</tbody></table>
          </TableScroll>
        </div>
      </section>
      <section className="management-ot-detail">
        <h2>Chính sách giới hạn tăng ca</h2>
        <dl className="panel ws-panel personal-ot-facts overtime-policy-limits">
          {limitFields.map(({ key,label }) => <div key={key}><dt>{label}</dt>
            <dd>{overtimeDuration(policy.limits[key]*60)}</dd></div>)}
          <div><dt>Thời lượng tối thiểu mỗi khoảng</dt><dd>{policy.minDetailMinutes == null ? "Không cấu hình" : overtimeDuration(policy.minDetailMinutes*60)}</dd></div>
          <div><dt>Số khoảng tối đa mỗi đơn</dt><dd>{policy.maxDetails}</dd></div>
          <div><dt>Số ngày cho phép khai lùi</dt><dd>{policy.backdateDays}</dd></div>
          <div><dt>Hạn xác nhận từ khi hết giờ đã duyệt</dt><dd>{overtimeDuration(policy.confirmationDeadlineMinutes*60)}</dd></div>
          {policy.limits.evidenceAssetId != null && <div><dt>Mã chứng từ ngoại lệ năm</dt><dd>#{policy.limits.evidenceAssetId}</dd></div>}
        </dl>
        <Alert type="info">Khung giờ trong cùng ngày từ 06:00 đến 22:00. Hạn mức tháng tối đa 40 giờ. Trên 200 giờ/năm cần chứng từ đã lưu, tối đa 300 giờ/năm.</Alert>
      </section>
    </> : <EmptyState title="Không có chính sách hiệu lực tại ngày tra cứu" description="Chọn ngày khác hoặc bật Mọi phiên bản để xem lịch sử chính sách." />)}
    {effectiveOn && <PolicyUsage key={effectiveOn} on={effectiveOn} revision={revision} />}
    {editor && businessDate && <PolicyEditor existing={editor === "new" ? undefined : editor} schedules={schedules}
      today={businessDate} close={() => edit(undefined)} publish={async (payload) => {
        const updated = await post<Policy>(endpoint,payload);
        done(updated,`Đã công bố ${updated.code} v${updated.revision}.`);
      }} />}
    {closing && businessDate && <ClosePolicy policy={closing} today={businessDate} close={() => close(undefined)}
      done={done} />}
  </section>;
}

function ClosePolicy({ policy, today, close, done }: {
  policy: Policy; today: string; close: () => void; done: (updated: Policy,text: string) => void;
}) {
  const end = useId();
  return <Command title="Đóng hiệu lực chính sách" containerClassName="management-ot-dialog" close={close} done={() => {}}
    submitLabel="Đóng hiệu lực" submit={async (form,requestKey,reason) => {
      const effectiveTo = field(form,"effectiveTo");
      if (effectiveTo < today || effectiveTo <= policy.effectiveFrom)
        throw Error("Ngày hết hiệu lực phải từ hôm nay trở đi và sau ngày bắt đầu của phiên bản.");
      const updated = await post<Policy>(`${endpoint}/${policy.id}/close`,{ requestKey,effectiveTo,reason });
      const text = `Đã đóng ${updated.code} v${updated.revision} từ ${date(effectiveTo)}.`;
      done(updated,text);
      return text;
    }}>
    <p>{policy.code} · v{policy.revision} · {policy.name}</p>
    <label htmlFor={end}>Ngày hết hiệu lực (không bao gồm ngày này)
      <DateTimeField id={end} name="effectiveTo" required />
    </label>
  </Command>;
}

type Usage = {
  policy: { code: string; revision: number; monthMinutes: number; yearMinutes: number } | null;
  month: { confirmedSeconds: number; committedSeconds: number };
  year: { confirmedSeconds: number; committedSeconds: number };
};

function PolicyUsage({ on, revision }: { on: string; revision: number }) {
  const { can } = useAuth();
  const visible = can("overtime.view",nonSelfScopes);
  const [employeeId, lookup] = useState("");
  const result = useData<Usage>(visible && employeeId ? endpoint + "/limit-usage?" +
    new URLSearchParams({ employeeId,effectiveOn:on }) : null,revision);
  if (!visible) return null;
  const usage = result.data;
  return <section className="panel ws-panel management-ot-detail">
    <h2>Mức sử dụng của nhân viên</h2>
    <form className="management-ot-target overtime-policy-usage" onSubmit={(event) => {
      event.preventDefault();
      lookup(field(new FormData(event.currentTarget),"employeeId"));
    }}>
      <label>ID nhân viên<input name="employeeId" type="number" min={1} max={Number.MAX_SAFE_INTEGER} required /></label>
      <button type="submit" className="button button-secondary">Xem số liệu</button>
    </form>
    {result.state}
    {usage && <>
      <p>Dữ liệu trong phạm vi được xem · Ngày tra cứu {date(on)}
        {usage.policy ? ` · ${usage.policy.code} v${usage.policy.revision}` : " · Chưa có chính sách áp dụng cho lịch và loại ngày tra cứu"}</p>
      <dl className="personal-ot-facts overtime-policy-limits">
        <div><dt>Đã xác nhận trong tháng</dt><dd>{overtimeDuration(usage.month.confirmedSeconds)}
          {usage.policy && " / " + overtimeDuration(usage.policy.monthMinutes*60)}</dd></div>
        <div><dt>Đã xác nhận trong năm</dt><dd>{overtimeDuration(usage.year.confirmedSeconds)}
          {usage.policy && " / " + overtimeDuration(usage.policy.yearMinutes*60)}</dd></div>
      </dl>
    </>}
  </section>;
}
