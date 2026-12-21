import { Alert } from "../../components/Common";
import { days } from "../leave-balances/annualData";
import { useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";

type AnnualPolicy = {
  name: string;
  code: string;
  revisionNo: number;
  start: string;
  end: string | null;
  annualDays: number;
  monthly: number;
  carry: number;
  verification: string;
};

type PolicyWorkspace = {
  today: string;
  timezone: string;
  window: { last: string; day: string; morning: string; afternoon: string };
  types: string[];
  annual: AnnualPolicy | null;
};

function Rows({ rows }: { rows: [string,string][] }) {
  return <dl className="personal-policy-facts">
    {rows.map(([label,value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
  </dl>;
}

export function PersonalPolicy({ revision }: { revision: number }) {
  const { data, state } = useData<PolicyWorkspace>("/api/me/leave/policy",revision);
  const annual = data?.annual;
  const annualActive = data?.types.includes("ANNUAL_LEAVE");
  const verification = annual?.verification;
  const status = !annualActive ? "Loại nghỉ đã ngừng áp dụng"
    : verification === "PENDING" ? "Chờ xác minh hiệu lực"
      : verification === "BLOCKED" ? "Cần đối soát phân công" : "Đang áp dụng";
  return (
    <>
      {state}
      {data && (
        <div className="personal-policy-grid">
          <section className="panel ws-panel" aria-label="Chính sách phép năm">
            <h2>Chính sách phép năm</h2>
            {annual ? (
              <>
                <Rows rows={[
                  ["Chính sách", annual.name],
                  ["Mã và phiên bản", annual.code + " · Phiên " + annual.revisionNo],
                  ["Áp dụng từ", date(annual.start)],
                  ...(annual.end ? [["Đến trước", date(annual.end)] as [string,string]] : []),
                  ["Mức phép năm", days(annual.annualDays)],
                  ["Tích lũy", days(annual.monthly) + " / tháng đủ điều kiện"],
                  ["Chuyển năm tối đa", days(annual.carry)],
                  ["Trạng thái", status],
                ]} />
                {verification === "BLOCKED" && <Alert type="warning">Phân công cần được xác minh trước khi áp dụng.</Alert>}
                <p>Số ngày đã tích lũy được ghi riêng trong quỹ phép năm. Đơn đã gửi giữ chính sách tại thời điểm gửi.</p>
              </>
            ) : <p>Chưa có phân công chính sách phép năm có hiệu lực.</p>}
          </section>
          <div className="panel ws-panel personal-policy-other">
            <section aria-label="Quy định nghỉ bù">
              <h2>Nghỉ bù</h2>
              <Rows rows={[["Đơn vị quỹ", "Phút và phần giây lẻ"], ["Nguồn ghi nhận", "Tăng ca thực tế đã được HR xác nhận"]]} />
              <p>Sổ nghỉ bù được theo dõi liên tục qua các năm. Thời lượng nghỉ được tính theo ca làm việc áp dụng.</p>
              {!data.types.includes("COMPENSATORY_LEAVE") && <p>Loại nghỉ này đã ngừng áp dụng.</p>}
            </section>
            <section aria-label="Quy định nghỉ không lương">
              <h2>Nghỉ không lương</h2>
              <p>Loại nghỉ này không dùng quỹ phép hoặc phân công chính sách.</p>
              {!data.types.includes("UNPAID_LEAVE") && <p>Loại nghỉ này đã ngừng áp dụng.</p>}
            </section>
          </div>
          <section className="panel ws-panel personal-policy-rules" aria-label="Quy định đăng ký nghỉ">
            <h2>Quy định đăng ký nghỉ</h2>
            <Rows rows={[
              ["Khoảng đăng ký", date(data.today) + " – " + date(data.window.last)],
              ["Hạn đăng ký trong ngày", "Cả ngày " + time(data.window.day) + " · Sáng " +
                time(data.window.morning) + " · Chiều " + time(data.window.afternoon)],
              ["Múi giờ nghiệp vụ", data.timezone],
              ["Đơn vị đăng ký", "Cả ngày, ca sáng hoặc ca chiều"],
            ]} />
            <p>Đăng ký trong khoảng ngày trên và theo ca làm việc hợp lệ. Hạn trong ngày tính đến phút hiển thị.</p>
          </section>
        </div>
      )}
    </>
  );
}
