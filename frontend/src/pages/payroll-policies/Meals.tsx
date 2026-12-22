import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { Alert } from "../../components/Common";
import { post, useData } from "../my-attendance/data";
import { scheduleName } from "../schedules/data";
import type { Schedule } from "../schedules/Schedules";
import { root } from "./model";
import { Decision } from "./shared";
type Meal = {
  id: number;
  scheduleId: number;
  fullTime: boolean;
  decisionAssetId: number;
};
export function Meals({ id }: { id: number }) {
  const { can } = useAuth();
  const [expand, toggle] = useState(false),
    [open, set] = useState(false),
    [rev, refresh] = useState(0),
    [notice, show] = useState("");
  const path = root + "work-credit-policies/" + id + "/meal-schedules";
  const { state, data } = useData<Meal[]>(expand ? path : null, rev);
  const lookup = can("attendance.manage_schedule", organizationScope);
  const schedules = useData<Schedule[]>(
    expand && lookup ? "/api/attendance/work-schedules" : null,
  );
  return (
    <>
      <button
        className="text-button"
        aria-expanded={expand}
        onClick={() => toggle(!expand)}
      >
        Điều kiện ăn ca
      </button>
      {expand && (
        <div className="pp-box">
          <p>
            Áp dụng với lịch toàn thời gian và thời lượng đủ điều kiện trên 240
            phút. Loại trừ nhân viên bán thời gian.
          </p>
          {state}
          {schedules.state}
          {notice && <Alert type="success">{notice}</Alert>}
          {data?.length === 0 && <p>Chưa phân loại lịch cho phiên bản này.</p>}
          {data?.map((r) => {
            const s = schedules.data?.find((x) => x.id === r.scheduleId);
            return (
              <p key={r.id}>
                Lịch #{r.scheduleId} {s && scheduleName(s)} ·{" "}
                {r.fullTime ? "Toàn thời gian" : "Không toàn thời gian"} · Quyết
                định #{r.decisionAssetId}
              </p>
            );
          })}
          {data &&
            can("payroll.manage_work_credit_policy", organizationScope) && (
              <button
                className="button button-secondary"
                onClick={() => set(true)}
              >
                Phân loại lịch
              </button>
            )}
          {open && (
            <Command
              title={"Phân loại lịch · Chính sách công #" + id}
              close={() => set(false)}
              done={(s) => {
                show(s);
                refresh((x) => x + 1);
              }}
              submit={async (f, _, reason) => {
                const scheduleId = Number(field(f, "schedule"));
                await post(path, {
                  scheduleId,
                  fullTime: field(f, "mode") === "yes",
                  decisionAssetId: Number(field(f, "asset")),
                  reason,
                });
                return "Đã phân loại lịch #" + scheduleId;
              }}
            >
              <label>
                Lịch làm việc
                {lookup ? (
                  <select required defaultValue="" name="schedule">
                    <option value="">Chọn lịch chưa phân loại</option>
                    {schedules.data
                      ?.filter((s) => !data?.some((r) => r.scheduleId === s.id))
                      .map((s) => (
                        <option key={s.id} value={s.id}>
                          #{s.id} · {scheduleName(s)}
                        </option>
                      ))}
                  </select>
                ) : (
                  <input type="number" name="schedule" min="1" required />
                )}
              </label>
              <label>
                Phân loại
                <select name="mode" defaultValue="" required>
                  <option value="">Chọn phân loại</option>
                  <option value="yes">Toàn thời gian</option>
                  <option value="no">Không toàn thời gian</option>
                </select>
              </label>
              <p>
                Muốn thay đổi lịch đã phân loại, cần phiên bản chính sách mới.
              </p>
              <Decision />
            </Command>
          )}
        </div>
      )}
    </>
  );
}
