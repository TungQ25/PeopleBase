import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { departmentApi, employeeApi, positionApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader } from "../components/Common";
import { Icon } from "../components/Icon";
import type { Department, EmployeeTypeOption, Gender, Position, TeamOption } from "../types";

const personalFields = [
  { name: "firstName", label: "First name", maxLength: 75 },
  { name: "lastName", label: "Last name", maxLength: 75 },
  { name: "dateOfBirth", label: "Date of birth", type: "date" },
  { name: "personalEmail", label: "Personal email", type: "email", maxLength: 150 },
  { name: "phone", label: "Phone", type: "tel", maxLength: 20 },
  { name: "address", label: "Current address", maxLength: 500 },
  { name: "cccdNumber", label: "Citizen identification number", maxLength: 30 },
] as const;

const blank = {
  firstName: "", lastName: "", dateOfBirth: "", gender: "" as Gender | "",
  phone: "", personalEmail: "", address: "", cccdNumber: "",
  hireDate: "", departmentId: "", teamId: "", positionId: "",
  employeeTypeCode: "", prefersHrReporting: false, version: 0,
};

export function EmployeeFormPage() {
  const { id } = useParams();
  const editId = id ? Number(id) : null;
  const navigate = useNavigate();
  const [form, setForm] = useState(blank);
  const [departments, setDepartments] = useState<Department[]>([]);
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
          if (!employee.actions.includes("EDIT_PROFILE")) {
            if (active) setError("You do not have permission to edit this employee profile.");
            return;
          }
          if (active) {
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
            setDepartments(org);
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
      .then((items) => { if (active) setTeams(items); })
      .catch((requestError: unknown) => { if (active) setError(errorMessage(requestError)); });
    return () => { active = false; };
  }, [form.departmentId]);

  function setField<K extends keyof typeof blank>(field: K, value: (typeof blank)[K]) {
    setForm((current) => ({ ...current, [field]: value }));
    if (fieldErrors[field]) setFieldErrors((current) => ({ ...current, [field]: "" }));
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!form.gender) return;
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
        navigate("/employees/" + updated.id, {
          replace: true, state: { success: "Employee profile updated." },
        });
      } else {
        const created = await employeeApi.create({
          ...personal, cccdNumber: form.cccdNumber, hireDate: form.hireDate,
          departmentId: Number(form.departmentId), teamId: Number(form.teamId), positionId: Number(form.positionId),
          employeeTypeCode: form.employeeTypeCode,
          reportingProfile: form.prefersHrReporting ? "HR_SPECIALIST" : null,
        });
        navigate("/employees/" + created.employee.id, {
          replace: true,
          state: { success: "Employee profile created.", provisioningWarning: created.provisioningWarning },
        });
      }
    } catch (requestError) {
      setError(errorMessage(requestError));
      if (requestError instanceof ApiRequestError) setFieldErrors(requestError.fieldErrors);
    } finally {
      setSubmitting(false);
    }
  }

  const department = departments.find((item) => String(item.id) === form.departmentId);
  const cancelPath = editId === null ? "/employees" : "/employees/" + editId;

  return (
    <div className="page form-page">
      <Link to={cancelPath} className="back-link"><Icon name="arrowLeft" /> Back</Link>
      <PageHeader title={editId === null ? "Add employee" : "Edit employee profile"} />
      {error && <Alert>{error}</Alert>}
      {loading ? <LoadingState /> : ready && (
        <form onSubmit={submit}>
          <section className="panel form-section">
            <div className="panel-heading"><h2>Personal information</h2></div>
            <div className="form-grid">
              {personalFields.map((field) => (
                <label key={field.name}>
                  <span>{field.label}</span>
                  <input
                    value={form[field.name]}
                    onChange={(event) => setField(field.name, event.target.value)}
                    type={"type" in field ? field.type : "text"}
                    maxLength={"maxLength" in field ? field.maxLength : undefined}
                    required={field.name !== "cccdNumber" || editId === null}
                    readOnly={field.name === "personalEmail" && editId !== null && !personalEmailEditable}
                    aria-describedby={field.name === "personalEmail" && editId !== null && !personalEmailEditable ? "personal-email-policy" : undefined}
                    autoComplete={field.name === "cccdNumber" ? "off" : undefined}
                  />
                  {field.name === "personalEmail" && editId !== null && !personalEmailEditable && (
                    <small id="personal-email-policy" className="field-hint">Personal email is read-only in this profile. It is a managed contact for activation and password reset.</small>
                  )}
                  {field.name === "cccdNumber" && editId !== null && (
                    <small className="field-hint">Leave blank to keep the current number.</small>
                  )}
                  {fieldErrors[field.name] && <small className="field-error">{fieldErrors[field.name]}</small>}
                </label>
              ))}
              <label>
                <span>Gender</span>
                <select required value={form.gender} onChange={(event) => setField("gender", event.target.value as Gender | "")}>
                  <option value="">Select gender</option>
                  <option value="FEMALE">Female</option>
                  <option value="MALE">Male</option>
                  <option value="OTHER">Other</option>
                </select>
              </label>
            </div>
          </section>
          {editId === null && (
            <section className="panel form-section">
              <div className="panel-heading"><h2>Work information</h2></div>
              <div className="form-grid">
                <label>
                  <span>Employee type</span>
                  <select required value={form.employeeTypeCode} onChange={(event) => setField("employeeTypeCode", event.target.value)}>
                    <option value="">Select employee type</option>
                    {types.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
                  </select>
                </label>
                <label>
                  <span>Planned join date</span>
                  <input required type="date" value={form.hireDate} onChange={(event) => setField("hireDate", event.target.value)} />
                </label>
                <label>
                  <span>Department</span>
                  <select required value={form.departmentId} onChange={(event) => {
                    const departmentId = event.target.value;
                    setTeams([]);
                    setForm((current) => ({ ...current, departmentId, teamId: "", prefersHrReporting: false }));
                  }}>
                    <option value="">Select department</option>
                    {departments.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                </label>
                <label>
                  <span>Team</span>
                  <select required value={form.teamId} disabled={!form.departmentId} onChange={(event) => setField("teamId", event.target.value)}>
                    <option value="">{form.departmentId && teams.length === 0 ? "No active teams" : "Select team"}</option>
                    {teams.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                </label>
                <label>
                  <span>Position</span>
                  <select required value={form.positionId} onChange={(event) => setField("positionId", event.target.value)}>
                    <option value="">Select position</option>
                    {positions.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
                  </select>
                </label>
                {department?.hrDepartment && (
                  <label>
                    <span>Reporting profile</span>
                    <select value={form.prefersHrReporting ? "HR_SPECIALIST" : ""} onChange={(event) => setField("prefersHrReporting", Boolean(event.target.value))}>
                      <option value="">Standard</option>
                      <option value="HR_SPECIALIST">HR Specialist</option>
                    </select>
                  </label>
                )}
              </div>
            </section>
          )}
          <div className="form-footer">
            <Link to={cancelPath} className="button button-secondary">Cancel</Link>
            <button type="submit" className="button button-primary" disabled={submitting}>
              {submitting ? "Saving…" : "Save employee"}
            </button>
          </div>
        </form>
      )}
    </div>
  );
}
