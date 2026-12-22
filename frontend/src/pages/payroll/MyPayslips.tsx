import { useState, useEffect } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Modal, Alert } from "../../components/Common";
import { timestamp, displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { money } from "./model";
import { Slip, type Version, type Detail } from "./Slip";
import { visible, readId } from "./selfSlip";
import { Download } from "./Download";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./payroll.css";
type Published = { revision: number; publishedAt: string };
type History = {
  items: { version: Version; document: Published }[];
  nextBeforeId: number | null;
};
const root = "/api/me/payslips";
export default function MyPayslips() {
  const { account } = useAuth();
  if (!account?.employeeId)
    return <Alert>Cần tài khoản liên kết nhân viên.</Alert>;
  return <List key={account.employeeId} employee={account.employeeId} />;
}
function List({ employee }: { employee: number }) {
  const [params, navigate] = useSearchParams();
  const [pages, page] = useState<number[]>([]),
    [rev, set] = useState(0),
    [filter, find] = useState("");
  const id = params.get("id");
  useEffect(() => {
    const refresh = () => set((x) => x + 1);
    window.addEventListener("focus", refresh);
    const timer = window.setInterval(() => {
      if (!document.hidden) refresh();
    }, 60000);
    return () => {
      window.removeEventListener("focus", refresh);
      window.clearInterval(timer);
    };
  }, []);
  const { state, data } = useData<History>(
    root + (pages.length ? "?beforeId=" + pages.at(-1) : ""),
    rev,
  );
  const rows = data?.items.filter(({ version: v }) =>
    visible(v, employee, v.payslipId),
  );
  const matches = rows?.filter(({ version: v }) =>
    (v.periodCode + " " + displayValue(v.periodStart, "date"))
      .toLowerCase()
      .includes(filter.trim().toLowerCase()),
  );
  return (
    <div className="page am pr">
      <PageHeader
        title="Phiếu lương của tôi"
        description="Các phiếu đã phát hành còn hiệu lực. Chọn một kỳ để xem công, thu nhập và khấu trừ."
      />
      <section className="panel ws-panel">
        <div className="ws-tools">
          <label>
            Tìm kỳ trên trang
            <input
              value={filter}
              onChange={(e) => find(e.target.value)}
              placeholder="Mã kỳ hoặc MM/YYYY"
            />
          </label>
          <button
            className="button button-secondary"
            onClick={() => {
              page([]);
              set(rev + 1);
              find("");
            }}
          >
            Tải lại
          </button>
        </div>
        {state}
        {data &&
          rows &&
          matches &&
          (rows.length !== data.items.length ? (
            <Alert>Không xác minh được phiếu lương.</Alert>
          ) : (
            <>
              {!rows.length ? (
                <p>Chưa có phiếu lương đã phát hành còn hiệu lực.</p>
              ) : !matches.length ? (
                <p>Không có kỳ phù hợp trên trang.</p>
              ) : (
                matches.map(({ version: v, document: d }) => (
                  <div className="pr-box" key={v.payslipId}>
                    <h3>
                      {v.periodCode} · {displayValue(v.periodStart, "date")} –{" "}
                      {displayValue(v.periodEnd, "date")}
                    </h3>
                    <p>
                      Phát hành {timestamp(d.publishedAt)} · Phiên {d.revision}
                    </p>
                    <div className="summary-grid">
                      <div>
                        Thu nhập<strong>{money(v.gross)}</strong>
                      </div>
                      <div>
                        Khấu trừ<strong>{money(v.deductions)}</strong>
                      </div>
                      <div>
                        Thực nhận<strong>{money(v.net)}</strong>
                      </div>
                    </div>
                    <div>
                      <button
                        className="button button-primary"
                        onClick={() => navigate({ id: String(v.payslipId) })}
                      >
                        Xem phiếu
                      </button>
                    </div>
                  </div>
                ))
              )}
              <div className="ws-tools">
                {!!pages.length && (
                  <button
                    className="text-button"
                    onClick={() => page(pages.slice(0, -1))}
                  >
                    Trang trước
                  </button>
                )}
                {data.nextBeforeId && (
                  <button
                    className="text-button"
                    onClick={() => page([...pages, data.nextBeforeId!])}
                  >
                    Trang sau
                  </button>
                )}
              </div>
            </>
          ))}
      </section>
      {id !== null && (
        <Modal
          title="Chi tiết phiếu lương"
          onClose={() => {
            navigate({}, { replace: true });
            set(rev + 1);
          }}
        >
          <Personal id={readId(id)} employee={employee} rev={rev} />
        </Modal>
      )}
    </div>
  );
}
function Personal({
  id,
  employee,
  rev,
}: {
  id: number | null;
  employee: number;
  rev: number;
}) {
  const path = root + "/" + id;
  const { state, data } = useData<{ payslip: Detail; document: Published }>(
    id ? path : null,
    rev,
  );
  if (!id) return <Alert>Mã phiếu không hợp lệ.</Alert>;
  if (!data) return state;
  if (!visible(data.payslip.version, employee, id))
    return <Alert>Không xác minh được phiếu.</Alert>;
  return (
    <div className="page am pr">
      <p>
        Phiên {data.document.revision} · Phát hành{" "}
        {timestamp(data.document.publishedAt)}
      </p>
      <Slip data={data.payslip} />
      <Download path={path + "/document"} />
    </div>
  );
}
