import { useState, useEffect } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { Alert, EmptyState, Modal, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { timestamp, displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { names } from "../payroll-policies/model";
import { money } from "./model";
import { Slip, type Detail, type PersonalDetail } from "./Slip";
import { publishedDetail, readId, selfSettlementLabel } from "./selfSlip";
import { Download } from "./Download";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./payroll.css";

type Summary = Pick<Detail["version"], "payslipId" | "periodCode" | "periodStart" | "periodEnd" | "gross" | "deductions" | "net"> & {
  publishedAt: string;
  settlementStatus: string | null;
  outstanding: number | null;
};
type Overview = {
  employeeId: number;
  publishedCount: number;
  matchedCount: number;
  page: number;
  years: number[];
  latest: Summary | null;
  earnings: { component: string; amount: number }[];
  items: Summary[];
};

const root = "/api/me/payslips";
const pageSize = 4;
const initialFilters = { q: "", year: "", settlement: "" };
const settlementFilters = {
  OUTSTANDING: "Còn phải trả",
  OVERDUE: "Quá hạn",
  SETTLED: "Đã tất toán",
  UNKNOWN: "Chưa có dữ liệu",
};
const periodMonth = (start: string) => "Tháng " + start.slice(5, 7) + "/" + start.slice(0, 4);
const settlementLabel = (row: Summary) => selfSettlementLabel(row.settlementStatus);
const amount = (value: number | null | undefined) => value == null ? "—" : money(value);
const number = (value: number) => value.toLocaleString("vi-VN");

export default function MyPayslips() {
  const { account } = useAuth();
  if (!account?.employeeId) return <Alert>Cần tài khoản liên kết nhân viên.</Alert>;
  return <List key={account.accountId + ":" + account.employeeId} employee={account.employeeId} />;
}

function List({ employee }: { employee: number }) {
  const [params, navigate] = useSearchParams();
  const [draft, edit] = useState(initialFilters);
  const [query, search] = useState({ ...initialFilters, page: 1 });
  const [revision, refresh] = useState(0);
  const id = params.get("id");
  useEffect(() => {
    const reload = () => refresh((n) => n + 1);
    const timer = window.setInterval(() => { if (!document.hidden) reload(); }, 60000);
    window.addEventListener("focus", reload);
    return () => {
      window.removeEventListener("focus", reload);
      window.clearInterval(timer);
    };
  }, []);

  const filter = new URLSearchParams({ page: String(query.page), limit: String(pageSize) });
  if (query.q) filter.set("q", query.q);
  if (query.year) filter.set("year", query.year);
  if (query.settlement) filter.set("settlement", query.settlement);
  const { data, state } = useData<Overview>(root + "/overview?" + filter, revision);
  const overview = data?.employeeId === employee ? data : undefined;
  const years = [...new Set([...(overview?.years ?? []).map(String), ...(draft.year ? [draft.year] : [])])]
    .sort((a, b) => Number(b) - Number(a));
  const from = overview ? (overview.page - 1) * pageSize : 0;

  const open = (payslipId: number) => navigate({ id: String(payslipId) });
  const turn = (page: number) => search((previous) => ({ ...previous, page }));
  return (
    <div className="page am pr">
      <PageHeader title="Phiếu lương của tôi" description="Xem phiếu đã phát hành, các khoản lương và tình trạng thanh toán." />
      {data && !overview && <Alert>Không xác minh được dữ liệu phiếu lương của tài khoản.</Alert>}
      {overview && <Highlights data={overview} open={open} />}
      <section className="panel ws-panel pr-periods pr-self-list" aria-label="Tất cả phiếu lương">
        <h2>Tất cả phiếu lương</h2>
        <form className="pr-self-filters" onSubmit={(event) => {
          event.preventDefault();
          search({ ...draft, q: draft.q.trim(), page: 1 });
          refresh((n) => n + 1);
        }}>
          <label>Tìm phiếu lương
            <input value={draft.q} maxLength={100} placeholder="MM/YYYY, mã kỳ hoặc mã phiếu"
              onChange={(event) => edit({ ...draft, q: event.target.value })} />
          </label>
          <label><span id="payslip-year-label">Năm</span>
            <select aria-labelledby="payslip-year-label" value={draft.year} onChange={(event) => edit({ ...draft, year: event.target.value })}>
              <option value="">Tất cả năm</option>
              {years.map((year) => <option key={year} value={year}>{year}</option>)}
            </select>
          </label>
          <label><span id="payslip-settlement-label">Trạng thái thanh toán</span>
            <select aria-labelledby="payslip-settlement-label" value={draft.settlement}
              onChange={(event) => edit({ ...draft, settlement: event.target.value })}>
              <option value="">Tất cả trạng thái</option>
              {Object.entries(settlementFilters).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          <button className="button button-primary">Tìm kiếm</button>
        </form>
        {(query.q || query.year || query.settlement) && (
          <button type="button" className="text-button pr-self-reset" onClick={() => {
            edit(initialFilters);
            search({ ...initialFilters, page: 1 });
          }}>Xóa bộ lọc</button>
        )}
        {state}
        {overview && (overview.items.length ? (
          <>
            <div className="pr-period-table"><TableScroll label="Danh sách phiếu lương cá nhân">
              <table>
                <thead><tr>
                  <th scope="col">Phiếu / Kỳ lương</th><th scope="col">Tổng thu nhập</th>
                  <th scope="col">Khấu trừ</th><th scope="col">Thực nhận</th>
                  <th scope="col">Ngày phát hành</th><th scope="col">Thanh toán</th><th scope="col">Chi tiết</th>
                </tr></thead>
                <tbody>{overview.items.map((row) => (
                  <tr key={row.payslipId}>
                    <th scope="row">{periodMonth(row.periodStart)}<small>#{row.payslipId} · {row.periodCode}</small></th>
                    <td>{amount(row.gross)}</td><td>{amount(row.deductions)}</td><td>{amount(row.net)}</td>
                    <td>{timestamp(row.publishedAt)}</td><td>{settlementLabel(row)}</td>
                    <td><button type="button" className="text-button" aria-label={"Xem phiếu #" + row.payslipId}
                      onClick={() => open(row.payslipId)}>Xem</button></td>
                  </tr>
                ))}</tbody>
              </table>
            </TableScroll></div>
            <Pagination label="Phân trang phiếu lương"
              onPrevious={overview.page > 1 ? () => turn(overview.page - 1) : undefined}
              onNext={from + overview.items.length < overview.matchedCount ? () => turn(overview.page + 1) : undefined}>
              {number(from + 1)}–{number(from + overview.items.length)} / {number(overview.matchedCount)} phiếu
            </Pagination>
          </>
        ) : overview.publishedCount ? (
          <EmptyState title="Không có phiếu phù hợp" description="Thử đổi từ khóa, năm hoặc trạng thái thanh toán." />
        ) : (
          <EmptyState title="Chưa có phiếu lương đã phát hành" description="Phiếu sẽ xuất hiện khi được phát hành cho bạn." />
        ))}
      </section>
      {id !== null && <Personal id={readId(id)} employee={employee} rev={revision}
        close={() => navigate({}, { replace: true })} reload={() => refresh((n) => n + 1)} />}
    </div>
  );
}

function Highlights({ data, open }: { data: Overview; open: (id: number) => void }) {
  const { latest } = data;
  return (
    <section className="pr-periods" aria-label="Tổng quan phiếu lương">
      <dl className="pr-period-cards pr-self-stats">
        <div><dt>Thực nhận gần nhất</dt><dd>{amount(latest?.net)}</dd></div>
        <div><dt>Tổng thu nhập</dt><dd>{amount(latest?.gross)}</dd></div>
        <div><dt>Tổng khấu trừ</dt><dd>{amount(latest?.deductions)}</dd></div>
        <div><dt>Phiếu đã phát hành</dt><dd>{number(data.publishedCount)}</dd></div>
      </dl>
      {latest && (
        <div className="pr-self-highlight">
          <section className="panel ws-panel" aria-label="Phiếu lương gần nhất">
            <div className="pr-self-title"><h2>Phiếu lương gần nhất</h2><span>Đã phát hành</span></div>
            <p className="pr-self-meta">{periodMonth(latest.periodStart)} ·&nbsp;
              {displayValue(latest.periodStart, "date")} – {displayValue(latest.periodEnd, "date")}</p>
            <p className="pr-self-net">{amount(latest.net)}</p>
            <dl className="pr-self-facts">
              <div><dt>Phiếu / Kỳ</dt><dd>#{latest.payslipId} · {latest.periodCode}</dd></div>
              <div><dt>Ngày phát hành</dt><dd>{timestamp(latest.publishedAt)}</dd></div>
              <div><dt>Thanh toán</dt><dd>{settlementLabel(latest)}</dd></div>
              {latest.outstanding != null && <div><dt>Còn phải trả</dt><dd>{amount(latest.outstanding)}</dd></div>}
            </dl>
            <button type="button" className="button button-secondary" onClick={() => open(latest.payslipId)}>Xem chi tiết</button>
          </section>
          <section className="panel ws-panel" aria-label="Cơ cấu lương gần nhất">
            <h2>Cơ cấu lương</h2>
            <p className="pr-self-meta">{periodMonth(latest.periodStart)}</p>
            <dl className="pr-self-facts">
              {data.earnings.map(({ component, amount: total }) => (
                <div key={component}><dt>{names[component] ?? component}</dt><dd>{amount(total)}</dd></div>
              ))}
              <div><dt>Tổng thu nhập</dt><dd>{amount(latest.gross)}</dd></div>
              <div><dt>Tổng khấu trừ</dt><dd>{amount(latest.deductions)}</dd></div>
              <div><dt>Thực nhận</dt><dd><strong>{amount(latest.net)}</strong></dd></div>
            </dl>
          </section>
        </div>
      )}
    </section>
  );
}

function Personal({ id, employee, rev, close, reload }: {
  id: number | null; employee: number; rev: number; close: () => void; reload: () => void;
}) {
  const path = root + "/" + id;
  const { state, data } = useData<PersonalDetail>(id ? path : null, rev);
  const verified = data && id && publishedDetail(data.payslip.version, data.document, employee, id);
  return (
    <Modal title="Chi tiết phiếu lương" containerClassName="pr-self-dialog" onClose={close}>
      <div className="pr-self-dialog-body">
        {!id && <Alert>Mã phiếu không hợp lệ.</Alert>}
        {state}
        {data && (verified ? <Slip data={data} /> : <Alert>Không xác minh được phiếu lương.</Alert>)}
        <div className="pr-self-dialog-footer">
          {data && verified && <Download key={data.document.revision} refreshDocument={reload}
            path={path + "/document?expectedRevision=" + data.document.revision} />}
          <button type="button" className="button button-secondary" onClick={close}>Đóng chi tiết</button>
        </div>
      </div>
    </Modal>
  );
}
