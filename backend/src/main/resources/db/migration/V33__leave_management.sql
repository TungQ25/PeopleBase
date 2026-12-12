-- V32 is reserved for Attendance Manual Processing. No role or management level grants.
INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.manage_policy','Quản lý loại nghỉ và chính sách phép năm','leave',true),
    ('leave.manage_assignment','Quản lý gán chính sách phép năm','leave',true),
    ('leave.manage_assignment_protected','Quản lý gán chính sách phép năm cho đối tượng được bảo vệ','leave',true);

-- A replacement remains pending until the effective-date check succeeds.
CREATE TABLE leave_assignment_checks (
    assignment_id BIGINT PRIMARY KEY REFERENCES leave_policy_assignments(id),
    previous_id BIGINT NOT NULL UNIQUE REFERENCES leave_policy_assignments(id),
    checked_at TIMESTAMPTZ,
    blocking_issue VARCHAR(80),
    CHECK (assignment_id <> previous_id),
    CHECK (blocking_issue IS NULL OR checked_at IS NOT NULL)
);
CREATE INDEX idx_leave_assignment_pending ON leave_assignment_checks(assignment_id) WHERE checked_at IS NULL;
