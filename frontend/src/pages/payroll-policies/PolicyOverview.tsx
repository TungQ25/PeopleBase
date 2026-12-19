import { Alert, TableScroll } from "../../components/Common";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { componentCatalog, type CatalogEntry } from "./catalogData";
import { root } from "./model";

const areas = [
  ["Lương cơ bản","Tính theo phút công được hưởng từng đoạn và phút công chuẩn cả kỳ","Mức theo phân bổ"],
  ["Quy đổi công","Tính theo phút từ nguồn công đã chốt","Theo phiên chính sách"],
  ["Phụ cấp","Áp dụng điều kiện riêng cho từng khoản","Mức theo phân bổ"],
  ["Tăng ca","Dùng giờ thực tế đã xác nhận, căn cứ tháng và hệ số có hiệu lực","Theo nguồn tăng ca"],
  ["Thuế và bảo hiểm nhân viên","Dùng đầu vào đã xác nhận theo kỳ","Quản lý kỳ lương"],
  ["Thưởng KPI","Dùng số tiền đã duyệt","Quản lý thưởng KPI"],
  ["Tiền tệ và làm tròn","VND, làm tròn nửa lên đến đồng","Quy tắc chung"],
];

export function PolicyOverview({ catalog, policy, compensation, exceptions }: {
  catalog: boolean; policy: boolean; compensation: boolean; exceptions?: () => void;
}) {
  const components = useData<CatalogEntry[]>(catalog ? componentCatalog : null);
  const effective = useData<{ businessDate: string; count: number }>(policy ? root + "policies/effective-summary" : null);
  return <section className="pp-catalog" aria-label="Tổng quan chính sách lương">
    <dl className="pp-overview-cards">
      <div className="panel"><dt>Khoản trả</dt><dd>{components.data?.length ?? "—"}</dd></div>
      <div className="panel"><dt>Phân bổ lương và phụ cấp</dt><dd>—</dd>{compensation && <small>Tra cứu theo nhân viên</small>}</div>
      <div className="panel"><dt>Chính sách lương có hiệu lực</dt><dd>{effective.data?.count ?? "—"}</dd>
        {effective.data && <small>{date(effective.data.businessDate)}</small>}</div>
      <div className="panel"><dt>Vấn đề cấu hình</dt><dd>—</dd><small>{exceptions
        ? <button type="button" className="text-button" onClick={exceptions}>Xem ngoại lệ theo kỳ</button> : "Theo dữ liệu từng kỳ"}</small></div>
    </dl>
    {components.state}{effective.state}
    <div className="panel pp-catalog-table">
      <TableScroll label="Phạm vi cấu hình lương">
        <table>
          <thead><tr>{["Phạm vi","Quy tắc áp dụng","Nguồn cấu hình"].map((column) => <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{areas.map(([area,rule,source]) => <tr key={area}><th scope="row">{area}</th><td>{rule}</td><td>{source}</td></tr>)}</tbody>
        </table>
      </TableScroll>
    </div>
    <Alert type="info">Mức hưởng theo nhân viên cần quyền xem thu nhập và được kiểm theo phạm vi, ngày hiệu lực và đối tượng được bảo vệ.</Alert>
  </section>;
}
