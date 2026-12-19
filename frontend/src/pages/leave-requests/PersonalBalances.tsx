import { days, signedDays, type AnnualBalance } from "../leave-balances/annualData";
import { compDuration, compHours } from "../leave-balances/compensatoryData";
import { date } from "../my-attendance/format";
import type { CompensatoryBalance } from "./data";

export function PersonalBalances({ annual, compensatory }: {
  annual: AnnualBalance | null;
  compensatory: CompensatoryBalance | null;
}) {
  return (
    <>
      <div className="summary-grid" role="group" aria-label="Tổng quan phép năm">
        {[
          ["Phép năm tích lũy", annual?.entitled],
          ["Phép năm đã dùng", annual?.used],
          ["Phép năm khả dụng", annual?.available],
          ["Phép năm giữ chỗ", annual?.pending],
        ].map(([label, value]) => (
          <div key={label}>
            {label}
            <strong>{typeof value === "number" ? days(value) : "—"}</strong>
            {annual && <span>Từ {date(annual.yearStart)}</span>}
          </div>
        ))}
      </div>
      <div className="personal-leave-balances">
        <section className="panel ws-panel" aria-label="Chi tiết phép năm">
          <h2>Phép năm</h2>
          {annual ? (
            <>
              {annual.closed && <span>Kỳ phép đã chốt</span>}
              <dl>
                <div><dt>Tích lũy</dt><dd>{days(annual.entitled)}</dd></div>
                <div><dt>Chuyển từ kỳ trước</dt><dd>{days(annual.carryForward)}</dd></div>
                <div><dt>Điều chỉnh</dt><dd>{signedDays(annual.adjustment)}</dd></div>
                <div><dt>Đã dùng</dt><dd>{days(annual.used)}</dd></div>
                <div><dt>Đang giữ chỗ</dt><dd>{days(annual.pending)}</dd></div>
                {annual.priorYearPendingReserve > 0 && (
                  <div><dt>Giữ chỗ của kỳ đã chốt</dt><dd>{days(annual.priorYearPendingReserve)}</dd></div>
                )}
                <div><dt>Khả dụng</dt><dd><strong>{days(annual.available)}</strong></dd></div>
              </dl>
            </>
          ) : <p>Chưa mở quỹ cho kỳ phép hiện tại.</p>}
        </section>
        <section className="panel ws-panel" aria-label="Chi tiết nghỉ bù">
          <h2>Nghỉ bù</h2>
          {compensatory ? (
            <dl>
              <div><dt>Khả dụng</dt><dd><strong>{compDuration(compensatory.availableSeconds)}</strong>
                {compensatory.availableSeconds > 0 && <small> ({compHours(compensatory.availableSeconds)})</small>}</dd></div>
              <div><dt>Đang giữ chỗ</dt><dd>{compDuration(compensatory.pendingSeconds)}</dd></div>
              <div><dt>Đã dùng</dt><dd>{compDuration(compensatory.usedSeconds)}</dd></div>
            </dl>
          ) : <p>Chưa có sổ nghỉ bù.</p>}
        </section>
        <section className="panel ws-panel" aria-label="Nghỉ không lương">
          <h2>Nghỉ không lương</h2>
          <p>Loại nghỉ này không dùng quỹ phép.</p>
        </section>
      </div>
    </>
  );
}
