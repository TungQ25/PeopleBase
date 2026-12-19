import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { Editor } from "../schedules/common";
import { post, scheduleName, useList } from "../schedules/data";
import type { Schedule } from "../schedules/Schedules";
import { checkInclusions, readCycleRule } from "./cycleRules";
import type { Cycle } from "./periodRules";

export function CycleRuleFields() {
  return (
    <>
      <label className="wide">Mã chu kỳ<input name="code" required maxLength={50} /></label>
      <fieldset className="wide ws-cycle-group">
        <legend>Quy tắc ngày trong tháng</legend>
        <label>Ngày bắt đầu<input name="startDay" type="number" required min={1} max={31} defaultValue={1} /></label>
        <label>Ngày kết thúc<input name="endDay" type="number" min={1} max={31} placeholder="Cuối tháng" /></label>
        <label className="wide">Tháng kết thúc
          <select name="endMonthOffset">
            <option value="0">Cùng tháng</option>
            <option value="1">Tháng sau</option>
          </select>
        </label>
      </fieldset>
    </>
  );
}

export function CycleScheduleField({ schedules, name, initial }: {
  schedules?: Schedule[];
  name: string;
  initial?: number;
}) {
  return (
    <label className="wide">
      {schedules ? "Phiên bản lịch làm việc" : "ID phiên bản lịch làm việc"}
      {schedules ? (
        <select name={name} required defaultValue={initial ?? ""}>
          <option value="">Chọn lịch</option>
          {schedules.map(s => <option key={s.id} value={s.id}>{scheduleName(s)} · #{s.id}</option>)}
        </select>
      ) : <input type="number" name={name} required min={1} max={Number.MAX_SAFE_INTEGER} defaultValue={initial} />}
    </label>
  );
}

export function CycleEditor({ schedules, close, saved }: {
  schedules?: Schedule[];
  close: () => void;
  saved: (cycle: Cycle) => void;
}) {
  const { account, can } = useAuth();
  const [rows, setRows] = useState([0]);
  const [from, setFrom] = useState("");
  const canReadSettings = account?.accountType === "SYSTEM_OWNER" &&
    can("organization_settings.view", ["ORGANIZATION"]);
  const settings = useList<{ businessTimezone: string }>(
    canReadSettings && from ? "/api/organization/settings/effective?date=" + from : null,
  );
  return (
    <Editor title="Tạo chu kỳ công" close={close} submit="Lưu chu kỳ"
      hint="Một phiên bản lịch chỉ thuộc một chu kỳ tại mỗi thời điểm. Hệ thống kiểm tra trùng hiệu lực và nguồn đã sử dụng khi lưu."
      save={async (values) => {
        const effectiveFrom = values.from;
        const effectiveTo = values.to || null;
        const rule = readCycleRule(values);
        const inclusions = rows.map(key => ({
          scheduleId: Number(values["schedule" + key]),
          effectiveFrom: values["from" + key] || effectiveFrom,
          effectiveTo: values["to" + key] || effectiveTo,
        }));
        checkInclusions(effectiveFrom, effectiveTo, inclusions);
        saved(await post<Cycle>("cycles", { ...rule, effectiveFrom, effectiveTo, inclusions, reason: values.reason }));
      }}>
      <CycleRuleFields />
      <div className="wide ws-cycle-inclusions">
        <h3>Lịch áp dụng</h3>
        <p>Để trống ngày của lịch để dùng hiệu lực chu kỳ.</p>
        {rows.map((key, index) => (
          <fieldset key={key} className="ws-cycle-group">
            <legend>Lịch áp dụng {index + 1}</legend>
            <CycleScheduleField schedules={schedules} name={"schedule" + key} />
            <label>Từ ngày<DateTimeField name={"from" + key} /></label>
            <label>Đến trước ngày<DateTimeField name={"to" + key} /></label>
            {rows.length > 1 && <div className="wide">
              <button type="button" className="text-button" onClick={() => setRows(rows.filter(row => row !== key))}>
                Bỏ lịch áp dụng {index + 1}
              </button>
            </div>}
          </fieldset>
        ))}
        <button type="button" className="text-button" onClick={() => setRows([...rows, Math.max(...rows) + 1])}>
          Thêm lịch áp dụng
        </button>
      </div>
      <label className="wide">Múi giờ nghiệp vụ
        <input readOnly value={settings.data?.businessTimezone ?? "Theo thiết lập đã duyệt vào ngày hiệu lực"} />
      </label>
      {settings.state && <div className="wide">{settings.state}</div>}
      <fieldset className="wide ws-cycle-group">
        <legend>Hiệu lực chu kỳ</legend>
        <label>Từ ngày tương lai<DateTimeField name="from" required onValue={setFrom} /></label>
        <label>Đến trước ngày<DateTimeField name="to" /></label>
      </fieldset>
    </Editor>
  );
}
