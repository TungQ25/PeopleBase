import { Link } from "react-router-dom";
import { Icon } from "../components/Icon";
import { PageHeader } from "../components/Common";
import { navigationBreadcrumb, navigationItems } from "../routes/navigation";
import "./UnderDevelopmentPage.css";

export function UnderDevelopmentPage({ id }: { id: string }) {
  const item = navigationItems.find(entry => entry.id === id)!;
  const breadcrumb = navigationBreadcrumb(id);
  return <div className="page under-development-page">
    <nav className="page-breadcrumb" aria-label="Breadcrumb"><Link to="/dashboard">Overview</Link>
      {breadcrumb.map((label, index) => <span key={index} aria-current={index === breadcrumb.length - 1 ? "page" : undefined}><span aria-hidden="true">/</span> {label}</span>)}
    </nav>
    <PageHeader title={item.label} />
    <section className="panel under-development-panel" aria-labelledby="under-development-title">
      {item.bindingStatus === "PREVIEW" && <span className="navigation-preview-label">Navigation preview</span>}
      <span className="under-development-icon"><Icon name={item.icon} /></span>
      <h2 id="under-development-title">Under Development</h2>
      <p>This feature is currently under development.</p>
      <Link to="/dashboard" className="button button-primary"><Icon name="arrowLeft" />Back to Overview</Link>
    </section>
  </div>;
}
