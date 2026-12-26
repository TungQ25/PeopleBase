import { useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import ContractDraftModal from "./ContractDraftModal";
import ContractActions from "./ContractFinalize";
import ContractEventHistory from "./ContractEventHistory";
import ContractDocuments from "./ContractDocuments";
import { statuses, types, useContracts } from "./contractView";
import { contractDetail, contractList, employeeContracts, type Contract, type ContractPage } from "../api/contracts";
import { Alert, EmptyState, PageHeader, Pagination, TableScroll } from "../components/Common";
import { vi } from "../locale/vi";
import { formatDate, formatNumber } from "../utils/format";
import "./ContractsPage.css";

function Status({ item }: { item: Contract }) {
  return <><span className={"badge contract-" + item.status}>{statuses[item.status]}</span>
    {item.expiringSoon && <small className="contract-warning">Sắp hết hạn</small>}</>;
}

function canEdit(item: Contract) {
  return item.status === "DRAFT" && item.draftVersion != null;
}

function Results({ data, selectPage, history = false }: {
  data: ContractPage; selectPage: (page: number) => void; history?: boolean;
}) {
  const { items, total, page, size } = data;
  const start = page * size;
  return <>
    {items.length ? <TableScroll label={history ? "Lịch sử hợp đồng" : "Danh sách hợp đồng"}>
      <table><thead><tr>
        <th>Số hợp đồng</th>{!history && <th>Nhân viên</th>}<th>Loại hợp đồng</th>
        <th>Ngày bắt đầu</th><th>Ngày kết thúc</th><th>Trạng thái</th><th>Thao tác</th>
      </tr></thead><tbody>{items.map(item => <tr key={item.id}>
        <td><strong>{item.code}</strong></td>
        {!history && <td>{item.employeeName ?? "—"}<small>{item.employeeCode}</small><small>{item.department}</small></td>}
        <td>{types[item.type]}</td>
        <td>{formatDate(item.startDate)}</td><td>{formatDate(item.terminationDate ?? item.endDate)}</td>
        <td><Status item={item} /></td>
        <td><Link className="text-button" aria-label={"Xem hợp đồng " + item.code} to={"/contracts/" + item.id}>Xem</Link>
          {!history && canEdit(item) && <div><Link className="text-button" to={"/contracts/" + item.id + "?edit=1"}
            aria-label={"Sửa bản nháp " + item.code}>Sửa bản nháp</Link></div>}</td>
      </tr>)}</tbody></table>
    </TableScroll> : <EmptyState title="Không có hợp đồng phù hợp" description="Kiểm tra lại bộ lọc hoặc phạm vi được xem." />}
    {(total > 0 || page > 0) && <Pagination onPrevious={page ? () => selectPage(page - 1) : undefined}
      onNext={start + size < total ? () => selectPage(page + 1) : undefined}>
      {items.length > 0 && `${formatNumber(start + 1)}–${formatNumber(start + items.length)} trong `}{formatNumber(total)} hợp đồng
    </Pagination>}
  </>;
}

function History({ employeeId }: { employeeId: number }) {
  const [page, setPage] = useState(0);
  const { data, state } = useContracts(employeeContracts, employeeId + "/" + page);
  return <section className="panel"><h2>Lịch sử hợp đồng của nhân viên</h2>
    {state ?? (data && <Results data={data} selectPage={setPage} history />)}
  </section>;
}

function Detail({ id }: { id: string }) {
  const { data, state } = useContracts(contractDetail, id);
  const location = useLocation();
  const navigate = useNavigate();
  const [editing, edit] = useState(new URLSearchParams(location.search).get("edit") === "1");
  const [renewing, renew] = useState(false);
  return <>
    <PageHeader title={data?.code ?? "Chi tiết hợp đồng"} eyebrow={vi.navigation.contracts}
      action={<Link className="button button-secondary" to="/contracts">Về danh sách</Link>} />
    {location.state?.draftSaved && <Alert type="success">Đã lưu bản nháp.</Alert>}
    {location.state?.contractMessage && <Alert type="success">{location.state.contractMessage}</Alert>}
    {location.state?.conflict && <Alert type="warning">Hãy kiểm tra lại trạng thái và điều kiện mới nhất trước khi tiếp tục.</Alert>}
    {state}
    {data && <>
      {data.renewal?.sourceVersion != null && <>
        <button className="button button-primary" onClick={() => renew(true)}>Gia hạn hợp đồng</button>
        {renewing && <ContractDraftModal item={data} close={() => renew(false)} />}
      </>}
      {(data.status === "DRAFT" || data.status === "PENDING_EFFECTIVE" || data.termination || data.expiration) && <div className="contract-actions">
        <ContractActions item={data} />
        {canEdit(data) && <button className="button button-secondary" onClick={() => edit(true)}>Sửa bản nháp</button>}
      </div>}
      {editing && !canEdit(data) && <Alert type="warning">Không thể sửa hợp đồng này.</Alert>}
      {editing && canEdit(data) && <ContractDraftModal item={data} close={() => {
        if (location.search) navigate("/contracts/" + id, { replace: true });
        else edit(false);
      }} />}
      <div className="contract-panels">
        <section className="panel"><h2>Thông tin hợp đồng</h2>
          <dl>
            <div><dt>Loại hợp đồng</dt><dd>{types[data.type]}</dd></div>
            <div><dt>Trạng thái</dt><dd><Status item={data} /></dd></div>
            {data.status === "DRAFT" && data.renewal && <div><dt>Hợp đồng nguồn</dt><dd>{data.renewal.sourceCode}</dd></div>}
            <div><dt>Ngày ký</dt><dd>{formatDate(data.signedDate)}</dd></div>
            <div><dt>Ngày bắt đầu</dt><dd>{formatDate(data.startDate)}</dd></div>
            <div><dt>Ngày kết thúc theo thỏa thuận</dt><dd>{data.endDate ? formatDate(data.endDate) : "Không xác định thời hạn"}</dd></div>
            {data.terminationDate && <div><dt>Ngày chấm dứt</dt><dd>{formatDate(data.terminationDate)}</dd></div>}
          </dl>
        </section>
        {data.employeeId && <section className="panel"><h2>Thông tin nhân viên</h2>
          <dl><div><dt>Họ và tên</dt><dd>{data.employeeName}</dd></div>
            <div><dt>Mã nhân viên</dt><dd>{data.employeeCode}</dd></div>
            <div><dt>Phòng ban hiện tại</dt><dd>{data.department ?? "—"}</dd></div></dl>
        </section>}
      </div>
      {data.employeeId && <History key={data.employeeId} employeeId={data.employeeId} />}
      <ContractEventHistory key={id} id={id} />
      <ContractDocuments key={id + "/document"} item={data} />
    </>}
  </>;
}

function Directory({ query, change }: { query: string; change: (query: string) => void }) {
  const filters = new URLSearchParams(query);
  const [creating, create] = useState(false);
  const { data, state } = useContracts(contractList, query);
  const summary = data?.summary;
  const expiring = filters.get("expiringSoon") === "true";
  return <>
    <PageHeader title={vi.navigation.contracts} description="Tra cứu hợp đồng và theo dõi thời hạn trong phạm vi được xem."
      action={data?.canCreate && <button className="button button-primary" onClick={() => create(true)}>+ Tạo bản nháp</button>} />
    {creating && data?.canCreate && <ContractDraftModal close={() => create(false)} />}
    {summary && <section aria-label="Tổng quan hợp đồng" className="summary-grid">
      <div>Tổng số hợp đồng<strong>{formatNumber(summary.total)}</strong></div>
      <div>Đang hiệu lực<strong>{formatNumber(summary.active)}</strong></div>
      <div>Chờ hiệu lực<strong>{formatNumber(summary.pending)}</strong></div>
      <div>Sắp hết hạn<strong>{formatNumber(summary.expiringSoon)}</strong></div>
      <div>Bản nháp<strong>{formatNumber(summary.drafts)}</strong></div>
    </section>}
    {summary && summary.expiringSoon > 0 && <div className="contract-notice">
      <strong>{formatNumber(summary.expiringSoon)} hợp đồng hết hạn trong 30 ngày tới, tính từ {formatDate(data.today)}</strong>
      <button className="button button-secondary" onClick={() => change(expiring ? "" : "expiringSoon=true")}>
        {expiring ? "Xem tất cả" : "Xem hợp đồng sắp hết hạn"}</button>
    </div>}
    {state}
    {data && <section className="panel"><h2>Danh sách hợp đồng</h2>
      <form className="contract-filters" key={query} onSubmit={event => {
        event.preventDefault();
        const next = new URLSearchParams();
        new FormData(event.currentTarget).forEach((v, k) => { if (String(v).trim()) next.set(k, String(v).trim()); });
        change(next.toString());
      }}>
        <label className="contract-search">Tìm kiếm
          <input type="search" name="search" maxLength={120} defaultValue={filters.get("search") ?? ""}
            placeholder="Số hợp đồng, họ tên hoặc mã nhân viên" /></label>
        <label>Trạng thái<select name="status" defaultValue={filters.get("status") ?? ""}>
          <option value="">Tất cả trạng thái</option>
          {Object.entries(statuses).map(([v, label]) => <option key={v} value={v}>{label}</option>)}
        </select></label>
        <label>Loại hợp đồng<select name="type" defaultValue={filters.get("type") ?? ""}>
          <option value="">Tất cả loại</option>
          {Object.entries(types).map(([v, label]) => <option key={v} value={v}>{label}</option>)}
        </select></label>
        <label>Phòng ban<select name="departmentId" defaultValue={filters.get("departmentId") ?? ""}>
          <option value="">Tất cả phòng ban</option>
          {data.departments.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}
        </select></label>
        <label>Năm bắt đầu<input type="number" min="1" max="9999" placeholder="Tất cả năm" name="startYear"
          defaultValue={filters.get("startYear") ?? ""} /></label>
        <div className="contract-actions">
          <label><input name="expiringSoon" type="checkbox" value="true" defaultChecked={expiring} /> Sắp hết hạn</label>
          <button className="button button-secondary" type="button" onClick={e => {
            if (query) change("");
            else e.currentTarget.form?.reset();
          }}>Xóa bộ lọc</button>
          <button className="button button-primary" type="submit">Tìm kiếm</button>
        </div>
      </form>
      <Results data={data} selectPage={page => { filters.set("page", String(page)); change(filters.toString()); }} />
    </section>}
  </>;
}

export default function ContractsPage() {
  const { id } = useParams();
  const location = useLocation();
  const [query, change] = useState("");
  return <div className="page contracts-page">{!id ? <Directory key={location.key} query={query} change={change} />
    : /^[1-9]\d*$/.test(id) ? <Detail key={location.key} id={id} /> : <Alert>Số định danh hợp đồng không hợp lệ. <Link to="/contracts">Về danh sách</Link></Alert>}
  </div>;
}
