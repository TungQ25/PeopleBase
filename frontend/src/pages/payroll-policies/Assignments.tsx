import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { names, rateCodes } from "./model";
import { span } from "./period";
import {
  assignmentRate, assignmentStatus, compensationUrl, employeeName,
  type AssignmentDetail, type AssignmentRow, type AssignmentWorkspace,
} from "./assignmentData";
import { AssignmentEditor } from "./AssignmentEditor";
import { SalaryPreview } from "./SalaryPreview";

type Target = { employee: number; id: number };
const workspaceUrl = compensationUrl + "workspace";
const allFilters = { search:"",componentCode:"",effectiveOn:"" };

export function Assignments({ exceptions }: { exceptions?: () => void }) {
  const { can } = useAuth();
  const [filters, filter] = useState(allFilters);
  const [pages, turn] = useState<number[]>([]);
  const [target, select] = useState<Target>();
  const [adding, add] = useState(false);
  const [revision, refresh] = useState(0);
  const [notice, notify] = useState("");
  const { data,state } = useData<AssignmentWorkspace>(workspaceUrl + "?" + new URLSearchParams({
    ...Object.fromEntries(Object.entries(filters).filter(([,value]) => value)),
    limit:"15",
    ...(pages.length ? { beforeId:String(pages.at(-1)) } : {}),
  }),revision);
  const done = (text: string) => {
    notify(text);
    refresh((n) => n+1);
  };
  const open = (value?: Target) => {
    select(value);
    window.scrollTo(0,0);
  };
  return <section className="pp-catalog" aria-label="Phân bổ lương và phụ cấp">
    {notice && <Alert type="success" onClose={() => notify("")}>{notice}</Alert>}
    {target ? <AssignmentDetails key={target.id + ":" + target.employee} target={target} revision={revision}
      done={done} back={() => open()} open={(id) => open({ ...target,id })} /> : <>
      <dl className="pp-overview-cards pp-assignment-cards">
        <div className="panel"><dt>Phân bổ đang hiệu lực</dt><dd>{data?.active ?? "—"}</dd></div>
        <div className="panel"><dt>Thay đổi sắp hiệu lực</dt><dd>{data?.future ?? "—"}</dd></div>
        <div className="panel"><dt>Khoảng trống / chồng lấn</dt><dd>—</dd>
          <small>{exceptions ? <button type="button" className="text-button" onClick={exceptions}>Đối chiếu theo kỳ lương</button>
            : "Đối chiếu theo kỳ lương"}</small></div>
      </dl>
      {data && <small>Số liệu theo phạm vi đang xem tại ngày {date(data.businessDate)}.</small>}
      <form className="panel pp-catalog-filters pp-assignment-filters" onSubmit={(event) => {
        event.preventDefault();
        const form = new FormData(event.currentTarget);
        filter({ search:field(form,"search"),componentCode:field(form,"component"),effectiveOn:field(form,"on") });
        turn([]);
      }}>
        <label>Nhân viên<input name="search" type="search" maxLength={150} defaultValue={filters.search} placeholder="Tên, mã hoặc ID nhân viên" /></label>
        <label>Khoản trả<select name="component" aria-label="Khoản trả" defaultValue={filters.componentCode}>
          <option value="">Tất cả</option>
          {rateCodes.map((code) => <option key={code} value={code}>{names[code]}</option>)}
        </select></label>
        <label>Hiệu lực tại ngày<DateTimeField name="on" defaultValue={filters.effectiveOn} /></label>
        <button type="submit" className="button button-secondary">Tra cứu</button>
      </form>
      {can("payroll.manage_compensation",nonSelfScopes) && <div>
        <button type="button" className="button button-primary" onClick={() => add(true)}>Tạo phân bổ</button>
      </div>}
      {state}
      {data && (data.items.length ? <div className="panel pp-catalog-table">
        <TableScroll label="Danh sách phân bổ lương và phụ cấp">
          <table>
            <thead><tr>{["Nhân viên","Hợp đồng","Khoản trả","Mức hưởng","Hiệu lực"].map((text) => <th key={text} scope="col">{text}</th>)}</tr></thead>
            <tbody>{data.items.map((row) => {
              const item = row.assignment;
              return <tr key={item.id}>
                <td><button type="button" className="text-button" aria-label={"Xem phân bổ #" + item.id}
                  onClick={() => open({ employee:item.employeeId,id:item.id })}>{employeeName(row.employee)}</button><small>#{item.id}</small></td>
                <td>{item.contractId ? "Hợp đồng #" + item.contractId : "—"}</td>
                <td>{names[item.componentCode] ?? item.componentCode}</td>
                <td>{assignmentRate(row.rateText,item.componentCode)}</td>
                <td>{span(item)}<small>{assignmentStatus(item,filters.effectiveOn || data.businessDate)}</small></td>
              </tr>;
            })}</tbody>
          </table>
        </TableScroll>
        <Pagination label="Phân trang mức hưởng" onPrevious={pages.length ? () => turn(pages.slice(0,-1)) : undefined}
          onNext={data.nextBeforeId != null ? () => turn([...pages,data.nextBeforeId!]) : undefined}>
          Trang {pages.length+1}
        </Pagination>
      </div> : <>
        <EmptyState title="Không có phân bổ phù hợp" description="Kiểm tra nhân viên, khoản trả hoặc ngày tra cứu." />
        {!!pages.length && <Pagination label="Phân trang mức hưởng" onPrevious={() => turn(pages.slice(0,-1))}>Trang {pages.length+1}</Pagination>}
      </>)}
      <Alert type="info">Mức lương và phụ cấp được ghi theo quyết định đã lưu và khoảng hiệu lực của nhân viên.</Alert>
    </>}
    {adding && <AssignmentEditor close={() => add(false)} done={(text,employee,id) => {
      done(text);
      if (id) open({ employee,id });
    }} />}
  </section>;
}

function AssignmentDetails({ target,revision,done,back,open }: {
  target: Target; revision: number; done: (notice: string) => void; back: () => void; open: (id: number) => void;
}) {
  const { can } = useAuth();
  const { data,state } = useData<AssignmentDetail>(workspaceUrl + "/" + target.id + "?employeeId=" + target.employee,revision);
  const [operation, change] = useState<"revise" | "end">();
  const [preview, showPreview] = useState(false);
  return <>
    <div><button type="button" className="button button-secondary" onClick={back}>Về danh sách phân bổ</button></div>
    {state}
    {data && <>
      <h2>{employeeName(data.row.employee)}</h2>
      <AssignmentFacts row={data.row} />
      <Alert type="info">Hợp đồng phải bao phủ toàn bộ khoảng hiệu lực. Hệ thống kiểm lại tình trạng làm việc, quyết định lương và kỳ đã khóa khi ghi nhận.</Alert>
      {data.lockedThrough && <Alert type="warning">Kỳ lương đã khóa hoặc có bản chụp đến {date(data.lockedThrough)}.
        Chỉ thay đổi phần hiệu lực sau ngày này.</Alert>}
      <div className="ws-tools">
        {data.canChange && <>
          <button type="button" className="button button-primary" onClick={() => change("revise")}>Tạo mức kế tiếp</button>
          <button type="button" className="button button-secondary" onClick={() => change("end")}>Kết thúc hiệu lực</button>
        </>}
        {can("payroll.view",nonSelfScopes) && <button type="button" className="button button-secondary" onClick={() => showPreview(true)}>
          Xem thử lương theo giai đoạn
        </button>}
        {data.predecessorId != null && <button type="button" className="text-button" onClick={() => open(data.predecessorId!)}>
          Xem mức trước #{data.predecessorId}
        </button>}
      </div>
      <AssignmentHistory detail={data} open={open} />
      {preview && <SalaryPreview employee={data.row.employee} close={() => showPreview(false)} />}
      {operation && <AssignmentEditor operation={operation} current={data.row} lockedThrough={data.lockedThrough} close={() => change(undefined)}
        done={(text,_,id) => { done(text); if (id) open(id); }} />}
    </>}
  </>;
}

function AssignmentFacts({ row }: { row: AssignmentRow }) {
  const item = row.assignment;
  return <dl className="panel pp-catalog-facts">
    <div><dt>Khoản trả</dt><dd>{names[item.componentCode] ?? item.componentCode}</dd></div>
    <div><dt>Mức đã ghi</dt><dd>{assignmentRate(row.rateText,item.componentCode)}</dd></div>
    <div><dt>Hợp đồng nguồn</dt><dd>{item.contractId ? "Hợp đồng #" + item.contractId : "—"}</dd></div>
    <div><dt>Hiệu lực</dt><dd>{span(item)}</dd></div>
    <div><dt>Phân bổ</dt><dd>#{item.id}</dd></div>
    <div><dt>Chứng từ quyết định</dt><dd>#{item.decisionAssetId}</dd></div>
    <div><dt>Người ghi nhận</dt><dd>Tài khoản #{item.decidedById}</dd></div>
    <div><dt>Thời điểm ghi nhận</dt><dd>{timestamp(item.decidedAt)}</dd></div>
  </dl>;
}

const eventLabels: Record<string,string> = {
  COMPENSATION_ASSIGN:"Tạo phân bổ", COMPENSATION_END:"Kết thúc hiệu lực", COMPENSATION_REVISE:"Tạo mức kế tiếp",
};

function AssignmentHistory({ detail,open }: { detail: AssignmentDetail; open: (id: number) => void }) {
  return <section className="pp-catalog" aria-label="Lịch sử phân bổ">
    <h2>Lịch sử thay đổi</h2>
    {detail.events.length ? <div className="panel pp-catalog-table">
      <TableScroll label="Lịch sử thay đổi mức hưởng">
        <table>
          <thead><tr>{["Thao tác","Người thực hiện / Thời điểm","Lý do / Chứng từ","Hiệu lực / Liên kết"].map((text) =>
            <th key={text} scope="col">{text}</th>)}</tr></thead>
          <tbody>{detail.events.map((event,index) => <tr key={event.occurredAt + index}>
            <td>{eventLabels[event.action] ?? event.action}</td>
            <td>{event.actorId == null ? "—" : "Tài khoản #" + event.actorId}<small>{timestamp(event.occurredAt)}</small></td>
            <td>{event.reason}<small>Chứng từ #{event.decisionAssetId ?? detail.row.assignment.decisionAssetId}</small></td>
            <td>{event.effectiveTo ? "Đến trước " + date(event.effectiveTo) : "—"}
              {event.successorId != null && <small><button type="button" className="text-button" onClick={() => open(event.successorId!)}>
                Xem mức kế tiếp #{event.successorId}
              </button></small>}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
    </div> : <EmptyState title="Chưa có sự kiện thay đổi đã lưu" description="Chi tiết trên hiển thị phân bổ hiện có." />}
  </section>;
}
