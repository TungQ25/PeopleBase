import { Link } from "react-router-dom";
import { Icon } from "../components/Icon";

export function NotFoundPage() {
  return (
    <div className="not-found">
      <span>404</span>
      <h1>Page not found</h1>
      <p>The page you’re looking for doesn’t exist in this workspace.</p>
      <Link to="/dashboard" className="button button-primary">
        <Icon name="arrowLeft" /> Back to overview
      </Link>
    </div>
  );
}
