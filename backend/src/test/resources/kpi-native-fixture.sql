-- INT-05 historical native source fixture. Explicit approved UTC calendar and actor placements from 2020; grants remain live-time bounded.
-- Fresh peoplebase_api_ci only. The one bootstrap owner has a per-run random password.
INSERT INTO organization_settings(singleton_key, revision, business_timezone, email_domain,
    email_naming_rule, employee_code_format, effective_from, approved_by_id, approved_at)
SELECT 1, 1, 'UTC', 'example.test', '{"pattern":"FIRST_DOT_LAST"}',
    '{"prefix":"NEW","minimumDigits":4}', DATE '2020-01-01', id, TIMESTAMPTZ '2019-12-31 00:00:00+00'
FROM user_accounts WHERE username = 'apiowner';

INSERT INTO departments(id, code, name, is_hr_department)
VALUES (101, 'LAB', 'Lab', false), (102, 'HR', 'Human Resources', true);
INSERT INTO positions(id, code, name) VALUES (101, 'LAB', 'Lab');
INSERT INTO teams(id, department_id, code, name)
VALUES (101, 101, 'A', 'Alpha'), (102, 101, 'B', 'Beta'), (103, 102, 'C', 'Gamma');

INSERT INTO employees(id, employee_code, company_email, first_name, last_name, date_of_birth,
    gender, personal_email, phone, address, cccd_ciphertext, cccd_fingerprint,
    employee_type_id, hire_date, actual_join_date, status)
SELECT n, 'LAB' || n, n || '@example.test', 'Lab', 'Member' || n, DATE '1990-01-01',
    'OTHER', n || '@private.test', '0000000000', 'Lab', decode(repeat('00', 32), 'hex'),
    lpad(n::text, 64, '0'), (SELECT id FROM employee_types WHERE code = 'REGULAR'),
    DATE '2020-01-01', DATE '2020-01-01', 'ACTIVE'
FROM generate_series(101, 116) AS n;

INSERT INTO employee_assignments(employee_id, department_id, team_id, position_id,
    effective_from, reason, management_level, provenance)
SELECT id, CASE WHEN id = 104 THEN NULL WHEN id IN (105,106) THEN 102 ELSE 101 END,
    CASE WHEN id = 104 THEN NULL WHEN id IN (105,106) THEN 103 WHEN id IN (101,102) THEN 101 ELSE 102 END,
    101, DATE '2020-01-01', 'API fixture',
    CASE id WHEN 101 THEN 'TEAM_MANAGER' WHEN 104 THEN 'CEO'
        WHEN 105 THEN 'DEPARTMENT_MANAGER' ELSE 'EMPLOYEE' END, 'INITIAL'
FROM employees;
INSERT INTO manager_assignments(manager_id, department_id, team_id, management_level, effective_from)
VALUES (101, NULL, 101, 'TEAM_MANAGER', DATE '2020-01-01'),
       (105, 102, NULL, 'DEPARTMENT_MANAGER', DATE '2020-01-01');

INSERT INTO user_accounts(id, username, employee_id, account_type, password_hash, status, activated_at, password_changed_at)
SELECT e.id, 'member' || e.id, e.id, 'MEMBER', a.password_hash, 'ACTIVE', now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC'
FROM employees e CROSS JOIN user_accounts a WHERE a.username = 'apiowner';

UPDATE user_accounts SET status = 'PENDING_ACTIVATION', password_hash = NULL,
    activated_at = NULL, password_changed_at = NULL WHERE id = 115;

-- The team manager has a wider scope only for organization.view, never employee.view.
INSERT INTO roles(id, code, name, default_scope)
VALUES (101, 'CATALOG', 'Catalog', 'ORGANIZATION'), (102, 'READER', 'Reader', 'ORGANIZATION'),
       (103, 'GUARDED', 'Protected reader', 'ORGANIZATION');
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON
    (r.id = 101 AND p.code = 'organization.view') OR
    (r.id = 102 AND p.code = 'employee.view') OR
    (r.id = 103 AND p.code = 'employee.view_protected');
INSERT INTO account_roles(account_id, role_id, valid_from, valid_to, granted_by_id, reason)
SELECT member_id, role_id, now() + starts * interval '1 day', now() + ends * interval '1 day', a.id, 'API fixture'
FROM (VALUES (101,101,-1,1), (103,102,-1,1), (106,102,-1,1), (106,103,-1,1),
             (109,102,-2,-1), (110,102,1,2)) AS grants(member_id,role_id,starts,ends)
CROSS JOIN user_accounts a WHERE a.username = 'apiowner';
