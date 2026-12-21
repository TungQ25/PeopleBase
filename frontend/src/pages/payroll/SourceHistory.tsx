import { type ReactNode, useState } from "react";
import { EmptyState, TableScroll } from "../../components/Common";
import { useData } from "../my-attendance/data";

export function SourceHistory<T>({ path, title, columns, children, revision }: {
  path: string;
  title: string;
  columns: string[];
  children: (row: T) => ReactNode;
  revision?: number;
}) {
  const [open, setOpen] = useState(false);
  const [pages, setPages] = useState<number[]>([]);
  const query = new URLSearchParams({ limit: "15" });
  const cursor = pages.at(-1);
  if (cursor != null) query.set("beforeId", String(cursor));
  const { data, state } = useData<{ items: T[]; nextBeforeId: number | null }>(
    open ? path + "?" + query : null, revision,
  );
  const next = data?.nextBeforeId;
  return (
    <div className="pr-periods">
      <div><button type="button" className="button button-secondary" aria-expanded={open}
        onClick={() => setOpen(!open)}>{open ? "Ẩn " + title.toLocaleLowerCase("vi-VN") : title}</button></div>
      {state}
      {data && (data.items.length > 0 ? <div className="pr-period-table">
        <TableScroll label={title}><table>
          <thead><tr>{columns.map((column) => <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{data.items.map(children)}</tbody>
        </table></TableScroll>
      </div> : <EmptyState title="Chưa có lịch sử nguồn" description="Các phiên đã ghi sẽ xuất hiện tại đây." />)}
      {data && (pages.length > 0 || next != null) && <div className="ws-tools">
        <button type="button" className="text-button" disabled={!pages.length}
          onClick={() => setPages(pages.slice(0, -1))}>Trang trước</button>
        <span aria-live="polite">Trang {pages.length + 1}</span>
        <button type="button" className="text-button" disabled={next == null}
          onClick={() => { if (next != null) setPages([...pages, next]); }}>Trang sau</button>
      </div>}
    </div>
  );
}
