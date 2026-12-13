import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { departmentApi, employeeApi, positionApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader } from "../components/Common";
import { Icon } from "../components/Icon";
import { EmployeeWork } from "../components/EmployeeDetails";
import type { Employee, EmployeeCreationResponse, Department, EmployeeTypeOption, Gender, Position, TeamOption } from "../types";

const personalFields = [
  { name: "firstName", label: "Tên", maxLength: 75 },
  { name: "lastName", label: "Họ", maxLength: 75 },
  { name: "dateOfBirth", label: vi.people.dateOfBirth, type: "date" },
  { name: "personalEmail", label: vi.people.personalEmail, type: "email", maxLength: 150 },
  { name: "phone", label: vi.people.phone, type: "tel", maxLength: 20 },
  { name: "address", label: "Địa chỉ hiện tại", maxLength: 500 },
  { name: "cccdNumber", label: "Số căn cước công dân", maxLength: 30 },
] as const;

const blank = {
  firstName: "", lastName: "", dateOfBirth: "", gender: "" as Gender | "",
  phone: "", personalEmail: "", address: "", cccdNumber: "",
  hireDate: "", departmentId: "", teamId: "", positionId: "",
  employeeTypeCode: "", version: 0,
};

export function EmployeeFormPage() {
  const { id } = useParams();
  const [reload, setReload] = useState(0);
  const editId = id ? Number(id) : null;
  if (editId !== null && (!Number.isSafeInteger(editId) || editId <= 0)) return <Alert>Mã nhân viên không hợp lệ.</Alert>;
  return <EmployeeForm key={id + "-" + reload} editId={editId} reload={() => setReload(reload + 1)} />;
}

function EmployeeForm({ editId, reload }: { editId: number | null; reload: () => void }) {
  const [profile, setProfile] = useState<Employee>();
  const [conflict, setConflict] = useState(false);
  const navigate = useNavigate();
  const [form, setForm] = useState(blank);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [receipt, setReceipt] = useState<EmployeeCreationResponse>();
  const [teamsLoading, setTeamsLoading] = useState(false);
  const [teamError, setTeamError] = useState("");
  const [teamRetry, setTeamRetry] = useState(0);
  const [teams, setTeams] = useState<TeamOption[]>([]);
  const [positions, setPositions] = useState<Position[]>([]);
  const [types, setTypes] = useState<EmployeeTypeOption[]>([]);
  const [loading, setLoading] = useState(true);
  const [ready, setReady] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [personalEmailEditable, setPersonalEmailEditable] = useState(false);

  useEffect(() => {
    let active = true;
    async function load() {
      try {
        if (editId !== null) {
          const employee = await employeeApi.get(editId);
          if (!employee.actions?.includes("EDIT_PROFILE")) {
            if (active) setError("Bạn không có quyền chỉnh sửa hồ sơ nhân viên này.");
            return;
          }
          if (active) {
            setProfile(employee);
            setPersonalEmailEditable(employee.personalEmailEditable === true);
            setForm({
              ...blank, firstName: employee.firstName, lastName: employee.lastName,
              dateOfBirth: employee.dateOfBirth, gender: employee.gender, phone: employee.phone,
              personalEmail: employee.personalEmail, address: employee.address, version: employee.version,
            });
          }
        } else {
          const [org, jobs, catalog] = await Promise.all([
            departmentApi.list(true), positionApi.list(true), employeeApi.types(),
          ]);
          if (active) {
            setDepartments(org.filter(item => item.canCreateEmployee));
            setPositions(jobs);
            setTypes(catalog);
          }
        }
        if (active) setReady(true);
      } catch (requestError) {
        if (active) setError(errorMessage(requestError));
      } finally {
        if (active) setLoading(false);
      }
    }
    void load();
    return () => { active = false; };
  }, [editId]);

  useEffect(() => {
    if (!form.departmentId) return;
    let active = true;
    employeeApi.teams(Number(form.departmentId))
      .then((items) => { if (active) { setTeams(items); setTeamsLoading(false); } })
      .catch((requestError: unknown) => { if (active) { setTeamError(errorMessage(requestError)); setTeamsLoading(false); } });
    return () => { active = false; };
  }, [form.departmentId, teamRetry]);

  function setField<K extends keyof typeof blank>(field: K, value: (typeof blank)[K]) {
    setForm((current) => ({ ...current, [field]: value }));
    if (fieldErrors[field] || field === "hireDate") {
      setFieldErrors(current => ({ ...current, [field]: "", ...(field === "hireDate" ? { dateOfBirth: "" } : {}) }));
      if (!conflict) setError("");
    }
  }

  const type = types.find(item => item.code === form.employeeTypeCode);
  const team = teams.find(item => String(item.id) === form.teamId);
  const lacksProvision = Boolean(type?.autoCreateAccount && team && !team.canProvision);
  const invalidSelection = editId === null && (!type || !team || lacksProvision || !form.positionId || teamsLoading);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!form.gender || submitting || invalidSelection || conflict) return;
    {
      const errors: Record<string, string> = {};
      for (const { name } of personalFields) {
        if ((name !== "cccdNumber" || !profile) && !form[name].trim()) errors[name] = "Vui lòng nhập thông tin này.";
      }
      if (form.dateOfBirth >= (profile?.hireDate ?? form.hireDate) || (profile?.actualJoinDate && form.dateOfBirth >= profile.actualJoinDate)) {
        errors.dateOfBirth = "Ngày sinh phải trước ngày tuyển dụng và ngày thực nhận việc.";
      }
      if (Object.keys(errors).length) { setFieldErrors(errors); return; }
    }
    setSubmitting(true);
    setError("");
    setFieldErrors({});
    const personal = {
      firstName: form.firstName, lastName: form.lastName, dateOfBirth: form.dateOfBirth,
      gender: form.gender, phone: form.phone, personalEmail: form.personalEmail, address: form.address,
    };
    try {
      if (editId !== null) {
        const updated = await employeeApi.update(editId, {
          ...personal, cccdNumber: form.cccdNumber.trim() || null, version: form.version,
        });
        if (!updated) {
          navigate("/employees", { replace: true });
          return;
        }
        navigate("/employees/" + updated.id, {
          replace: true, state: { success: "Đã cập nhật hồ sơ nhân viên." },
        });
      } else {
        const created = await employeeApi.create({
          ...personal, cccdNumber: form.cccdNumber, hireDate: form.hireDate,
          departmentId: Number(form.departmentId), teamId: Number(form.teamId), positionId: Number(form.positionId),
          employeeTypeCode: form.employeeTypeCode,
          reportingProfile: null,
        });
        if (!created.employee.profileVisible) {
          setForm(blank);
          setReceipt(created);
          return;
        }
        navigate("/employees/" + created.employee.id, {
          replace: true,
          state: { success: "Đã tạo hồ sơ nhân viên.", provisioningWarning: created.provisioningWarning },
        });
      }
    } catch (requestError) {
      setError(errorMessage(requestError));
      if (requestError instanceof ApiRequestError) {
        setFieldErrors(requestError.fieldMessages);
        if (requestError.status === 403) setReady(false);
        if (profile && (requestError.status === 409 || requestError.fieldErrors.personalEmail)) setConflict(true);
      }
    } finally {
      setSubmitting(false);
    }
  }

  if (receipt) return <div className="page">
    <PageHeader title="Đã tạo hồ sơ nhân viên" />
    <section className="panel form-section">
      <p>{vi.people.employeeCode} · <strong>{receipt.employee.employeeCode}</strong></p>
      <p>Email công ty · <strong>{receipt.employee.companyEmail}</strong></p>
      {receipt.provisioningWarning && <Alert type="warning">{receipt.provisioningWarning}</Alert>}
      <p>Bạn chưa có quyền mở hồ sơ này.</p>
      <button className="button button-secondary" onClick={reload}>Thêm nhân viên khác</button>
    </section>
  </div>;
  const cancelPath = editId === null ? "/employees" : "/employees/" + editId;

  return (
    <div className="page form-page">
      <Link to={cancelPath} className="back-link"><Icon name="arrowLeft" /> {vi.common.back}</Link>
      <PageHeader title={editId === null ? vi.people.addEmployee : "Chỉnh sửa hồ sơ nhân viên"} />
      {error && <Alert>{error} {(conflict || !ready) && !loading &&
        <button type="button" className="text-button" disabled={submitting} onClick={reload}>Tải lại hồ sơ</button>}</Alert>}
      {loading ? <LoadingState /> : ready && (
        <form onSubmit={submit} autoComplete="off" className={profile ? "employee-edit" : "employee-add"}>
          {profile && <section className="panel employee-identity">
            <h2>{profile.fullName}</h2>
            <p>{vi.people.employeeCode} · <strong>{profile.employeeCode}</strong></p>
            <p>Email công ty · <strong>{profile.companyEmail}</strong></p>
            <p className="muted">Mã nhân viên và email công ty được giữ nguyên khi đổi tên. Thông tin công việc chỉ để xem.</p>
          </section>}
          <section className="panel form-section">
            <div className="panel-heading"><h2>Thông tin cá nhân</h2></div>
            <p className="field-hint">Các trường có dấu * là bắt buộc.</p>
            <div className="form-grid">
              {personalFields.map((field) => (
                <label key={field.name}>
                  <span>{field.label}{(!profile || field.name !== "cccdNumber") && " *"}</span>
                  <input
                    name={field.name}
                    value={form[field.name]}
                    aria-invalid={Boolean(fieldErrors[field.name])}
                    aria-errormessage={fieldErrors[field.name] ? "error-" + field.name : undefined}
                    onChange={(event) => setField(field.name, event.target.value)}
                    type={field.name === "cccdNumber" ? "password" : "type" in field ? field.type : "text"}
                    maxLength={"maxLength" in field ? field.maxLength : undefined}
                    required={field.name !== "cccdNumber" || editId === null}
                    readOnly={field.name === "personalEmail" && editId !== null && !personalEmailEditable}
                    aria-describedby={field.name === "personalEmail" && editId !== null && !personalEmailEditable ? "personal-email-policy" : undefined}
                    autoComplete="off"
                  />
                  {field.name === "personalEmail" && editId !== null && !personalEmailEditable && (
                    <small id="personal-email-policy" className="field-hint">Email cá nhân chỉ được xem trong hồ sơ này. Đây là địa chỉ liên hệ dùng để kích hoạt tài khoản và đặt lại mật khẩu.</small>
                  )}
                  {field.name === "cccdNumber" && editId !== null && (
                    <small className="field-hint">Để trống nếu muốn giữ nguyên số hiện tại.</small>
                  )}
                  {fieldErrors[field.name] && <small id={"error-" + field.name} className="field-error">{fieldErrors[field.name]}</small>}
                </label>
              ))}
              <label>
                <span>{vi.people.gender} *</span>
                <select name="gender" required value={form.gender} onChange={(event) => setField("gender", event.target.value as Gender | "")}>
                  <option value="">Chọn giới tính</option>
                  <option value="FEMALE">Nữ</option>
                  <option value="MALE">Nam</option>
                  <option value="OTHER">Khác</option>
                </select>
                {fieldErrors.gender && <small className="field-error">{fieldErrors.gender}</small>}
              </label>
            </div>
          </section>
          {!profile && <>
            <section className="panel form-section">
              <div className="panel-heading"><h2>Thông tin công việc</h2></div>
              <div className="form-grid">
                <label>
                  <span>{vi.people.departments} *</span>
                  <select name="departmentId" required value={form.departmentId} onChange={event => {
                    const departmentId = event.target.value;
                    setTeams([]);
                    setTeamError("");
                    setTeamsLoading(Boolean(departmentId));
                    setFieldErrors(current => ({ ...current, departmentId: "", teamId: "" }));
                    setForm(current => ({ ...current, departmentId, teamId: "" }));
                  }}>
                    <option value="">Chọn phòng ban</option>
                    {departments.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                  {fieldErrors.departmentId && <small className="field-error">{fieldErrors.departmentId}</small>}
                </label>
                <label>
                  <span>{vi.people.teams} *</span>
                  <select name="teamId" required disabled={!form.departmentId || teamsLoading || !teams.length}
                    value={form.teamId} onChange={event => setField("teamId", event.target.value)}>
                    <option value="">{!form.departmentId ? "Chọn phòng ban trước" : teamsLoading ? "Đang tải nhóm…"
                      : teamError ? "Chưa tải được nhóm" : !teams.length ? "Không có nhóm phù hợp" : "Chọn nhóm"}</option>
                    {teams.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                  {fieldErrors.teamId && <small className="field-error">{fieldErrors.teamId}</small>}
                </label>
                <label>
                  <span>{vi.people.positions} *</span>
                  <select name="positionId" required value={form.positionId} onChange={event => setField("positionId", event.target.value)}>
                    <option value="">Chọn chức danh</option>
                    {positions.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                  {fieldErrors.positionId && <small className="field-error">{fieldErrors.positionId}</small>}
                </label>
                <label>
                  <span>{vi.people.employeeType} *</span>
                  <select name="employeeTypeCode" required value={form.employeeTypeCode} onChange={event => setField("employeeTypeCode", event.target.value)}>
                    <option value="">Chọn loại nhân viên</option>
                    {types.map(item => <option key={item.code} value={item.code}>{item.name}</option>)}
                  </select>
                  {fieldErrors.employeeTypeCode && <small className="field-error">{fieldErrors.employeeTypeCode}</small>}
                </label>
                <label>
                  <span>{vi.people.plannedJoinDate} *</span>
                  <input name="hireDate" required type="date" value={form.hireDate} onChange={event => setField("hireDate", event.target.value)} />
                  {fieldErrors.hireDate && <small className="field-error">{fieldErrors.hireDate}</small>}
                </label>
              </div>
              {teamError && <Alert>{teamError} <button type="button" className="text-button" onClick={() => {
                setTeamError(""); setTeamsLoading(true); setTeamRetry(teamRetry + 1);
              }}>{vi.common.retry}</button></Alert>}
              {(!departments.length || !positions.length || !types.length) &&
                <Alert type="warning">Cần có phòng ban, chức danh và loại nhân viên đang hoạt động trong phạm vi được phép tạo.</Alert>}
            </section>
            <section className="panel form-section employee-policy" aria-live="polite">
              <h2>Chính sách cấp tài khoản</h2>
              <p>{!type ? "Chọn loại nhân viên để xem chính sách cấp tài khoản."
                : type.autoCreateAccount ? "Hệ thống sẽ tạo tài khoản chờ kích hoạt. Email kích hoạt được gửi đến email cá nhân."
                : "Hệ thống sẽ tạo hồ sơ và cấp email công ty. Tài khoản chưa được tạo."}</p>
              {lacksProvision && <Alert>Bạn chưa có quyền cấp tài khoản cho nhóm này. Loại nhân viên đã chọn yêu cầu cấp tài khoản khi tạo hồ sơ.</Alert>}
            </section>
            <section className="panel detail-section">
              <h2>Định danh và trạng thái ban đầu</h2>
              <dl className="details-list">
                <div><dt>{vi.people.employeeCode}</dt><dd>Cấp khi tạo hồ sơ</dd></div>
                <div><dt>Email công ty</dt><dd>Theo cấu hình tổ chức</dd></div>
                <div><dt>{vi.people.managementLevel}</dt><dd>{vi.people.employees}</dd></div>
                <div><dt>{vi.people.employeeStatus}</dt><dd>Chờ tiếp nhận</dd></div>
              </dl>
              <p className="field-hint">Ngày dự kiến không tự xác nhận nhận việc. Tuyến báo cáo được xác định từ phân công có hiệu lực.</p>
            </section>
          </>}
          {profile && <EmployeeWork employee={profile} readOnly />}
          <div className="form-footer">
            <Link to={cancelPath} className="button button-secondary">{vi.common.cancel}</Link>
            <button type="submit" className="button button-primary" disabled={submitting || invalidSelection || conflict}>
              {submitting ? vi.common.saving : profile ? "Lưu hồ sơ nhân viên" : "Tạo hồ sơ nhân viên"}
            </button>
          </div>
        </form>
      )}
    </div>
  );
}
