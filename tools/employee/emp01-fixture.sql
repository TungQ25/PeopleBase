-- Requires a fresh, isolated V37 lab with a single synthetic bootstrap owner.
BEGIN;
DO $$
BEGIN
    IF current_database() <> 'emp01' OR current_user <> 'emplab' OR inet_server_port() IS DISTINCT FROM 55448
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1' OR EXISTS (SELECT FROM employees)
       OR (SELECT count(*) FROM user_accounts) <> 1
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='empfixture' AND account_type='SYSTEM_OWNER')
    THEN RAISE EXCEPTION 'Expected empty EMP-01 fixture'; END IF;
END $$;
INSERT INTO organization_settings(singleton_key,revision,business_timezone,email_domain,email_naming_rule,
    employee_code_format,effective_from,created_by_id,approved_by_id,approved_at)
SELECT 1,1,'Asia/Ho_Chi_Minh','example.test','{"pattern":"FIRST_DOT_LAST"}',
    '{"prefix":"EMP-","minimumDigits":6}',DATE '2020-01-01',id,id,CURRENT_TIMESTAMP FROM user_accounts;

INSERT INTO departments(id,code,name,is_hr_department) VALUES (1,'ENG','Engineering',false),(2,'HR','Human Resources',true);
INSERT INTO teams(id,code,name,department_id) VALUES (1,'BLUE','Blue',1),(2,'GREEN','Green',1),(3,'HR','HR Team',2);
INSERT INTO positions(id,code,name) VALUES (1,'LAB','Lab position');

INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,termination_date,status)
SELECT i,'EMP-'||lpad(i::text,6,'0'),'member'||i||'@example.test','Fixture',
    CASE i WHEN 5 THEN 'ProtectedChief' WHEN 6 THEN 'ProtectedHead' ELSE 'Member'||i END,
    DATE '1990-01-01','OTHER','contact'||i||'@example.test','123','Lab',decode(repeat('ab',29),'hex'),
    lpad(i::text,64,'0'),(SELECT id FROM employee_types WHERE code=CASE i WHEN 5 THEN 'CONTRACTOR' WHEN 7 THEN 'INTERN' ELSE 'REGULAR' END),
    DATE '2020-01-01',CASE WHEN i<>32 THEN DATE '2020-01-01' END,CASE WHEN i=34 THEN DATE '2022-01-01' END,
    CASE i WHEN 32 THEN 'PENDING_ONBOARDING' WHEN 33 THEN 'TEMPORARILY_INACTIVE' WHEN 34 THEN 'RESIGNED' ELSE 'ACTIVE' END
FROM generate_series(1,34) i;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,effective_to,management_level,reason,provenance)
SELECT id,CASE WHEN id=5 THEN NULL WHEN id IN (4,6) THEN 2 ELSE 1 END,
    CASE WHEN id=5 THEN NULL WHEN id IN (4,6) THEN 3 WHEN id IN (3,8) THEN 2 ELSE 1 END,1,DATE '2020-01-01',
    CASE WHEN id=34 THEN DATE '2022-01-02' WHEN id=7 THEN CURRENT_DATE+5 END,
    CASE WHEN id=5 THEN 'CEO' WHEN id IN (3,6) THEN 'DEPARTMENT_MANAGER' WHEN id=2 THEN 'TEAM_MANAGER' ELSE 'EMPLOYEE' END,
    'EMP01 lab','EMP01' FROM employees;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
VALUES(7,2,3,1,CURRENT_DATE+5,'EMPLOYEE','Future lab','EMP01');
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',DATE '2020-01-01','empfixture' FROM employees WHERE status='ACTIVE';
INSERT INTO manager_assignments(manager_id,department_id,team_id,management_level,effective_from)
VALUES (2,NULL,1,'TEAM_MANAGER','2020-01-01'),(3,1,NULL,'DEPARTMENT_MANAGER','2020-01-01'),(6,2,NULL,'DEPARTMENT_MANAGER','2020-01-01');
INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
SELECT company_email,e.id,'MEMBER','ACTIVE',a.password_hash,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
FROM employees e CROSS JOIN user_accounts a WHERE e.id IN (1,2,3,4,5,6,9,10,11) AND a.account_type='SYSTEM_OWNER';

-- Exercise distinct write/read scopes without changing any default grant.
INSERT INTO roles(code,name,default_scope,active)
VALUES ('LAB_EDIT','Lab team edit','TEAM',true),('LAB_WRITE','Lab write only','ORGANIZATION',true),
       ('LAB_READ','Lab read only','ORGANIZATION',true),('LAB_SELF','Lab self grant','SELF',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON p.code=CASE WHEN r.code IN ('LAB_EDIT','LAB_WRITE') THEN 'employee.update' ELSE 'employee.view' END
WHERE r.code LIKE 'LAB%';
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,CURRENT_TIMESTAMP-INTERVAL '1 day',o.id,'EMP01 isolated lab'
FROM user_accounts a JOIN roles r ON r.code=CASE a.employee_id WHEN 4 THEN 'HR_SPECIALIST' WHEN 2 THEN 'LAB_EDIT'
    WHEN 9 THEN 'LAB_WRITE' WHEN 10 THEN 'LAB_READ' WHEN 11 THEN 'LAB_SELF' END
CROSS JOIN user_accounts o WHERE o.account_type='SYSTEM_OWNER';
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,CURRENT_TIMESTAMP-INTERVAL '1 day',o.id,'EMP01 test inactive scope'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE a.employee_id=3 AND r.code='LAB_EDIT' AND o.account_type='SYSTEM_OWNER';
COMMIT;
