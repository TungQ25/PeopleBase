import { formatNumber } from "../utils/format";
import { useWorkWidgets } from "../dashboard/useWorkWidgets";
import { useAdminWidgets } from "../dashboard/useAdminWidgets";
import { useReportWidgets } from "../dashboard/useReportWidgets";
import { Link } from "react-router-dom";
import { Alert, PageHeader } from "../components/Common";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import { date } from "./my-attendance/format";
import { selectDashboardWidgets } from "../dashboard/widgets";
import type { AuthorizedDashboardResult } from "../dashboard/widgets";

export function DashboardPage({
  authorizedResults = [],
}: {
  authorizedResults?: readonly AuthorizedDashboardResult[];
}) {
  const { account } = useAuth();
  const context = JSON.stringify([account?.accountId, account?.accountType, account?.employeeId, account?.grants, account?.navigationContext]);
  return <DashboardWorkspace key={context} authorizedResults={authorizedResults} />;
}

function DashboardWorkspace({ authorizedResults }: { authorizedResults: readonly AuthorizedDashboardResult[] }) {
  const { account } = useAuth();
  const work = useWorkWidgets();
  const admin = useAdminWidgets();
  const reports = useReportWidgets();
  const { summary, attention, actions } = selectDashboardWidgets([...authorizedResults, ...work.results, ...admin.results, ...reports.results]);
  const firstName = account?.fullName?.trim().split(/\s+/)[0];
  const panels = [
    { id: "dashboard-attention", title: "Cần chú ý", items: attention },
    { id: "dashboard-actions", title: "Thao tác nhanh", items: actions },
  ].filter(({ items }) => items.length > 0);

  return (
    <div className="page dashboard-page">
      <PageHeader
        eyebrow={work.businessDate ? date(work.businessDate) : undefined}
        title={firstName ? `Xin chào, ${firstName}.` : "Xin chào."}
        description="Tổng quan công việc của bạn trên PeopleBase."
      />

      {summary.length > 0 && (
        <section className="dashboard-summary" aria-label="Tổng quan">
          {summary.map(({ key, label, to, scopeLabel, detail, value }) => (
            <Link className="panel dashboard-metric" to={to} key={key}>
              <span className="dashboard-metric-label">{label}</span>
              <strong>{typeof value === "number" ? formatNumber(value) : value}</strong>
              <small>{scopeLabel}{detail && ` · ${detail}`}</small>
            </Link>
          ))}
        </section>
      )}

      {panels.length > 0 && (
        <div className="dashboard-panels">
          {panels.map(({ id, title, items }) => (
            <section className="panel dashboard-panel" aria-labelledby={id} key={id}>
              <div className="panel-heading">
                <h2 id={id}>{title}</h2>
              </div>
              <ul className="dashboard-links">
                {items.map(({ key, label, to, scopeLabel, detail }) => (
                  <li key={key}>
                    <Link to={to}>
                      <span>
                        <strong>{label}</strong>
                        <small>{scopeLabel}{detail && ` · ${detail}`}</small>
                      </span>
                      <Icon name="chevronRight" />
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </div>
      )}
      {(work.loading || admin.loading || reports.loading) && <p role="status">Đang tải dữ liệu tổng quan…</p>}
      {work.failed && <Alert>Chưa tải được một phần dữ liệu tổng quan. <button type="button" className="text-button" onClick={work.retry}>Thử lại</button></Alert>}
      {admin.failed && <Alert>Chưa tải được dữ liệu quản lý truy cập. <button type="button" className="text-button" onClick={admin.retry}>Thử lại</button></Alert>}
      {reports.failed && <Alert>Chưa tải được dữ liệu báo cáo nhân sự hoặc hợp đồng. <button type="button" className="text-button" onClick={reports.retry}>Thử lại</button></Alert>}
      {!work.loading && !admin.loading && !reports.loading && !work.failed && !admin.failed && !reports.failed && !summary.length && !panels.length && (
        <p>Chưa có dữ liệu tổng quan để hiển thị.</p>
      )}
    </div>
  );
}
