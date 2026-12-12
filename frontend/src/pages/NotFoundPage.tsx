import { Link } from "react-router-dom";
import { Icon } from "../components/Icon";

export function NotFoundPage() {
  return (
    <div className="not-found">
      <span>404</span>
      <h1>Không tìm thấy trang</h1>
      <p>Trang bạn tìm không tồn tại trong không gian làm việc này.</p>
      <Link to="/dashboard" className="button button-primary">
        <Icon name="arrowLeft" /> Quay lại Dashboard
      </Link>
    </div>
  );
}
