import { useState } from "react";
import { request } from "../../api/client";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import {
  componentCatalog, componentName, componentSource, directionLabel, filterCatalog, methodLabel, presentation, sources,
  type CatalogEntry,
} from "./catalogData";
import { names } from "./model";

const order = Object.keys(names);
const priority = (code: string) => order.indexOf(code) < 0 ? order.length : order.indexOf(code);
const mealRule = "Công đã chốt, nhân viên toàn thời gian đủ điều kiện và làm việc bình thường thực tế trên 240 phút trong ngày. Tối đa một suất mỗi ngày.";

export function Catalog({ selected, select }: { selected?: string; select: (code?: string) => void }) {
  const [search, find] = useState("");
  const [direction, group] = useState("");
  const [source, setSource] = useState("");
  const [revision, refresh] = useState(0);
  const result = useData<CatalogEntry[]>(selected ? null : componentCatalog,revision);
  const rows = result.data && filterCatalog(result.data,search,direction,source)
    .sort((a,b) => priority(a.component.code)-priority(b.component.code));
  if (selected) return <ComponentDetail key={selected} code={selected} back={() => select(undefined)} changed={() => refresh((n) => n+1)} />;

  return <section className="pp-catalog" aria-label="Danh mục khoản trả">
    <div className="panel pp-catalog-filters">
      <label>Tìm khoản trả<input type="search" value={search} placeholder="Tên hoặc mã khoản trả" maxLength={150}
        onChange={(event) => find(event.target.value)} /></label>
      <label>Nhóm<select value={direction} aria-label="Nhóm" onChange={(event) => group(event.target.value)}>
        <option value="">Tất cả</option>
        <option value="EARNING">Thu nhập</option>
        <option value="DEDUCTION">Khấu trừ</option>
      </select></label>
      <label>Nguồn<select value={source} aria-label="Nguồn" onChange={(event) => setSource(event.target.value)}>
        <option value="">Tất cả</option>
        {Object.entries(sources).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
    </div>
    {result.state}
    {rows && (rows.length ? <div className="panel pp-catalog-table">
      <TableScroll label="Danh mục khoản trả">
        <table>
          <thead><tr>{["Khoản trả","Nhóm","Phương pháp tính","Nguồn cấu hình"].map((column) =>
            <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{rows.map((entry) => {
            const c = entry.component;
            return <tr key={c.code}>
              <td><button type="button" className="text-button" onClick={() => select(c.code)}
                aria-label={"Xem chi tiết " + c.code}>{componentName(entry)}</button><small>{c.code}</small></td>
              <td>{directionLabel(c.direction)}</td>
              <td>{methodLabel(c.calculationMethod)}</td>
              <td>{sources[componentSource(c)]}</td>
            </tr>;
          })}</tbody>
        </table>
      </TableScroll>
    </div> : <EmptyState title="Không tìm thấy khoản trả" description="Thử mã, tên hoặc bộ lọc khác." />)}
    <Alert type="info">Mức hưởng theo nhân viên cần quyền xem thu nhập và phạm vi truy cập tương ứng.</Alert>
  </section>;
}

function ComponentDetail({ code, back, changed }: { code: string; back: () => void; changed: () => void }) {
  const [editing, edit] = useState(false);
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const { data, state } = useData<CatalogEntry>(presentation(code),revision);
  return <section className="pp-catalog" aria-label="Chi tiết khoản trả">
    <div><button type="button" className="button button-secondary" onClick={back}>Về danh mục</button></div>
    {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
    {state}
    {data && <>
      <h2>{componentName(data)}</h2>
      <dl className="panel pp-catalog-facts">
        <div><dt>Mã khoản</dt><dd>{code}</dd></div>
        <div><dt>Nhóm</dt><dd>{directionLabel(data.component.direction)}</dd></div>
        <div><dt>Phương pháp tính</dt><dd>{methodLabel(data.component.calculationMethod)}</dd></div>
        <div><dt>Mức áp dụng</dt><dd>{sources[componentSource(data.component)]}</dd></div>
      </dl>
      {code === "MEAL_ALLOWANCE" && <Alert type="info">
        <strong>Điều kiện hưởng tiền ăn ca.</strong> {mealRule} Giờ tăng ca, nghỉ phép và giờ nghỉ giữa ca không được tính.
      </Alert>}
      <dl className="panel pp-catalog-facts pp-catalog-revision">
        <div><dt>Thời điểm đổi tên</dt><dd>{data.display.changedAt ? timestamp(data.display.changedAt) : "Chưa đổi tên"}</dd></div>
        <div><dt>Lý do đổi tên</dt><dd>{data.display.reason ?? "—"}</dd></div>
        <div><dt>Phiên tên hiển thị</dt><dd>{data.display.revision || "Mặc định"}</dd></div>
      </dl>
      <div className="ws-tools">
        <button type="button" className="button button-primary" onClick={() => edit(true)}>Sửa tên khoản trả</button>
        <button type="button" className="button button-secondary" onClick={() => { show(""); refresh((n) => n+1); }}>Tải lại chi tiết</button>
      </div>
      {editing && <Command title="Sửa tên khoản trả" containerClassName="pp-catalog-dialog" submitLabel="Lưu tên khoản trả"
        close={() => edit(false)} done={(text) => { show(text); refresh((n) => n+1); changed(); }}
        submit={async (form,_,reason) => {
          const name = field(form,"name");
          if (!name) throw Error("Nhập tên hiển thị.");
          if (name === componentName(data)) throw Error("Tên hiển thị chưa thay đổi.");
          const updated = await request<CatalogEntry>(presentation(code), {
            method:"PATCH", headers:{ "If-Match":`"${data.display.revision}"` }, body:JSON.stringify({ name,reason }),
          });
          return `Đã lưu tên ${componentName(updated)} · Phiên ${updated.display.revision}.`;
        }}>
        <label>Mã khoản / Nhóm<input readOnly value={code + " / " + directionLabel(data.component.direction)} /></label>
        <label>Phương pháp tính<input readOnly value={methodLabel(data.component.calculationMethod)} /></label>
        <label>Tên hiển thị<input name="name" required maxLength={150} defaultValue={componentName(data)} /></label>
        <label>Mức áp dụng<input readOnly value={sources[componentSource(data.component)]} /></label>
        {code === "MEAL_ALLOWANCE" && <p className="pp-note">{mealRule}</p>}
      </Command>}
    </>}
  </section>;
}
