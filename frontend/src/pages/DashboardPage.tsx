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
  const today = new Intl.DateTimeFormat("en-GB", {
    weekday: "long",
    day: "2-digit",
    month: "long",
  }).format(new Date());
  const panels = [
    { id: "dashboard-attention", title: "Needs attention", items: attention },
    { id: "dashboard-actions", title: "Quick actions", items: actions },
  ].filter(({ items }) => items.length > 0);

  return (
    <div className="page dashboard-page">
      <PageHeader
        eyebrow={today}
        title={firstName ? `Good to see you, ${firstName}.` : "Good to see you."}
        description={
          summary.length || panels.length
            ? "Here’s what’s happening across your PeopleBase workspace."
            : "There’s nothing to show in your overview yet."
        }
      />

      {summary.length > 0 && (
        <section className="dashboard-summary" aria-label="Summary">
          {summary.map(({ key, label, to, scopeLabel, detail, value }) => (
            <Link className="panel dashboard-metric" to={to} key={key}>
              <span className="dashboard-metric-label">{label}</span>
              <strong>{typeof value === "number" ? value.toLocaleString() : value}</strong>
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
