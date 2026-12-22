import { useState } from "react";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { DateTimeField } from "../../components/DateTimeField";
export type Props = { revision: number; done: (text: string) => void };
export type Policy = {
  id: number;
  name: string;
  revisionNo: number;
  code: string;
  monthlyAccrualDays: number;
  annualEntitlementDays: number;
  maxCarryForwardDays: number;
  effectiveFrom: string;
  effectiveTo: string | null;
};
export const policies = "/api/leave/policies";
export function Policies({ revision, done }: Props) {
  const { data, state } = useData<Policy[]>(policies, revision);
  const [edit, set] = useState<Policy | "new">();
  return (
    <div className="panel ws-panel">
      <div className="ws-tools">
        <h2>Chính sách phép năm</h2>
        <button className="button button-primary" onClick={() => set("new")}>
          Tạo chính sách
        </button>
      </div>
      {state}
      {data && !data.length && <p>Chưa có chính sách phép năm.</p>}
      {data?.map((p) => (
        <div key={p.id} className="am-line">
          <span>
            <strong>{p.name}</strong>
            <small>
              {p.code} · Phiên {p.revisionNo} · #{p.id}
            </small>
            {date(p.effectiveFrom)}{" "}
            {p.effectiveTo ? "đến trước " + date(p.effectiveTo) : "trở đi"}
          </span>
          <span>
            {p.monthlyAccrualDays} ngày/tháng · {p.annualEntitlementDays}{" "}
            ngày/năm<small>Chuyển tối đa {p.maxCarryForwardDays} ngày</small>
          </span>
          {!p.effectiveTo && (
            <button className="text-button" onClick={() => set(p)}>
              Kết thúc
            </button>
          )}
        </div>
      ))}
      {edit && (
        <Command
          title={
            edit === "new" ? "Tạo chính sách phép năm" : "Kết thúc " + edit.code
          }
          close={() => set(undefined)}
          done={done}
          submit={async (f, _, reason) => {
            if (edit === "new") {
              const code = field(f, "code"),
                name = field(f, "name");
              if (!code || !name)
                throw new Error("Cần nhập mã và tên chính sách.");
              const r = await post<Policy>(policies, {
                code,
                name,
                effectiveFrom: field(f, "start"),
                monthlyAccrualDays: Number(field(f, "monthly")),
                maxCarryForwardDays: Number(field(f, "carry")),
                reason,
              });
              return "Đã tạo chính sách " + r.code + " · Phiên " + r.revisionNo;
            }
            const effectiveTo = field(f, "end");
            if (effectiveTo <= edit.effectiveFrom)
              throw new Error("Ngày kết thúc phải sau ngày hiệu lực.");
            await post(policies + "/" + edit.id + "/close", {
              effectiveTo,
              reason,
            });
            return "Đã đặt ngày kết thúc cho " + edit.code;
          }}
        >
          {edit === "new" ? (
            <>
              <label>
                Mã chính sách
                <input name="code" maxLength={50} required />
              </label>
              <label>
                Tên chính sách
                <input name="name" maxLength={150} required />
              </label>
              <label>
                Hiệu lực từ
                <DateTimeField name="start" required />
              </label>
              <label>
                Tích lũy mỗi tháng
                <select name="monthly">
                  <option value="1">1 ngày · 12 ngày/năm</option>
                  <option value="1.5">1,5 ngày · 18 ngày/năm</option>
                  <option value="2">2 ngày · 24 ngày/năm</option>
                </select>
              </label>
              <label>
                Ngày chuyển tối đa
                <input name="carry" type="number" required min="0" step="0.5" />
              </label>
            </>
          ) : (
            <>
              <p>
                Kiểm tra phân công trước khi kết thúc phiên {edit.revisionNo}.
              </p>
              <label>
                Đến trước ngày
                <DateTimeField name="end" required />
              </label>
            </>
          )}
        </Command>
      )}
    </div>
  );
}
