import { useState } from "react";
import { Modal, EmptyState } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "./data";
import { date, duration, eventTime, label, nextDate, time } from "./format";
import type { Calculation, Day, Overview, Result, Shift } from "./types";

export interface HistoryRow {
  day: Day;
  shift: Shift;
  result?: Result;
}
interface Page<T> {
  page: number;
  size: number;
  total: number;
  items: T[];
}
interface LogVersion {
  eventAt: string;
  revisionNo: number;
  reason: string | null;
  voided: boolean;
  recordedAt: string;
}
interface Log {
  logId: number;
  source: string;
  eventType: string;
  status: string;
  effective: LogVersion;
}
interface LogHistory {
  source: string;
  eventType: string;
  excluded: boolean;
  raw: LogVersion;
  effective: LogVersion;
  revisions: Page<LogVersion>;
  relatedWorkDates: string[];
}

function historyRows(data: Overview): HistoryRow[] {
  return data.days
    .filter((day) => day.workDate <= data.businessDate)
    .flatMap((day) =>
      day.shifts.map((shift) => ({
        day,
        shift,
        result: day.attendance?.calculation?.results.find(
          (r) => r.slot === shift.slot,
        ),
      })),
    )
    .sort(
      (a, b) =>
        b.day.workDate.localeCompare(a.day.workDate) ||
        (a.shift.slot === b.shift.slot
          ? 0
          : a.shift.slot === "MORNING_SHIFT"
            ? -1
            : 1),
    );
}
export function History({
  data,
  requestMissing,
  periodState,
}: {
  data: Overview;
  periodState?: string;
  requestMissing?: (row: HistoryRow | true) => void;
}) {
  const [slot, setSlot] = useState(""),
    [status, setStatus] = useState("");
  const [page, setPage] = useState(0),
    [selected, select] = useState<HistoryRow>();
  const [search, find] = useState(""),
    [picked, pick] = useState("");
  const normalize = (s: string) =>
    s.trim().toLocaleLowerCase("vi").normalize("NFD").replace(/\p{M}/gu, "");
  const text = normalize(search);
  const rows = historyRows(data).filter(
    (r) =>
      normalize(date(r.day.workDate) + " " + label(r.shift.slot)).includes(
        text,
      ) &&
      (!slot || r.shift.slot === slot) &&
      (!status ||
        r.result?.completion === status ||
        r.result?.presence === status ||
        r.day.attendance?.status === status),
  );
  const lastPage = Math.max(0, Math.ceil(rows.length / 6) - 1),
    current = Math.min(page, lastPage);
  const visible = rows.slice(current * 6, current * 6 + 6);
  const keyOf = (r: HistoryRow) => r.day.workDate + r.shift.slot;
  const row = visible.find((r) => keyOf(r) === picked);
  function reset() {
    pick("");
    setPage(0);
  }
  return (
    <div className="ma-history-column">
      <section className="panel ma-panel ma-history ma-log">
        <div className="ma-heading">
          <h2>Lịch sử chấm công</h2>
          <span className="ma-tag">
            {periodState ? label(periodState) : "Tùy chọn"}
          </span>
        </div>
        <p>
          {date(data.from)} – {date(nextDate(data.to, -1))}
        </p>
        <div className="ma-toolbar ma-filters">
          <input
            aria-label="Tìm ngày hoặc ca"
            type="search"
            value={search}
            onChange={(e) => {
              find(e.target.value);
              reset();
            }}
            placeholder="Tìm ngày hoặc ca…"
          />
          <select
            aria-label="Ca làm việc"
            value={slot}
            onChange={(e) => {
              setSlot(e.target.value);
              reset();
            }}
          >
            <option value="">Tất cả ca</option>
            {["MORNING_SHIFT", "AFTERNOON_SHIFT"].map((s) => (
              <option key={s} value={s}>
                {label(s)}
              </option>
            ))}
          </select>
          <select
            aria-label="Trạng thái"
            value={status}
            onChange={(e) => {
              setStatus(e.target.value);
              reset();
            }}
          >
            <option value="">Tất cả trạng thái</option>
            {[
              "COMPLETE",
              "INCOMPLETE",
              "NO_ATTENDANCE",
              "ATTENDED",
              "ABSENT",
              "EXCUSED_LEAVE",
              "NOT_REQUIRED",
              "NOT_CALCULATED",
              "STALE",
            ].map((s) => (
              <option key={s} value={s}>
                {label(s)}
              </option>
            ))}
          </select>
        </div>
        {!rows.length ? (
          <EmptyState
            title="Chưa có ca phù hợp"
            description="Thay đổi khoảng ngày hoặc bộ lọc để xem dữ liệu."
          />
        ) : (
          <>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    {[
                      "Ngày",
                      "Ca",
                      "Vào",
                      "Ra",
                      "Thời gian",
                      "Kết quả",
                      "Lượt / vi phạm",
                    ].map((h, i) => (
                      <th key={i}>{h}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {visible.map((r) => (
                    <tr
                      key={keyOf(r)}
                      className={row === r ? "ma-picked" : undefined}
                      onClick={() => pick(keyOf(r))}
                    >
                      <td data-label="Ngày">
                        <label>
                          <input
                            type="radio"
                            name="shift"
                            aria-label={
                              date(r.day.workDate) + " " + label(r.shift.slot)
                            }
                            checked={row === r}
                            onChange={() => pick(keyOf(r))}
                          />
                          {date(r.day.workDate).slice(0, 5)}
                        </label>
                      </td>
                      <td
                        data-label="Ca"
                        title={
                          time(r.shift.startTime) + "–" + time(r.shift.endTime)
                        }
                      >
                        {label(r.shift.slot)}
                      </td>
                      <td data-label="Vào">
                        {eventTime(r.result?.effectiveCheckIn)}
                      </td>
                      <td data-label="Ra">
                        {eventTime(r.result?.effectiveCheckOut)}
                      </td>
                      <td data-label="Thời gian">
                        {duration(r.result?.normalWorkingSeconds)}
                      </td>
                      <td data-label="Kết quả">
                        {r.result
                          ? label(r.result.presence)
                          : label(r.day.attendance?.status)}
                      </td>
                      <td data-label="Lượt / vi phạm">
                        {r.result ? label(r.result.completion) : "—"}
                        <small>
                          {[
                            r.result?.lateViolation && "Đi muộn",
                            r.result?.earlyLeaveViolation && "Về sớm",
                          ]
                            .filter(Boolean)
                            .join(" · ")}
                        </small>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pager
              page={current}
              total={rows.length}
              size={6}
              change={(p) => {
                pick("");
                setPage(p);
              }}
            />
            <button
              className="button button-secondary"
              disabled={!row}
              onClick={() => select(row)}
            >
              Xem chi tiết ca đã chọn
            </button>
          </>
        )}
        {data.summary.unavailableDays > 0 && (
          <p className="ma-note">
            Thống kê gồm {data.summary.calculatedDays} ngày đã tính, còn{" "}
            {data.summary.unavailableDays} ngày chưa có kết quả. Đây là giờ ghi
            nhận, chưa phải công hưởng lương.
          </p>
        )}
        {selected && (
          <AttendanceDetail
            row={selected}
            periods={data.periods}
            close={() => select(undefined)}
            requestMissing={
              requestMissing
                ? () => {
                    select(undefined);
                    requestMissing(selected);
                  }
                : undefined
            }
          />
        )}
      </section>{" "}
      {requestMissing && (
        <div className="ma-missing">
          <button
            className="button button-secondary"
            onClick={() => requestMissing(row ?? true)}
          >
            Đề nghị bổ sung chấm công
          </button>
        </div>
      )}
    </div>
  );
}
export function Pager({
  page,
  total,
  size,
  change,
}: {
  page: number;
  total: number;
  size: number;
  change: (n: number) => void;
}) {
  return (
    <div className="ma-toolbar ma-pager">
      <span>
        {total
          ? `${page * size + 1}–${Math.min((page + 1) * size, total)} / ${total}`
          : "Chưa có dữ liệu"}
      </span>
      <button
        className="button button-secondary"
        disabled={!page}
        onClick={() => change(page - 1)}
      >
        Trước
      </button>
      <button
        className="button button-secondary"
        disabled={(page + 1) * size >= total}
        onClick={() => change(page + 1)}
      >
        Sau
      </button>
    </div>
  );
}
function EvidenceSource({ path, source }: { path: string; source?: string }) {
  const detail = useData<LogHistory>(source ? null : path);
  return (
    <>{source ? label(source) : (detail.state ?? label(detail.data?.source))}</>
  );
}
function AttendanceDetail({
  row,
  periods,
  close,
  requestMissing,
}: {
  row: HistoryRow;
  periods: Overview["periods"];
  close: () => void;
  requestMissing?: () => void;
}) {
  const { account } = useAuth();
  const [logId, setLog] = useState<number>();
  const [page, setPage] = useState(0),
    [historyPage, setHistoryPage] = useState(0);
  const path = `/api/attendance/employees/${account!.employeeId}`;
  const interval = new URLSearchParams({
    from: row.day.workDate,
    to: nextDate(row.day.workDate),
    page: String(page),
    size: "10",
  });
  const logs = useData<{ logs: Page<Log> }>(
    logId ? null : `${path}/logs?${interval}`,
  );
  const history = useData<{
    calculations: Page<Calculation & { calculatedAt: string }>;
  }>(
    logId
      ? null
      : `${path}/results/history?${new URLSearchParams({ from: row.day.workDate, to: nextDate(row.day.workDate), page: String(historyPage), size: "5" })}`,
  );
  const r = row.result,
    calculation = row.day.attendance?.calculation;
  const matches = calculation?.matches.filter((m) => m.slot === row.shift.slot);
  return (
    <Modal
      title={logId ? `Nguồn log #${logId}` : "Chi tiết chấm công"}
      onClose={close}
      containerClassName={logId ? "ma-dialog" : "ma-dialog ma-evidence"}
    >
      {logId ? (
        <LogDetails
          path={`${path}/logs/${logId}`}
          back={() => setLog(undefined)}
        />
      ) : (
        <>
          <dl className="ma-detail">
            <dt>Ngày công / ca</dt>
            <dd>
              {date(row.day.workDate)} · {label(row.shift.slot)}
            </dd>
            <dt>Giờ theo lịch</dt>
            <dd>
              {time(row.shift.startTime)}–{time(row.shift.endTime)}
            </dd>
            <dt>Giờ vào / ra hiệu lực</dt>
            <dd>
              {eventTime(r?.effectiveCheckIn)} /{" "}
              {eventTime(r?.effectiveCheckOut)}
            </dd>
            <dt>Lượt / kết quả</dt>
            <dd>
              {r
                ? `${label(r.completion)} / ${label(r.presence)}`
                : label(row.day.attendance?.status)}
            </dd>
            <dt>Yêu cầu chấm công</dt>
            <dd>{label(r?.requirement)}</dd>
            <dt>Kỳ công liên quan</dt>
            <dd>
              {periods
                .filter(
                  (p) =>
                    row.day.workDate >= p.startDate &&
                    row.day.workDate <= p.endDate,
                )
                .map(
                  (p) =>
                    `${date(p.startDate)}–${date(p.endDate)} · ${label(p.state)}`,
                )
                .join("; ") || "Chưa có kỳ công"}
            </dd>
            <dt>Muộn / về sớm</dt>
            <dd>
              {r?.lateSeconds == null
                ? "—"
                : `${Math.floor(r.lateSeconds / 60)} phút`}{" "}
              /{" "}
              {r?.earlyLeaveSeconds == null
                ? "—"
                : `${Math.floor(r.earlyLeaveSeconds / 60)} phút`}
            </dd>
          </dl>
          {!!row.day.diagnostics.length && (
            <p>{row.day.diagnostics.map(label).join(" · ")}</p>
          )}
          <h3>Dấu vết chấm công</h3>
          <p>Chỉ đọc. Giờ vào và ra hiệu lực được chọn từ các lượt khớp ca.</p>
          {logs.state ??
            (!matches ? (
              <p>Chưa tính công nên chưa xác định được lượt khớp ca.</p>
            ) : !matches.length ? (
              <p>Không có lượt khớp ca này.</p>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>Sự kiện</th>
                      <th>Giờ</th>
                      <th>Nguồn</th>
                      <th>Khớp ca</th>
                    </tr>
                  </thead>
                  <tbody>
                    {matches.map((m) => (
                      <tr key={m.logId}>
                        <td>
                          <button
                            className="text-button"
                            onClick={() => setLog(m.logId)}
                          >
                            {label(m.eventType)}
                          </button>
                        </td>
                        <td>{eventTime(m.eventAt)}</td>
                        <td>
                          <EvidenceSource
                            path={`${path}/logs/${m.logId}`}
                            source={
                              logs.data?.logs.items.find(
                                (l) => l.logId === m.logId,
                              )?.source
                            }
                          />
                        </td>
                        <td>{label(m.status)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ))}
          {row.day.attendance?.openBlockingIssues.map((issue) => (
            <p className="ma-blocker" key={issue.id}>
              {label(issue.code)}
            </p>
          ))}
          {r?.completion === "INCOMPLETE" &&
            !row.day.attendance?.openBlockingIssues.length && (
              <p>
                Thiếu{" "}
                {r.effectiveCheckIn
                  ? "giờ ra"
                  : r.effectiveCheckOut
                    ? "giờ vào"
                    : "lượt chấm công"}
                . Bạn có thể đề nghị bổ sung nếu đủ điều kiện.
              </p>
            )}
          <details>
            <summary>Thông tin thêm và các lượt trong ngày</summary>
            <dl className="ma-detail">
              <dt>Lịch làm việc</dt>
              <dd>{row.day.scheduleName ?? "Chưa xác định"}</dd>
              <dt>Thời gian làm việc bình thường</dt>
              <dd>{duration(r?.normalWorkingSeconds)}</dd>
              <dt>Nguồn kết quả</dt>
              <dd>
                {calculation
                  ? `${calculation.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} · phiên ${calculation.revisionNo}`
                  : "Chưa có phiên hiện hành"}
              </dd>
            </dl>
            {logs.state ??
              (logs.data && (
                <>
                  <div className="table-wrap">
                    <table>
                      <thead>
                        <tr>
                          <th>Sự kiện</th>
                          <th>Thời điểm</th>
                          <th>Nguồn</th>
                          <th>Trạng thái</th>
                          <th>Khớp ca</th>
                          <th></th>
                        </tr>
                      </thead>
                      <tbody>
                        {logs.data.logs.items.map((log) => (
                          <tr key={log.logId}>
                            <td>{label(log.eventType)}</td>
                            <td>{timestamp(log.effective.eventAt)}</td>
                            <td>{label(log.source)}</td>
                            <td>{label(log.status)}</td>
                            <td>
                              {label(
                                calculation?.matches.find(
                                  (m) => m.logId === log.logId,
                                )?.status,
                              )}
                            </td>
                            <td>
                              <button
                                className="text-button"
                                onClick={() => setLog(log.logId)}
                              >
                                Nguồn log #{log.logId}
                              </button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  {!logs.data.logs.total && (
                    <p>Chưa có lượt chấm công trong ngày.</p>
                  )}
                  {logs.data.logs.total > 10 && (
                    <Pager
                      page={page}
                      total={logs.data.logs.total}
                      size={10}
                      change={setPage}
                    />
                  )}
                </>
              ))}
          </details>
          <details>
            <summary>Lịch sử tính công</summary>
            {history.state ??
              (history.data && (
                <>
                  {history.data.calculations.items.map((v) => (
                    <p key={v.sourceType + v.id}>
                      {v.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} ·
                      phiên {v.revisionNo} · {timestamp(v.calculatedAt)} ·{" "}
                      {v.current ? "Hiện hành" : "Lịch sử"}
                    </p>
                  ))}
                  {!history.data.calculations.total && (
                    <p>Chưa có phiên tính công.</p>
                  )}
                  <Pager
                    page={historyPage}
                    total={history.data.calculations.total}
                    size={5}
                    change={setHistoryPage}
                  />
                </>
              ))}
          </details>
          <footer className="ma-toolbar">
            <button
              className="button button-secondary"
              data-cancel
              onClick={close}
            >
              Đóng
            </button>
            {requestMissing && (
              <button
                className="button button-primary"
                onClick={requestMissing}
              >
                Đề nghị bổ sung chấm công
              </button>
            )}
          </footer>
        </>
      )}
    </Modal>
  );
}
function LogDetails({ path, back }: { path: string; back: () => void }) {
  const [page, setPage] = useState(0);
  const log = useData<LogHistory>(`${path}?page=${page}&size=10`);
  return (
    <>
      {log.state ??
        (log.data && (
          <>
            <dl className="ma-detail">
              <dt>Sự kiện / nguồn</dt>
              <dd>
                {label(log.data.eventType)} / {label(log.data.source)}
              </dd>
              <dt>Thời điểm gốc</dt>
              <dd>{timestamp(log.data.raw.eventAt)}</dd>
              <dt>Thời điểm hiệu lực</dt>
              <dd>{timestamp(log.data.effective.eventAt)}</dd>
              <dt>Hiệu lực</dt>
              <dd>
                {log.data.excluded
                  ? "Đã loại khỏi tính công, giữ nguyên log gốc"
                  : log.data.effective.voided
                    ? "Đã hủy hiệu lực"
                    : "Đang được giữ làm bằng chứng"}
              </dd>
              <dt>Ngày liên quan</dt>
              <dd>{log.data.relatedWorkDates.map(date).join(", ")}</dd>
            </dl>
            <h3>Lịch sử hiệu chỉnh</h3>
            {log.data.revisions.items.map((v) => (
              <p key={v.revisionNo}>
                Phiên {v.revisionNo} · {timestamp(v.eventAt)} ·{" "}
                {v.voided ? "Hủy hiệu lực" : "Hiệu chỉnh"} · {v.reason}
              </p>
            ))}
            {!log.data.revisions.total && <p>Chưa có hiệu chỉnh.</p>}
            <Pager
              page={page}
              total={log.data.revisions.total}
              size={10}
              change={setPage}
            />
          </>
        ))}
      <button className="button button-secondary" onClick={back}>
        Quay lại ca làm việc
      </button>
    </>
  );
}
