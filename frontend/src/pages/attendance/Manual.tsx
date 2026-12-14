import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { field } from "./field";
import { post } from "../my-attendance/data";
import { Command } from "./Command";
import type { Context, Log } from "./Management";
import { DateTimeField } from "../../components/DateTimeField";
import { eventTime, label, proposedInstant } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
export function Manual({ ctx, log }: { ctx: Context; log?: Log }) {
  const { can } = useAuth();
  const [action, set] = useState("");
  if (log && (log.source !== "MANUAL" || log.effective.voided)) return null;
  const cancel = action === "Hủy lượt";
  return (
    <>
      {!log && can("attendance.manual_entry", nonSelfScopes) && (
        <button
          className="button button-secondary"
          onClick={() => set("Nhập thủ công")}
        >
          Nhập thủ công
        </button>
      )}
      {log && can("attendance.edit_manual_log", nonSelfScopes) && (
        <button className="text-button" onClick={() => set("Sửa lượt")}>
          Sửa lượt
        </button>
      )}
      {log && can("attendance.void_manual_log", nonSelfScopes) && (
        <button className="text-button" onClick={() => set("Hủy lượt")}>
          Hủy lượt
        </button>
      )}
      {action && (
        <Command
          title={action + " · Nhân viên #" + ctx.id}
          close={() => set("")}
          done={ctx.done}
          submit={async (f, idempotencyKey, reason) => {
            const workDate = cancel && log ? log.workDate : field(f, "day");
            const body = {
              workDate,
              idempotencyKey,
              reason,
              evidenceAssetId: Number(field(f, "asset")) || undefined,
              ...(log
                ? { expectedRevisionNo: log.effective.revisionNo }
                : { eventType: field(f, "eventType") }),
              ...(!cancel && {
                eventAt: proposedInstant(workDate, field(f, "clock"), "+07:00"),
                expectedWorkDate: log?.workDate,
              }),
            };
            const result = await post<{
              id: number;
              calculation?: { status: string; pendingCode: string };
            }>(
              ctx.base +
                "/manual-logs" +
                (log
                  ? "/" + log.logId + (cancel ? "/void" : "/revisions")
                  : ""),
              body,
            );
            return (
              action +
              " thành công · Lượt #" +
              (log?.logId ?? result.id) +
              (result.calculation?.pendingCode
                ? " · " + label(result.calculation.pendingCode)
                : "") +
              " · Kiểm tra lại kết quả ngày liên quan."
            );
          }}
        >
          {log ? (
            <p>
              #{log.logId} · {label(log.eventType)} ·{" "}
              {timestamp(log.effective.eventAt)} · Phiên{" "}
              {log.effective.revisionNo}
            </p>
          ) : (
            <label>
              Loại lượt
              <select name="eventType">
                <option value="CHECK_IN">Giờ vào</option>
                <option value="CHECK_OUT">Giờ ra</option>
              </select>
            </label>
          )}
          {cancel ? (
            <p>Lượt này sẽ bị loại khỏi tính công. Lịch sử vẫn được giữ.</p>
          ) : (
            <>
              <label>
                Ngày công
                <DateTimeField
                  name="day"
                  defaultValue={log?.workDate}
                  required
                />
              </label>
              <label>
                Giờ ghi nhận (Việt Nam)
                <DateTimeField
                  kind="time"
                  name="clock"
                  defaultValue={
                    log ? eventTime(log.effective.eventAt) : undefined
                  }
                  required
                />
              </label>
            </>
          )}
          <label>
            ID minh chứng đã lưu (nếu có)
            <input
              name="asset"
              type="number"
              min="1"
              max={Number.MAX_SAFE_INTEGER}
            />
          </label>
        </Command>
      )}
    </>
  );
}
