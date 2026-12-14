import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Modal } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { useData, post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { Command } from "./Command";
import { Pager, type Context, type Page } from "./Management";
import { resolutions, reviewOptions, type Resolution } from "./rules";

const codes: Record<string, string> = {
  INCOMPLETE: "Thiếu lượt",
  PENDING_MISSING_ATTENDANCE: "Chờ xử lý đơn quên công",
  LEAVE_ATTENDANCE_CONFLICT: "Trùng lịch nghỉ",
  UNMATCHED: "Lượt chưa khớp ca",
  UNSCHEDULED_ATTENDANCE: "Chấm công ngoài lịch",
  ATTENDANCE_CYCLE_CONFIGURATION_ISSUE: "Vướng cấu hình chu kỳ",
  PENDING_CORRECTION: "Chờ hiệu chỉnh",
  ATTENDANCE_CALCULATION_PENDING: "Chờ tính công",
};
type Issue = {
  issueId: number;
  workDate: string;
  code: string;
  state: string;
  blocking: boolean;
  sourceType: string;
  runId: number | null;
  logId: number | null;
  shiftId: number | null;
  createdAt: string;
  resolution: Resolution | "SOURCE_RESOLVED" | null;
  resolvedAt: string | null;
};
type Detail = {
  issue: Issue;
  createdById: number;
  resolvedById: number | null;
  resolutionReason: string | null;
  periodId: number | null;
  missingRequestId: number | null;
  overtimeMatchId: number | null;
};
export function Exceptions(ctx: Context) {
  const [state, filter] = useState(""),
    [code, select] = useState(""),
    [page, turn] = useState(0),
    [issue, open] = useState<Issue>();
  const url = ctx.base + "/exceptions";
  const result = useData<{ issues: Page<Issue> }>(
    url +
      "?" +
      ctx.period +
      "&page=" +
      page +
      (state ? "&state=" + state : "") +
      (code ? "&code=" + code : ""),
  );
  const data = result.data?.issues;
  return (
    <>
      <div className="ws-tools">
        <label>
          Loại ngoại lệ
          <select
            value={code}
            onChange={(e) => {
              select(e.target.value);
              turn(0);
            }}
          >
            <option value="">Tất cả</option>
            {Object.entries(codes).map(([key, text]) => (
              <option value={key} key={key}>
                {text}
              </option>
            ))}
          </select>
        </label>
        <label>
          Trạng thái
          <select
            value={state}
            onChange={(e) => {
              filter(e.target.value);
              turn(0);
            }}
          >
            <option value="">Tất cả</option>
            <option value="OPEN">Đang mở</option>
            <option value="RESOLVED">Đã xử lý</option>
          </select>
        </label>
      </div>
      {result.state}
      {data && (
        <>
          {!data.total && <p>Không có ngoại lệ phù hợp.</p>}
          {data.items.map((i) => (
            <div key={i.issueId} className="am-line">
              <span>
                #{i.issueId} · {date(i.workDate)} · {codes[i.code] ?? i.code} ·{" "}
                {i.state === "OPEN"
                  ? i.blocking
                    ? "Chặn chốt công"
                    : "Đang mở"
                  : "Đã xử lý"}
              </span>
              <button className="text-button" onClick={() => open(i)}>
                Xem ngoại lệ
              </button>
            </div>
          ))}
          <Pager data={data} page={page} change={turn} />
        </>
      )}
      {issue && (
        <Review
          ctx={ctx}
          path={url + "/" + issue.issueId}
          day={issue.workDate}
          close={() => open(undefined)}
        />
      )}
    </>
  );
}
function Review({
  ctx,
  path,
  day,
  close,
}: {
  ctx: Context;
  path: string;
  day: string;
  close: () => void;
}) {
  const { can } = useAuth();
  const { data, state } = useData<Detail>(path + "/history?workDate=" + day);
  const i = data?.issue;
  const options =
    i && can("attendance.resolve_exception", nonSelfScopes)
      ? reviewOptions(i)
      : [];
  const [action, set] = useState<Resolution>();
  if (action && i && options.includes(action))
    return (
      <Command
        title={resolutions[action]}
        close={() => set(undefined)}
        done={ctx.done}
        submit={async (_, __, reason) => {
          await post(path + "/review", { resolution: action, reason });
          return (
            "Đã xử lý ngoại lệ #" + i.issueId + " · " + resolutions[action]
          );
        }}
      >
        <p>
          Nhân viên #{ctx.id} · {date(day)} · Ngoại lệ #{i.issueId}
        </p>
        <p>
          {
            {
              ACCEPT_AS_INCOMPLETE:
                "Chỉ thực hiện trong kỳ đang rà soát (REVIEWING). Kết quả vẫn là thiếu lượt, không tự bổ sung giờ công.",
              ATTENDANCE_CORRECTION:
                "Máy chủ sẽ tính lại và kiểm tra lượt bị loại khỏi kết quả.",
              MATCHED_TO_OVERTIME:
                "Cần tăng ca đã duyệt bao phủ đủ khoảng vào và ra.",
              ACKNOWLEDGED_NO_ACTION:
                "Đóng ngoại lệ mà không thay đổi lượt công.",
            }[action]
          }
        </p>
      </Command>
    );
  return (
    <Modal title={"Ngoại lệ ngày " + date(day)} onClose={close}>
      <div className="am-detail">
        {state}
        {data && i && (
          <>
            <h3>
              #{i.issueId} · {codes[i.code] ?? i.code}
            </h3>
            <p>
              {timestamp(i.createdAt)} ·{" "}
              {i.state === "RESOLVED"
                ? "Đã xử lý"
                : i.blocking
                  ? "Chặn chốt công"
                  : "Đang mở"}
            </p>
            {data.periodId && <p>Kỳ công #{data.periodId}</p>}
            {i.shiftId && <p>Ca #{i.shiftId}</p>}
            {i.logId && <p>Lượt #{i.logId}</p>}
            {i.runId && (
              <p>
                Lần tính #{i.runId} · {i.sourceType}
              </p>
            )}
            {data.missingRequestId && (
              <p>Đơn quên công #{data.missingRequestId}</p>
            )}
            {data.overtimeMatchId && (
              <p>Đối chiếu tăng ca #{data.overtimeMatchId}</p>
            )}
            {i.resolution && (
              <p>
                {i.resolution === "SOURCE_RESOLVED"
                  ? "Đã xử lý tại nguồn"
                  : resolutions[i.resolution]}{" "}
                · {i.resolvedAt && timestamp(i.resolvedAt)} ·{" "}
                {data.resolutionReason}
              </p>
            )}
            {i.state === "OPEN" && !reviewOptions(i).length && (
              <p>
                {i.code === "PENDING_MISSING_ATTENDANCE"
                  ? "Kiểm tra đơn ở mục Đơn quên công."
                  : "Cần xử lý tại nguồn trước khi kiểm tra lại."}
              </p>
            )}
            {options.map((o) => (
              <button
                key={o}
                className="button button-secondary"
                onClick={() => set(o)}
              >
                {resolutions[o]}
              </button>
            ))}
          </>
        )}
      </div>
    </Modal>
  );
}
