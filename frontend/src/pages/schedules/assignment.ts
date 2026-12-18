export type Assignment = {
  id: number;
  scheduleId: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  reason: string;
  createdById: number | null;
  createdAt: string | null;
  configurationIssues: {
    id: number;
    state: string;
    blocking: boolean;
    details: string;
  }[];
};

export type EmployeeTarget = {
  employeeId: number;
  fullName: string;
  employeeCode?: string;
};

export function assignmentOn(rows: Assignment[], day: string) {
  return rows.find(
    (row) => row.effectiveFrom <= day && (!row.effectiveTo || day < row.effectiveTo),
  );
}

export function employeeLabel(person: EmployeeTarget) {
  return person.fullName + (person.employeeCode ? " · " + person.employeeCode : "");
}
