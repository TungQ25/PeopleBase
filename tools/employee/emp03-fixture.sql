-- Only for a new isolated database. Run once, after synthetic bootstrap.
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
    IF current_database() <> 'emp03' OR current_user <> 'emp3lab' OR inet_server_port() IS DISTINCT FROM 55450
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1' OR EXISTS (SELECT FROM employees)
       OR EXISTS (SELECT FROM organization_settings) OR (SELECT count(*) FROM user_accounts) <> 1
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='officefixture' AND account_type='SYSTEM_OWNER')
    THEN RAISE EXCEPTION 'Expected empty EMP-03 fixture'; END IF;
END $$;

INSERT INTO organization_settings(singleton_key,revision,business_timezone,email_domain,email_naming_rule,
    employee_code_format,effective_from,created_by_id,approved_by_id,approved_at)
SELECT 1,1,'Asia/Ho_Chi_Minh','example.test','{"pattern":"FIRST_DOT_LAST"}',
    '{"prefix":"LAB-","minimumDigits":6}',DATE '2020-01-01',id,id,now() FROM user_accounts;
INSERT INTO departments(id,code,name,active) VALUES
    (801,'HR','Human resources',true),(802,'OPS','Operations',true),(803,'ARCHIVED','Archived',false);
INSERT INTO teams(id,code,name,department_id,active) VALUES
    (801,'NORTH','North',801,true),(802,'SOUTH','South',801,true),(803,'HIDDEN','Hidden',801,false),
    (804,'OPS','Ops team',802,true);
INSERT INTO positions(id,code,name,active) VALUES (801,'LAB','CEO',true),(802,'ARCHIVED','Archived',false);

-- Management levels pre-exist. No promotion, transfer, manager or CEO created by a generic profile command.
INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT 9000+i,'ACTOR-'||i,'actor'||i||'@example.test','Synthetic','Actor'||i,
    DATE '1990-01-01','OTHER','contact'||i||'@example.test','123','Lab',decode(repeat('ab',29),'hex'),
    lpad(i::text,64,'0'),(SELECT id FROM employee_types WHERE code='REGULAR'),
    DATE '2020-01-01',CASE WHEN i<>9 THEN DATE '2020-01-01' END,
    CASE WHEN i=9 THEN 'PENDING_ONBOARDING' ELSE 'ACTIVE' END FROM generate_series(1,11) i;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,effective_to,management_level,reason,provenance)
SELECT id,CASE WHEN id IN (9004,9006) THEN 802 ELSE 801 END,
    CASE WHEN id IN (9004,9006) THEN 804 WHEN id IN (9008,9010) THEN 802 WHEN id=9011 THEN 803 ELSE 801 END,
    801,DATE '2020-01-01',CASE WHEN id=9010 THEN CURRENT_DATE+5 END,
    CASE WHEN id IN (9002,9004,9006) THEN 'DEPARTMENT_MANAGER'
         WHEN id IN (9003,9005) THEN 'EMPLOYEE' ELSE 'TEAM_MANAGER' END,
    'Synthetic assignment','EMP03' FROM employees;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',DATE '2020-01-01','officefixture' FROM employees WHERE status='ACTIVE';
INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from,effective_to)
VALUES(9008,802,'TEAM_MANAGER',DATE '2021-01-01',CURRENT_DATE);

INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
SELECT company_email,e.id,'MEMBER','ACTIVE',u.password_hash,now(),now()
FROM employees e CROSS JOIN user_accounts u WHERE u.account_type='SYSTEM_OWNER';
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,now()-INTERVAL '1 day',o.id,'Synthetic existing grant'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE a.employee_id=9005 AND r.code='HR_SPECIALIST' AND o.account_type='SYSTEM_OWNER';
COMMIT;
