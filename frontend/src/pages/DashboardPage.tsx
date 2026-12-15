import { formatNumber } from "../utils/format";
import { useWorkWidgets } from "../dashboard/useWorkWidgets";
import { Link } from "react-router-dom";
import { PageHeader } from "../components/Common";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import { selectDashboardWidgets } from "../dashboard/widgets";
import type { AuthorizedDashboardResult } from "../dashboard/widgets";

export function DashboardPage({
  authorizedResults = [],
}: {
  authorizedResults?: readonly AuthorizedDashboardResult[];
}) {
  const { account } = useAuth();
  const work = useWorkWidgets();
  const { summary, attention, actions } = selectDashboardWidgets([...authorizedResults, ...work]);
  const firstName = account?.fullName?.trim().split(/\s+/)[0];
  const today = new Intl.DateTimeFormat("vi-VN", {
    weekday: "long",
    day: "2-digit",
    month: "long",
  }).format(new Date());
  const panels = [
    { id: "dashboard-attention", title: "Cần chú ý", items: attention },
    { id: "dashboard-actions", title: "Thao tác nhanh", items: actions },
  ].filter(({ items }) => items.length > 0);

  return (
    <div className="page dashboard-page">
      <PageHeader
        eyebrow={today}
        title={firstName ? `Xin chào, ${firstName}.` : "Xin chào."}
        description={
          summary.length || panels.length
            ? "Tổng quan công việc của bạn trên PeopleBase."
            : "Chưa có dữ liệu tổng quan để hiển thị."
        }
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
    </div>
  );
}
