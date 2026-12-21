import type { ReactNode } from "react";
import { Alert, EmptyState } from "../../components/Common";
import { reportAccessState } from "./reportModel";

export function ReportContext({ period, scope, source, status }: {
  period: string; scope: string; source: string; status: string;
}) {
  return (
    <dl className="report-context" aria-label="Ngữ cảnh dữ liệu báo cáo" aria-live="polite">
      <div><dt>Kỳ dữ liệu</dt><dd>{period}</dd></div>
      <div><dt>Phạm vi báo cáo</dt><dd>{scope}</dd></div>
      <div><dt>Nguồn dữ liệu</dt><dd>{source}</dd></div>
      <div><dt>Trạng thái dữ liệu</dt><dd>{status}</dd></div>
    </dl>
  );
}

export function ReportFailure({ status, fallback }: { status?: number; fallback: ReactNode }) {
  switch (reportAccessState(status)) {
    case "restricted": return <Alert>Phạm vi bị giới hạn. Tài khoản hiện tại chưa có quyền xem báo cáo này.</Alert>;
    case "incomplete": return <><p className="report-note">Dữ liệu chưa đủ điều kiện báo cáo.</p>{fallback}</>;
    default: return <><p className="report-note">Không tải được dữ liệu báo cáo.</p>{fallback}</>;
  }
}

export function ReportPending({ source, failed, status, state }: {
  source: string; failed: boolean; status?: number; state: ReactNode;
}) {
  const phase = !failed ? "Đang tải"
    : reportAccessState(status) === "restricted" ? "Bị giới hạn quyền"
    : reportAccessState(status) === "incomplete" ? "Dữ liệu chưa đầy đủ" : "Nguồn chưa khả dụng";
  return <>
    <ReportContext period="—" scope="Chưa xác minh" source={source} status={phase} />
    {failed ? <ReportFailure status={status} fallback={state} /> : state}
  </>;
}

export function EmptyReport() {
  return <EmptyState title="Không có kết quả phù hợp"
    description="Truy vấn thành công, chưa có bản ghi phù hợp với kỳ và phạm vi đã chọn." />;
}
