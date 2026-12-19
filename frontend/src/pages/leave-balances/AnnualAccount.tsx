import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { date, nextDate } from "../my-attendance/format";
import { AnnualAdjustment } from "./AnnualDialogs";
import { AnnualMovements } from "./AnnualMovements";
import { employeeLabel } from "./assignmentData";
import { annualIssueLabels, annualUrl, days, signedDays, type AnnualEntry, type AnnualSelection, type AnnualWorkspace } from "./annualData";
import type { Props } from "./Policies";
import { entryAction } from "./units";

const kinds: Record<string, string> = {
  ACCRUAL: "Tích lũy", ADJUSTMENT: "Điều chỉnh", CARRY_FORWARD: "Chuyển phép",
  PRIOR_YEAR_RELEASE: "Hoàn giữ chỗ năm trước", RESERVE: "Giữ chỗ", RELEASE: "Giải phóng giữ chỗ",
  REVERSAL: "Bút toán đảo", CANCELLATION_REFUND: "Hoàn do hủy đơn",
};

export function AnnualAccount({ selection, revision, done, back, initialize }: Props & {
  selection: AnnualSelection;
  back: () => void;
  initialize: () => void;
}) {
  const { account } = useAuth();
  const { data, state } = useData<AnnualWorkspace>(annualUrl(selection) + "/workspace", revision);
  const [action, edit] = useState<AnnualEntry | "new">();
  const [page, turn] = useState(0);
  const balance = data?.balance;
  const lastPage = Math.max(0, Math.ceil((data?.entries.length ?? 0) / 10) - 1);
  const currentPage = Math.min(page, lastPage);
  const entries = data?.entries.slice(currentPage * 10, currentPage * 10 + 10);
  const reversed = new Set(data?.entries.map((entry) => entry.reversedEntry));
  function saved(notice: string) {
    turn(0);
    done(notice);
  }
  return (
    <section className="annual-account" aria-label="Chi tiết quỹ phép năm">
      <div><button type="button" className="button button-secondary" onClick={back}>Về danh sách quỹ</button></div>
      {state}
      {data && (
        <>
          <dl className="annual-meta">
            <div><dt>Nhân viên</dt><dd>{employeeLabel(data.employee)}</dd></div>
            <div><dt>Năm phép</dt><dd>{date(data.yearStart)} – {date(nextDate(data.nextYearStart, -1))}</dd></div>
            <div><dt>Chính sách đối chiếu</dt><dd>{data.policy
              ? data.policy.code + " · Phiên " + data.policy.revisionNo + " tại " + date(data.policy.basisDate)
              : "Chưa xác minh"}</dd></div>
          </dl>
          {balance ? (
            <>
              <div className="summary-grid leave-type-summary" role="group" aria-label="Số dư quỹ phép">
                {[
                  ["Đã tích lũy", balance.entitled], ["Đã dùng", balance.used],
                  ["Đang giữ chỗ", balance.pending], ["Khả dụng", balance.available],
                ].map(([label, value]) => (
                  <div key={label}>{label}<strong>{days(Number(value))}</strong></div>
                ))}
              </div>
              <dl className="annual-meta">
                <div><dt>Chuyển từ năm trước</dt><dd>{days(balance.carryForward)}</dd></div>
                <div><dt>Điều chỉnh</dt><dd>{signedDays(balance.adjustment)}</dd></div>
                <div><dt>Giữ chỗ từ năm trước</dt><dd>{days(balance.priorYearPendingReserve)}</dd></div>
              </dl>
              {balance.closed && <Alert type="info">Kỳ này đã chốt chuyển phép.</Alert>}
              {balance.issues.map((issue) => (
                <Alert type="warning" key={issue.operation + issue.basisDate}>
                  {date(issue.basisDate)} · {annualIssueLabels[issue.code] ?? issue.code}
                </Alert>
              ))}
              <section className="panel annual-section" aria-label="Lịch sử giao dịch">
                <h2>Lịch sử giao dịch</h2>
                {entries?.length ? (
                  <TableScroll label="Sổ giao dịch phép năm">
                    <table>
                      <thead><tr>
                        {["Tham chiếu", "Loại giao dịch", "Số ngày", "Khả dụng trước / sau", "Thao tác"].map((label) => (
                          <th scope="col" key={label}>{label}</th>
                        ))}
                      </tr></thead>
                      <tbody>
                        {entries.map((entry) => (
                          <tr key={entry.entryNo}>
                            <td><strong>#{entry.entryNo}</strong><small>{date(entry.businessDate)}</small></td>
                            <td>{kinds[entry.kind] ?? entry.kind}
                              {entry.reversedEntry !== null && <small>Đảo giao dịch #{entry.reversedEntry}</small>}
                              {reversed.has(entry.entryNo) && <small>Đã đảo</small>}
                            </td>
                            <td>{signedDays(entry.amount)}</td>
                            <td>{days(entry.availableBefore)} → {days(entry.availableAfter)}</td>
                            <td>
                              {data.canAdjust && entryAction({ ...entry, sourceEntry: null }, true, reversed) ? (
                                <button type="button" className="text-button"
                                  aria-label={(entry.kind === "ACCRUAL" ? "Đảo tích lũy" : "Đảo điều chỉnh") + " #" + entry.entryNo}
                                  onClick={() => edit(entry)}>{entry.kind === "ACCRUAL" ? "Đảo tích lũy" : "Đảo điều chỉnh"}</button>
                              ) : "—"}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </TableScroll>
                ) : <p>Chưa có giao dịch.</p>}
                {lastPage > 0 && (
                  <Pagination label="Phân trang giao dịch"
                    onPrevious={currentPage > 0 ? () => turn(currentPage - 1) : undefined}
                    onNext={currentPage < lastPage ? () => turn(currentPage + 1) : undefined}>
                    Trang {currentPage + 1} / {lastPage + 1}
                  </Pagination>
                )}
              </section>
              {data.canAdjust && <div><button type="button" className="button button-primary" onClick={() => edit("new")}>Điều chỉnh quỹ phép</button></div>}
              <section className="panel annual-section" aria-label="Lịch sử kiểm toán">
                <h2>Lịch sử kiểm toán</h2>
                <ul className="leave-assignment-events">
                  {data.opening && (
                    <li>
                      <strong>Khởi tạo quỹ</strong>
                      <small>{timestamp(data.opening.recordedAt, data.timezone)} · Tài khoản #{data.opening.actorId}</small>
                      {data.opening.reason && <span>{data.opening.reason}</span>}
                    </li>
                  )}
                  {entries?.map((entry) => (
                    <li key={entry.entryNo}>
                      <strong>#{entry.entryNo} · {kinds[entry.kind] ?? entry.kind}</strong>
                      <small>{timestamp(entry.recordedAt, data.timezone)} · Tài khoản #{entry.actorId}</small>
                      <span>{entry.reason}</span>
                    </li>
                  ))}
                </ul>
              </section>
              {!balance.closed && account?.employeeId !== selection.id &&
                <AnnualMovements selection={selection} done={saved} />}
              {data.canAdjust && action && (
                <AnnualAdjustment workspace={data} balance={balance} entry={action === "new" ? undefined : action}
                  close={() => edit(undefined)} done={saved} />
              )}
            </>
          ) : (
            <>
              <EmptyState title="Chưa có quỹ phép cho kỳ này"
                description={data.initializationBlocker ?? "Có thể khởi tạo quỹ cho kỳ đã xác minh."} />
              <div><button type="button" className="button button-primary" disabled={Boolean(data.initializationBlocker)}
                onClick={initialize}>Khởi tạo quỹ phép năm</button></div>
            </>
          )}
        </>
      )}
    </section>
  );
}
