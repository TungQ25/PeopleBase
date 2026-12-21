import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { myContractDetail, myContracts, personalContractKey, personalStatuses, type MyContract } from "../api/contracts";
import { EmptyState, Modal, PageHeader, Pagination, TableScroll } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { formatDate, formatNumber } from "../utils/format";
import { statuses, types, useContracts } from "./contractView";
import "./ContractsPage.css";

function PersonalStatus({ item }: { item: MyContract }) {
  return <span className="personal-status">
    <span className={"badge contract-" + item.status}>{statuses[item.status]}</span>
    {item.expiringSoon && <small className="contract-warning">Sắp hết hạn</small>}
  </span>;
}

function agreedEnd(item: MyContract) {
  return item.type === "INDEFINITE_TERM" ? "Không xác định thời hạn" : formatDate(item.endDate);
}

function Terms({ item }: { item: MyContract }) {
  return <dl className="personal-terms">
    <div><dt>Số hợp đồng</dt><dd>{item.code}</dd></div>
    <div><dt>Loại hợp đồng</dt><dd>{types[item.type]}</dd></div>
    <div><dt>Ngày ký</dt><dd>{formatDate(item.signedDate)}</dd></div>
    <div><dt>Ngày bắt đầu</dt><dd>{formatDate(item.startDate)}</dd></div>
    <div><dt>Ngày kết thúc theo thỏa thuận</dt><dd>{agreedEnd(item)}</dd></div>
    {item.terminationDate && <div><dt>Ngày chấm dứt thực tế</dt><dd>{formatDate(item.terminationDate)}</dd></div>}
  </dl>;
}

function Detail({ id, close }: { id: string; close: () => void }) {
  const { data, state } = useContracts(myContractDetail, id);
  return <Modal title="Chi tiết hợp đồng" containerClassName="contracts-page personal-detail" onClose={close}>
    <div className="personal-body">
      {state}
      {data && <><PersonalStatus item={data} /><Terms item={data} /></>}
    </div>
    <div className="modal-footer">
      <button className="button button-secondary" data-cancel onClick={close}>Đóng</button>
    </div>
  </Modal>;
}

function Directory() {
  const [params, setParams] = useSearchParams();
  const id = params.get("id");
  const [query, change] = useState("");
  const { data, state } = useContracts(myContracts, query);
  const filters = new URLSearchParams(query);
  const selectPage = (page: number) => {
    filters.set("page", String(page));
    change(filters.toString());
  };
  const details = (item: MyContract) => <button className="text-button"
    aria-label={"Xem chi tiết " + item.code} onClick={() => setParams({ id: personalContractKey(item.code) }, { replace: true })}>
    Xem chi tiết
  </button>;
  const current = data?.current;
  return <div className="page contracts-page personal-contracts">
    <PageHeader title="Hợp đồng của tôi" description="Xem hợp đồng hiện tại và lịch sử hợp đồng lao động của bạn." />
    {state}
    {data && <>
      <section className="summary-grid" aria-label="Tổng quan hợp đồng">
        <div>Đang hiệu lực<strong>{formatNumber(data.summary.active)}</strong></div>
        <div>Tổng số hợp đồng<strong>{formatNumber(data.summary.total)}</strong></div>
        <div>Chờ hiệu lực<strong>{formatNumber(data.summary.pending)}</strong></div>
        <div>Sắp hết hạn<strong>{formatNumber(data.summary.expiringSoon)}</strong><small>Trong 30 ngày tới</small></div>
      </section>
      <section className="panel personal-current">
        <div className="panel-heading"><h2>Hợp đồng hiện tại</h2>{current && <PersonalStatus item={current} />}</div>
        {current ? <><Terms item={current} />{details(current)}</> : <p>Hiện bạn chưa có hợp đồng đang hiệu lực.</p>}
      </section>
      <section className="panel">
        <h2>Tất cả hợp đồng</h2>
        <form className="personal-filters" key={query} onSubmit={event => {
          event.preventDefault();
          const next = new URLSearchParams();
          new FormData(event.currentTarget).forEach((value, key) => {
            const text = String(value).trim();
            if (text) next.set(key, text);
          });
          change(next.toString());
        }}>
          <label>Số hợp đồng<input type="search" name="search" placeholder="Tìm theo số hợp đồng"
            maxLength={50} defaultValue={filters.get("search") ?? ""} /></label>
          <label>Loại hợp đồng<select name="type" defaultValue={filters.get("type") ?? ""}>
            <option value="">Tất cả loại</option>
            {Object.entries(types).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
          <label>Trạng thái<select name="status" defaultValue={filters.get("status") ?? ""}>
            <option value="">Tất cả trạng thái</option>
            {personalStatuses.map(value => <option value={value} key={value}>{statuses[value]}</option>)}
          </select></label>
          <button className="button button-primary" type="submit">Tìm kiếm</button>
          <button className="button button-secondary" type="reset" onClick={() => change("")}>Xóa bộ lọc</button>
        </form>
        {data.items.length ? <TableScroll label="Danh sách hợp đồng của tôi">
          <table><thead><tr><th>Số hợp đồng</th><th>Loại hợp đồng</th><th>Ngày bắt đầu</th>
            <th>Ngày kết thúc theo thỏa thuận</th><th>Ngày ký</th><th>Trạng thái</th><th>Thao tác</th>
          </tr></thead><tbody>{data.items.map(item => <tr key={item.code}>
            <td><strong>{item.code}</strong></td><td>{types[item.type]}</td>
            <td data-label="Ngày bắt đầu">{formatDate(item.startDate)}</td>
            <td data-label="Kết thúc theo thỏa thuận">{agreedEnd(item)}
              {item.terminationDate && <small>Chấm dứt ngày {formatDate(item.terminationDate)}</small>}</td>
            <td data-label="Ngày ký">{formatDate(item.signedDate)}</td>
            <td className="personal-row-status"><PersonalStatus item={item} /></td><td>{details(item)}</td>
          </tr>)}</tbody></table>
        </TableScroll> : data.summary.total === 0
          ? <EmptyState title="Chưa có hợp đồng" description="Khi có hợp đồng được phép xem, bạn sẽ thấy tại đây." />
          : <EmptyState title="Không tìm thấy hợp đồng" description="Thử thay đổi số hợp đồng hoặc xóa bộ lọc." />}
        {(data.total > 0 || data.page > 0) && <Pagination
          onPrevious={data.page ? () => selectPage(data.page - 1) : undefined}
          onNext={(data.page + 1) * data.size < data.total ? () => selectPage(data.page + 1) : undefined}>
          Trang {formatNumber(data.page + 1)} · {formatNumber(data.total)} hợp đồng
        </Pagination>}
      </section>
      {id && <Detail key={id} id={id} close={() => setParams({}, { replace: true })} />}
    </>}
  </div>;
}

export default function MyContractsPage() {
  const { account } = useAuth();
  return <Directory key={account?.accountId} />;
}
