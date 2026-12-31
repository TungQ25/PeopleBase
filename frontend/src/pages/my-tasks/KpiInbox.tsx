import {useEffect,useState} from "react";
import {Link,useSearchParams} from "react-router-dom";
import {EmptyState,PageHeader,Pagination,TableScroll} from "../../components/Common";
import {useData} from "../my-attendance/data";
import {formatNumber} from "../../utils/format";
import {kpiTaskCategory,kpiTaskDestination,kpiTaskTitles} from "./kpiTaskModel";
import type {KpiTaskKind,KpiTaskPage} from "./kpiTaskModel";

export default function KpiInbox({kinds}:{kinds:readonly KpiTaskKind[]}){
  const [params,setParams]=useSearchParams(),[revision,refresh]=useState(0),[selected,select]=useState("");
  const kind=kinds.find(k=>k===params.get("kind")),search=params.get("search")?.slice(0,150).trim()??"";
  const requested=params.get("page")??"0",page=/^\d+$/.test(requested)&&Number(requested)<=2147483647?Number(requested):0;
  const query=new URLSearchParams({page:String(page)});if(kind)query.set("kind",kind);if(search)query.set("search",search);
  const {data,state}=useData<KpiTaskPage>("/api/my-tasks/kpi?"+query,revision);
  const key=(i:KpiTaskPage["items"][number])=>i.kind+":"+i.sourceId;
  const preview=data?.items.find(i=>key(i)===selected)??data?.items[0];
  const destination=preview&&kpiTaskDestination(preview);
  useEffect(()=>{
    const reload=()=>{if(!document.hidden)refresh(r=>r+1);};
    window.addEventListener("focus",reload);document.addEventListener("visibilitychange",reload);
    const timer=window.setInterval(reload,30_000);
    return()=>{window.removeEventListener("focus",reload);document.removeEventListener("visibilitychange",reload);window.clearInterval(timer);};
  },[]);
  function turn(next:number){select("");const q=new URLSearchParams(params);q.set("page",String(next));setParams(q);}
  return <div className="page work-inbox"><PageHeader title="Công việc KPI" description="Nhiệm vụ được giao và yêu cầu bạn hiện đủ điều kiện phê duyệt là hai loại khác nhau."
    action={<button className="button button-secondary" onClick={()=>refresh(r=>r+1)}>Làm mới</button>}/>
    <dl className="work-inbox-summary">{[["Chờ xử lý",data?.pendingCount],["Được giao cho tôi",data?.assignedCount],["Đủ điều kiện phê duyệt",data?.eligibleCount]].map(([name,value])=><div className="panel" key={name}><dt>{name}</dt><dd>{typeof value==="number"?formatNumber(value):"—"}</dd></div>)}</dl>
    <div className="work-inbox-grid"><section className="panel work-inbox-list" aria-label="Công việc KPI đang chờ">
      <h2>Chờ tôi xử lý</h2><form className="work-inbox-filters" key={query.toString()} onSubmit={e=>{e.preventDefault();const form=new FormData(e.currentTarget),q=new URLSearchParams({source:"kpi"});const term=String(form.get("search")??"").trim(),type=String(form.get("kind")??"");if(term)q.set("search",term);if(kinds.some(k=>k===type))q.set("kind",type);select("");setParams(q);}}>
        <label>Tìm công việc<input name="search" type="search" maxLength={150} defaultValue={search} placeholder="Kỳ KPI, mã hoặc tên nhân viên"/></label>
        <label>Loại công việc<select name="kind" defaultValue={kind??""}><option value="">Tất cả loại được phép xem</option>{kinds.map(k=><option value={k} key={k}>{kpiTaskTitles[k]}</option>)}</select></label><button className="button button-secondary">Tìm</button>
      </form>{state}
      {data&&(data.items.length?<TableScroll label="Danh sách công việc KPI"><table className="work-inbox-table"><thead><tr><th scope="col">Nguồn / Nhân viên</th><th scope="col">Loại công việc</th><th scope="col">Quan hệ với tôi</th></tr></thead><tbody>{data.items.map(i=><tr key={key(i)} data-selected={i===preview}><th scope="row"><button aria-pressed={i===preview} onClick={()=>select(key(i))}>{kpiTaskTitles[i.kind]}<small>{i.cycleCode} · {i.employeeCode} · {i.employeeName}</small></button></th><td>{kpiTaskTitles[i.kind]}</td><td>{kpiTaskCategory[i.category]}</td></tr>)}</tbody></table></TableScroll>:<EmptyState title="Không có công việc KPI phù hợp" description="Nguồn chỉ xuất hiện khi còn đang chờ và bạn có quyền xử lý ở bước hiện tại."/>)}
      {data&&(data.total>data.size||page>0)&&<Pagination label="Phân trang công việc KPI" onPrevious={page?()=>turn(page-1):undefined} onNext={(page+1)*data.size<data.total?()=>turn(page+1):undefined}>Trang {page+1} · {formatNumber(data.total)} công việc</Pagination>}
    </section>{preview&&<section className="panel work-inbox-preview" aria-label="Xem trước công việc KPI"><h2>{kpiTaskTitles[preview.kind]}</h2><p>{kpiTaskCategory[preview.category]}</p><dl><div><dt>Nhân viên</dt><dd>{preview.employeeCode} · {preview.employeeName}</dd></div><div><dt>Kỳ KPI</dt><dd>{preview.cycleCode}</dd></div><div><dt>Phiên bản nguồn</dt><dd>#{preview.sourceId} · v{preview.sourceVersion}</dd></div></dl>
      <p>{preview.category==="ELIGIBLE"?"Yêu cầu này có thể xuất hiện với người phê duyệt đủ điều kiện khác. Quyền và trạng thái được kiểm tra lại tại nguồn.":"Đây là đánh giá có bạn làm reviewer được chỉ định."}</p>{destination&&<Link className="button button-primary" to={destination}>Mở nguồn KPI</Link>}
    </section>}</div>
  </div>;
}
