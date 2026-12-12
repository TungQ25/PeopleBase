import { vi } from "../locale/vi.ts";
import { Link } from "react-router-dom";
import { Icon } from "../components/Icon";
import { PageHeader } from "../components/Common";
import { navigationBreadcrumb, navigationItems } from "../routes/navigation";
import "./UnderDevelopmentPage.css";

export function UnderDevelopmentPage({ id }: { id: string }) {
  const item = navigationItems.find(entry => entry.id === id)!;
  const breadcrumb = navigationBreadcrumb(id);
  return <div className="page under-development-page">
    <nav className="page-breadcrumb" aria-label="Đường dẫn điều hướng"><Link to="/dashboard">{vi.navigation.overview}</Link>
      {breadcrumb.map((label, index) => <span key={index} aria-current={index === breadcrumb.length - 1 ? "page" : undefined}><span aria-hidden="true">/</span> {label}</span>)}
    </nav>
    <PageHeader title={item.label} />
    <section className="panel under-development-panel" aria-labelledby="under-development-title">
      {item.bindingStatus === "PREVIEW" && <span className="navigation-preview-label">Xem trước điều hướng</span>}
      <span className="under-development-icon"><Icon name={item.icon} /></span>
      <h2 id="under-development-title">Đang phát triển</h2>
      <p>Tính năng này đang được phát triển.</p>
      <Link to="/dashboard" className="button button-primary"><Icon name="arrowLeft" />Quay lại Dashboard</Link>
    </section>
  </div>;
}
