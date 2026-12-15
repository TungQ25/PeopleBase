import { useState } from "react";
import { Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { Decision, Dates } from "./shared";
import { range, span, type Period } from "./period";
import { readRate, unit, validatePeriod } from "./model";
type Event = {
  action: string;
  occurredAt: string;
  reason: string;
  successorId?: number;
  decisionAssetId: number | null;
  effectiveTo: string | null;
  actorId: number | null;
};
type Props = {
  path: string;
  row: Period & { id: number; componentCode?: string };
  employee: number;
  label: string;
  write: boolean;
  done: (notice: string) => void;
};
export function Changes({ path, row, employee, label, write, done }: Props) {
  const [op, set] = useState("");
  const { data, state } = useData<{ events: Event[] }>(
    op === "history" ? path + "/history?employeeId=" + employee : null,
  );
  const close = () => set("");
  const title = label + " #" + row.id + " · Nhân viên #" + employee;
  return (
    <>
      <button className="text-button" onClick={() => set("history")}>
        Lịch sử
      </button>
      {write && !row.effectiveTo && (
        <>
          {row.componentCode && (
            <button className="text-button" onClick={() => set("revise")}>
              Đổi mức
            </button>
          )}
          <button className="text-button" onClick={() => set("end")}>
            Kết thúc
          </button>
        </>
      )}
      {op === "history" && (
        <Modal title={title} onClose={close}>
          <div className="am-detail">
            <strong>{span(row)}</strong>
            {state}
            {data && !data.events.length && <p>Chưa có sự kiện.</p>}
            {data?.events.map((e, i) => (
              <div key={i}>
                <strong>
                  {timestamp(e.occurredAt)} · {e.action}
                </strong>
                <p>{e.reason}</p>
                {e.actorId && <span>Tài khoản #{e.actorId} </span>}
                {e.decisionAssetId && (
                  <span>· Quyết định #{e.decisionAssetId} </span>
                )}
                {e.effectiveTo && (
                  <span>· Đến trước {date(e.effectiveTo)} </span>
                )}
                {e.successorId && <span>· Mức mới #{e.successorId}</span>}
              </div>
            ))}
          </div>
        </Modal>
      )}
      {(op === "revise" || op === "end") && (
        <Command
          title={title}
          close={close}
          done={done}
          submit={async (f, _, reason) => {
            const expectedFrom = row.effectiveFrom,
              decisionAssetId = Number(field(f, "asset"));
            if (op === "end") {
              const effectiveTo = field(f, "to");
              validatePeriod(expectedFrom, effectiveTo);
              await post(path + "/end", {
                employeeId: employee,
                expectedFrom,
                effectiveTo,
                decisionAssetId,
                reason,
              });
              return (
                "Đã kết thúc " +
                label +
                " #" +
                row.id +
                " trước " +
                date(effectiveTo)
              );
            }
            const replacement = {
              employeeId: employee,
              rate: readRate(field(f, "rate")),
              decisionAssetId,
              reason,
              ...range(f),
            };
            validatePeriod(expectedFrom, replacement.effectiveFrom);
            const x = await post<{ id: number }>(path + "/revisions", {
              expectedFrom,
              replacement,
            });
            return "Đã tạo mức mới #" + x.id + " · " + span(replacement);
          }}
        >
          <p>Hiện tại · {span(row)}</p>
          {op === "end" ? (
            <label>
              Đến trước ngày
              <DateTimeField name="to" required />
            </label>
          ) : (
            <>
              <p>Mức cũ kết thúc ngay trước ngày hiệu lực của mức mới.</p>
              <label>
                Mức mới (VND / {unit(row.componentCode!)})
                <input name="rate" inputMode="numeric" required />
              </label>
              <Dates />
            </>
          )}
          <Decision />
        </Command>
      )}
    </>
  );
}
