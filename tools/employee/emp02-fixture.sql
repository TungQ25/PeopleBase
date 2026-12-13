-- Only for a new isolated V37 database. Run once, after synthetic bootstrap.
BEGIN;
DO $$
BEGIN
    IF current_database() <> 'emp02' OR current_user <> 'emp2lab' OR inet_server_port() IS DISTINCT FROM 55449
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1' OR EXISTS (SELECT FROM employees)
       OR EXISTS (SELECT FROM organization_settings) OR (SELECT count(*) FROM user_accounts) <> 1
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='onboardfixture' AND account_type='SYSTEM_OWNER')
    THEN RAISE EXCEPTION 'Expected empty EMP-02 fixture'; END IF;
END $$;

-- No effective policy until the integration probe approves the synthetic draft.
INSERT INTO organization_settings(singleton_key,revision,business_timezone,email_domain,email_naming_rule,
    employee_code_format,effective_from,created_by_id,approved_by_id,approved_at)
SELECT 1,2,'Asia/Ho_Chi_Minh','future.example.test','{"pattern":"LAST_DOT_FIRST"}',
    '{"prefix":"NEXT-","minimumDigits":5}',CURRENT_DATE+40,id,id,CURRENT_TIMESTAMP FROM user_accounts;
INSERT INTO organization_settings(singleton_key,revision,business_timezone,email_domain,email_naming_rule,
    employee_code_format,effective_from,effective_to,created_by_id)
SELECT 1,1,'Asia/Ho_Chi_Minh','example.test','{"pattern":"FIRST_DOT_LAST"}',
    '{"prefix":"LAB-","minimumDigits":6}',CURRENT_DATE-2,CURRENT_DATE+40,id FROM user_accounts;

INSERT INTO departments(id,code,name,is_hr_department,active) VALUES
    (801,'LAB','Onboarding Lab',false,true),(802,'PEOPLE','People',true,true),(803,'ARCHIVED','Archived',false,false);
INSERT INTO teams(id,code,name,department_id,active) VALUES
    (801,'NORTH','North',801,true),(802,'SOUTH','South',801,true),(803,'HIDDEN','Hidden',801,false),
    (804,'PEOPLE','People team',802,true),(805,'OLD','Old',803,false);
INSERT INTO positions(id,code,name,active) VALUES (801,'LAB','Lab position',true),(802,'ARCHIVED','Archived',false);
INSERT INTO employee_types(code,name,active,auto_create_account) VALUES('INACTIVE_LAB','Inactive',false,false);

INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT 9000+i,'ACTOR-'||i,'actor'||i||'@example.test','Synthetic','Actor'||i,
    DATE '1990-01-01','OTHER','contact'||i||'@example.test','123','Lab',decode(repeat('ab',29),'hex'),
    lpad(i::text,64,'0'),(SELECT id FROM employee_types WHERE code='REGULAR'),
    DATE '2020-01-01',DATE '2020-01-01','ACTIVE' FROM generate_series(1,8) i;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
SELECT id,CASE WHEN id=9007 THEN NULL WHEN id IN (9006,9008) THEN 802 ELSE 801 END,
    CASE WHEN id=9007 THEN NULL WHEN id IN (9006,9008) THEN 804 WHEN id=9002 THEN 802 ELSE 801 END,801,DATE '2020-01-01',
    CASE WHEN id=9007 THEN 'CEO' WHEN id IN (9002,9008) THEN 'DEPARTMENT_MANAGER' WHEN id=9001 THEN 'TEAM_MANAGER' ELSE 'EMPLOYEE' END,
    'Synthetic actor','EMP02' FROM employees;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',DATE '2020-01-01','onboardfixture' FROM employees;
INSERT INTO manager_assignments(manager_id,department_id,team_id,management_level,effective_from) VALUES
    (9001,NULL,801,'TEAM_MANAGER','2020-01-01'),(9002,801,NULL,'DEPARTMENT_MANAGER','2020-01-01'),
    (9008,802,NULL,'DEPARTMENT_MANAGER','2020-01-01');
INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
SELECT company_email,e.id,'MEMBER','ACTIVE',u.password_hash,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
FROM employees e CROSS JOIN user_accounts u WHERE u.account_type='SYSTEM_OWNER';

INSERT INTO roles(code,name,default_scope,active) VALUES
    ('LAB_TEAM','Team onboarding','TEAM',true),('LAB_DEPT','Department confirm','DEPARTMENT',true),
    ('LAB_WRITE','Create only','ORGANIZATION',true),('LAB_CLOSE','Close only','ORGANIZATION',true),
    ('LAB_VIEW','View only','ORGANIZATION',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON
    (r.code='LAB_TEAM' AND p.code IN ('employee.create','employee.confirm_join','employee.cancel_onboarding')) OR
    (r.code='LAB_DEPT' AND p.code='employee.confirm_join') OR
    (r.code='LAB_WRITE' AND p.code='employee.create') OR
    (r.code='LAB_CLOSE' AND p.code='employee.cancel_onboarding') OR
    (r.code='LAB_VIEW' AND p.code='employee.view');
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,CURRENT_TIMESTAMP-INTERVAL '1 day',o.id,'EMP02 isolated lab'
FROM user_accounts a JOIN roles r ON r.code=CASE a.employee_id WHEN 9001 THEN 'LAB_TEAM' WHEN 9002 THEN 'LAB_DEPT'
    WHEN 9003 THEN 'LAB_WRITE' WHEN 9004 THEN 'LAB_CLOSE' WHEN 9005 THEN 'LAB_VIEW' WHEN 9006 THEN 'HR_SPECIALIST' END
CROSS JOIN user_accounts o WHERE o.account_type='SYSTEM_OWNER';

INSERT INTO document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
SELECT coalesce(employee_id,9000),'emp02/'||id,lpad(to_hex(id),64,'0'),'application/pdf',32,'INTERNAL',id,CURRENT_TIMESTAMP
FROM user_accounts;
COMMIT;
