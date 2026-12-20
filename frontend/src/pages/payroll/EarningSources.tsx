import { type ReactNode, useState } from "react";
import { Alert, EmptyState, Modal, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { overtimeDuration } from "../overtime/model";
import { names } from "../payroll-policies/model";
import { timestamp } from "../../utils/localDateTime";
import { SourceHistory } from "./SourceHistory";
import { exactOvertimeSource, sourceMoney, sourceName, sourceReasons, type Block } from "./sourceReviewModel";
import type { EmployeeInputs, ManualInput } from "./deductionModel";

type Target = { employeeId: number; periodId: number };
type Props = Target & { path: string; revision: number };

type OvertimeRow = Block & {
  requestId: number;
  detailId: number;
  workDate: string;
  overtimePolicyId: number;
  lastVersion: number;
  confirmationId: number | null;
  version: number | null;
  outcome: string | null;
  confirmedSeconds: number | null;
  postingId: number | null;
  reversalId: number | null;
  postingStatus: string;
  otherPlan: boolean;
  multiplier: number | null;
  status: string;
};
type OvertimeResult = Target & Block & { basisId: number; basisVersion: number; details: OvertimeRow[] };
type OvertimePreview = Target & Block & {
  basisId: number;
  basisVersion: number;
  componentCodes: string[];
  actualSeconds: string | null;
  earnedAmount: string | null;
  hourlyRate: string | null;
  rows: {
    detailId: number;
    requestId: number;
    confirmationVersion: number | null;
    status: string;
    amount: string | null;
  }[];
};
type OvertimeVersion = {
  id: number;
  detailId: number;
  workDate: string;
  version: number;
  confirmedAt: string;
  status: string;
  outcome: string | null;
  confirmedSeconds: number | null;
  current: boolean;
  reopenedAt: string | null;
  postingId: number | null;
  reversalId: number | null;
};

const inTarget = (data: Target, target: Target) =>
  data.periodId === target.periodId && data.employeeId === target.employeeId;

function ReviewModal({ title, close, children }: { title: string; close: () => void; children: ReactNode }) {
  return (
    <Modal title={title} onClose={close} containerClassName="pr-period-dialog">
      <div className="am-detail pr-periods">
        {children}
        <div><button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng</button></div>
      </div>
    </Modal>
  );
}

export function OvertimeSources(props: Props) {
  const { path, revision } = props;
  const [id, select] = useState<number>();
  const { data, state } = useData<OvertimeResult>(path, revision);
  const report = data && inTarget(data, props) ? data : undefined;
  const row = report?.details.find((detail) => detail.detailId === id);
  return (
    <>
      {state}
      {data && !report && <Alert>Nguồn OT không khớp kỳ hoặc nhân viên đang tra cứu.</Alert>}
      {report && <>
        <p>Căn cứ OT #{report.basisId} · Phiên {report.basisVersion}</p>
        {report.blockers.length > 0 && <Alert type="warning">{sourceReasons(report.blockers)}</Alert>}
        {report.details.length ? <div className="pr-period-table">
          <TableScroll label="Đối chiếu nguồn OT"><table>
            <thead><tr><th scope="col">Ngày / Khoảng OT</th><th scope="col">Xác nhận thực tế</th>
              <th scope="col">Ghi nhận nguồn</th><th scope="col">Đối chiếu</th><th scope="col">Thao tác</th></tr></thead>
            <tbody>{report.details.map((detail) => <tr key={detail.detailId}>
              <th scope="row">{date(detail.workDate)}<small>Đơn #{detail.requestId} · Khoảng #{detail.detailId}</small></th>
              <td>{overtimeDuration(detail.confirmedSeconds)}
                <small>{detail.version != null ? "Phiên " + detail.version : "Chưa xác nhận"} · {sourceName(detail.outcome)}</small></td>
              <td>{sourceName(detail.postingStatus)}
                {detail.postingId != null && <small>Nguồn #{detail.postingId}</small>}
                {detail.reversalId != null && <small>Đảo nguồn #{detail.reversalId}</small>}</td>
              <td>{detail.otherPlan ? "Ngoài kế hoạch của kỳ" : sourceName(detail.status)}
                {detail.blockers.length > 0 && <small>{sourceReasons(detail.blockers)}</small>}</td>
              <td><button type="button" className="text-button" onClick={() => select(detail.detailId)}
                aria-label={"Xem nguồn OT #" + detail.detailId}>Xem nguồn</button></td>
            </tr>)}</tbody>
          </table></TableScroll>
        </div> : <EmptyState title="Chưa có nguồn OT trong kỳ" description="Kết quả xác nhận tăng ca có liên quan sẽ xuất hiện tại đây." />}
        {row && <OvertimeReview {...props} report={report} row={row} close={() => select(undefined)} />}
      </>}
      <SourceHistory<OvertimeVersion> path={path + "/history"} title="Lịch sử nguồn OT" revision={revision}
        columns={["Ngày / Khoảng", "Phiên xác nhận", "Kết quả", "Thời điểm / Ghi nhận nguồn"]}>
        {(version) => <tr key={version.id}>
          <th scope="row">{date(version.workDate)}<small>Khoảng #{version.detailId}</small></th>
          <td>Phiên {version.version} · {version.current ? "Hiện hành" : "Lịch sử"}<small>Xác nhận #{version.id}</small></td>
          <td>{sourceName(version.outcome ?? version.status)}<small>{overtimeDuration(version.confirmedSeconds)}</small></td>
          <td>{timestamp(version.confirmedAt)}
            {version.reopenedAt && <small>Mở lại {timestamp(version.reopenedAt)}</small>}
            {version.postingId != null && <small>Nguồn #{version.postingId}</small>}
            {version.reversalId != null && <small>Đảo #{version.reversalId}</small>}</td>
        </tr>}
      </SourceHistory>
    </>
  );
}

function OvertimeReview({ row, report, close, ...target }: Props & {
  row: OvertimeRow; report: OvertimeResult; close: () => void;
}) {
  const { can } = useAuth();
  const moneyAccess = can("payroll.view_compensation", nonSelfScopes);
  const preview = useData<OvertimePreview>(moneyAccess ? target.path + "/pay-preview" : null, target.revision);
  const result = preview.data;
  const matches = result && inTarget(result, target)
    && result.basisId === report.basisId && result.basisVersion === report.basisVersion;
  const matched = matches && result.rows.find((candidate) => exactOvertimeSource(row, candidate));
  const previewBlockers = result?.blockers.filter((code) => !row.blockers.includes(code)) ?? [];
  return <ReviewModal title={"Đối chiếu nguồn OT #" + row.detailId} close={close}>
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Nguồn và ngày</dt><dd>Đơn #{row.requestId} · {date(row.workDate)}</dd></div>
      <div><dt>Xác nhận</dt><dd>{row.confirmationId == null ? "Chưa xác nhận" : `#${row.confirmationId} · Phiên ${row.version}`}
        <small>{overtimeDuration(row.confirmedSeconds)} · {sourceName(row.outcome)}</small></dd></div>
      <div><dt>Chính sách ngày OT</dt><dd>#{row.overtimePolicyId}<small>Hệ số {row.multiplier ?? "—"}</small></dd></div>
    </dl>
    {row.blockers.length > 0 && <Alert type="warning">{sourceReasons(row.blockers)}</Alert>}
    {preview.state}
    {!moneyAccess && <Alert type="info">Cần quyền xem thu nhập để xem đơn giá và tiền OT dự kiến.</Alert>}
    {result && !matches && <Alert>Căn cứ xem thử đã thay đổi. Tải lại nguồn để đối chiếu.</Alert>}
    {matches && <>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Căn cứ kỳ</dt><dd>Phiên {result.basisVersion}
          <small>{result.componentCodes.map((code) => names[code] ?? code).join(", ")}</small></dd></div>
        <div><dt>Thời gian làm việc thường thực tế</dt><dd>{overtimeDuration(result.actualSeconds == null ? null : Number(result.actualSeconds))}
          <small>Thu nhập làm căn cứ {sourceMoney(result.earnedAmount)} · {sourceMoney(result.hourlyRate)}/giờ</small></dd></div>
        <div><dt>Tiền OT xem thử của khoảng</dt><dd>{sourceMoney(row.status === "READY" && matched && matched.status === "READY"
          ? matched.amount : null)}</dd></div>
      </dl>
      {previewBlockers.length > 0 && <Alert type="warning">{sourceReasons(previewBlockers)}</Alert>}
      {row.version != null && !matched && <Alert type="warning">Phiên OT của kết quả xem thử không khớp nguồn đã chọn.</Alert>}
    </>}
    <Alert type="info">Tiền OT chỉ dùng để đối chiếu trước tính lương. Nguồn nghỉ bù đi theo sổ nghỉ bù.</Alert>
  </ReviewModal>;
}

type Bonus = Block & { awardId: number; proposalId: number; version: number; timing: string; status: string };
type BonusResult = Target & Block & {
  payoutPeriodCode: string; firstLockedAt: string | null; historyUnknown: boolean; entries: Bonus[];
};
type BonusAmounts = Target & {
  entries: (Block & { proposalId: number; version: number; approvedAmount: number | null; previewVnd: number | null })[];
};
type BonusVersion = {
  proposalId: number; version: number; awardId: number; cycleId: number; approvedAt: string;
  approvalDecisionId: number; reviewVersionId: number; reviewVersion: number; bonusPolicyId: number;
  bonusPolicyRevision: number; published: boolean; currentReview: boolean; claimed: boolean;
};

export function BonusSources(props: Props) {
  const { path, revision } = props;
  const [id, select] = useState<number>();
  const { data, state } = useData<BonusResult>(path, revision);
  const report = data && inTarget(data, props) ? data : undefined;
  const row = report?.entries.find((entry) => entry.proposalId === id);
  return <>
    {state}
    {data && !report && <Alert>Nguồn KPI không khớp kỳ hoặc nhân viên đang tra cứu.</Alert>}
    {report && <>
      <p>Kỳ trả {report.payoutPeriodCode} · Mốc khóa đầu vào lần đầu: {report.historyUnknown
        ? "Chưa xác minh" : report.firstLockedAt ? timestamp(report.firstLockedAt) : "Chưa khóa"}</p>
      {report.blockers.length > 0 && <Alert type="warning">{sourceReasons(report.blockers)}</Alert>}
      {report.entries.length ? <div className="pr-period-table">
        <TableScroll label="Đối chiếu nguồn thưởng KPI"><table>
          <thead><tr><th scope="col">Đề xuất / Phiên</th><th scope="col">Mốc khóa</th><th scope="col">Đối chiếu</th><th scope="col">Thao tác</th></tr></thead>
          <tbody>{report.entries.map((entry) => <tr key={entry.proposalId}>
            <th scope="row">#{entry.proposalId} · Phiên {entry.version}<small>Thưởng #{entry.awardId}</small></th>
            <td>{sourceName(entry.timing)}</td><td>{sourceName(entry.status)}
              {entry.blockers.length > 0 && <small>{sourceReasons(entry.blockers)}</small>}</td>
            <td><button type="button" className="text-button" onClick={() => select(entry.proposalId)}
              aria-label={"Xem nguồn KPI #" + entry.proposalId}>Xem nguồn</button></td>
          </tr>)}</tbody>
        </table></TableScroll>
      </div> : <EmptyState title="Chưa có nguồn KPI cho kỳ này"
        description="Kỳ lương vẫn có thể hợp lệ khi không phát sinh đề xuất thưởng." />}
      {row && <BonusReview {...props} row={row} close={() => select(undefined)} />}
    </>}
    <SourceHistory<BonusVersion> path={path + "/history"} title="Lịch sử nguồn KPI" revision={revision}
      columns={["Đề xuất / Phiên", "Chu kỳ và căn cứ duyệt", "Thời điểm duyệt", "Sử dụng nguồn"]}>
      {(version) => <tr key={version.proposalId + ":" + version.version}>
        <th scope="row">#{version.proposalId} · Phiên {version.version}<small>Thưởng #{version.awardId}</small></th>
        <td>Chu kỳ #{version.cycleId} · Đánh giá v{version.reviewVersion} (#{version.reviewVersionId})
          <small>Chính sách #{version.bonusPolicyId} v{version.bonusPolicyRevision} · Quyết định #{version.approvalDecisionId}</small></td>
        <td>{timestamp(version.approvedAt)}<small>{version.published ? "Đã công bố" : "Chưa công bố"}</small></td>
        <td>{version.claimed ? "Đã sử dụng" : "Chưa ghi nhận sử dụng"}
          <small>{version.currentReview ? "Đánh giá hiện hành" : "Đánh giá lịch sử"}</small></td>
      </tr>}
    </SourceHistory>
  </>;
}

function BonusReview({ row, close, ...target }: Props & { row: Bonus; close: () => void }) {
  const { can } = useAuth();
  const moneyAccess = can("payroll.view_compensation", nonSelfScopes);
  const amounts = useData<BonusAmounts>(moneyAccess && row.status === "READY" ? target.path + "/amounts" : null, target.revision);
  const matched = amounts.data && inTarget(amounts.data, target)
    ? amounts.data.entries.find((entry) => entry.proposalId === row.proposalId && entry.version === row.version) : undefined;
  return <ReviewModal title={"Đối chiếu nguồn thưởng KPI #" + row.proposalId} close={close}>
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Đề xuất / Phiên</dt><dd>#{row.proposalId} · Phiên {row.version}</dd></div>
      <div><dt>So với mốc khóa</dt><dd>{sourceName(row.timing)}</dd></div>
      <div><dt>Trạng thái nguồn</dt><dd>{sourceName(row.status)}</dd></div>
    </dl>
    {row.blockers.length > 0 && <Alert type="warning">{sourceReasons(row.blockers)}</Alert>}
    {amounts.state}
    {!moneyAccess && <Alert type="info">Cần quyền xem thu nhập để xem giá trị thưởng.</Alert>}
    {amounts.data && !matched && <Alert type="warning">Phiên giá trị thưởng không khớp nguồn đã chọn.</Alert>}
    {matched && <dl className="pr-period-facts pr-source-cards">
      <div><dt>Số thưởng được duyệt</dt><dd>{sourceMoney(matched.approvedAmount)}</dd></div>
      <div><dt>Thưởng dự kiến của kỳ</dt><dd>{sourceMoney(matched.previewVnd)}</dd></div>
    </dl>}
    {!!matched?.blockers.length && <Alert type="warning">{sourceReasons(matched.blockers)}</Alert>}
    <Alert type="info">Nguồn thưởng lấy theo đề xuất đã duyệt và mốc khóa lần đầu. Giá trị dự kiến chỉ dùng để đối chiếu.</Alert>
  </ReviewModal>;
}

const earningCodes = ["PROJECT_BONUS", "OTHER_EARNINGS"];

export function ManualEarnings({ path, employeeId, periodId, revision }: Props) {
  const [id, select] = useState<number>();
  const { data, state } = useData<EmployeeInputs>(path + "?employeeId=" + employeeId, revision);
  const rows = data && inTarget(data, { employeeId, periodId })
    ? data.manual.filter((row) => earningCodes.includes(row.componentCode)) : [];
  const item = rows.find((row) => row.id === id);
  return <>
    {state}
    {data && !inTarget(data, { employeeId, periodId }) && <Alert>Nguồn thu nhập không khớp nhân viên hoặc kỳ.</Alert>}
    {data && inTarget(data, { employeeId, periodId }) && (rows.length ? <div className="pr-period-table">
      <TableScroll label="Khoản thu nhập liên quan"><table>
        <thead><tr><th scope="col">Khoản thu nhập</th><th scope="col">Trạng thái đầu vào</th><th scope="col">Thao tác</th></tr></thead>
        <tbody>{rows.map((row) => <tr key={row.id}>
          <th scope="row">{names[row.componentCode]}<small>Đầu vào #{row.id}</small></th>
          <td>{row.decision.confirmed ? "Đã xác nhận nguồn" : "Chờ xác nhận nguồn"}</td>
          <td><button type="button" className="text-button" onClick={() => select(row.id)}
            aria-label={"Xem nguồn thu nhập #" + row.id}>Xem nguồn</button></td>
        </tr>)}</tbody>
      </table></TableScroll>
    </div> : <EmptyState title="Chưa có khoản thu nhập thủ công" description="Khoản nhập liên quan đến thu nhập của nhân viên sẽ xuất hiện tại đây." />)}
    {item && <ManualReview row={item} close={() => select(undefined)} />}
  </>;
}

function ManualReview({ row, close }: { row: ManualInput; close: () => void }) {
  const info = row.decision;
  return <ReviewModal title={"Nguồn thu nhập #" + row.id} close={close}>
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Khoản thu nhập</dt><dd>{names[row.componentCode]}</dd></div>
      <div><dt>Giá trị đầu vào</dt><dd>{sourceMoney(row.amount)}</dd></div>
      <div><dt>Chứng từ</dt><dd>{row.evidenceAssetId == null ? "—" : "#" + row.evidenceAssetId}</dd></div>
      <div><dt>Người nhập</dt><dd>#{info.enteredById} · {timestamp(info.enteredAt)}</dd></div>
      <div><dt>Xác nhận nguồn</dt><dd>{info.confirmedAt
        ? `#${info.confirmedById} · ${timestamp(info.confirmedAt)}` : "Chờ xác nhận"}</dd></div>
    </dl>
    {row.sourceNote && <p>{row.sourceNote}</p>}
    <Alert type="info">Đây là giá trị đầu vào theo chứng từ. Thao tác nhập và xác nhận nằm ở Đầu vào của kỳ.</Alert>
  </ReviewModal>;
}
