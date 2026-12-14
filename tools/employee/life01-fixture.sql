-- Only for a new isolated database. Run once, after synthetic bootstrap.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
    IF current_database() <> 'life01' OR current_user <> 'lifelab' OR inet_server_port() IS DISTINCT FROM 55451
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1' OR EXISTS (SELECT FROM employees)
       OR NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='37.2' AND success AND checksum=-164264480)
       OR EXISTS (SELECT FROM organization_settings) OR (SELECT count(*) FROM user_accounts) <> 1
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='lifefixture' AND account_type='SYSTEM_OWNER')
    THEN RAISE EXCEPTION 'Expected empty LIFE-01 fixture'; END IF;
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
    'Synthetic assignment','LIFE01' FROM employees;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',DATE '2020-01-01','lifefixture' FROM employees WHERE status='ACTIVE';
INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from,effective_to)
VALUES(9008,802,'TEAM_MANAGER',DATE '2021-01-01',CURRENT_DATE);

INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
SELECT company_email,e.id,'MEMBER','ACTIVE',u.password_hash,now(),now()
FROM employees e CROSS JOIN user_accounts u WHERE u.account_type='SYSTEM_OWNER';
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,now()-INTERVAL '1 day',o.id,'Synthetic existing grant'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE a.employee_id=9005 AND r.code='HR_SPECIALIST' AND o.account_type='SYSTEM_OWNER';
UPDATE departments SET is_hr_department=true WHERE id=802;
INSERT INTO manager_assignments(manager_id,department_id,management_level,effective_from)
VALUES (9002,801,'DEPARTMENT_MANAGER',DATE '2021-01-01'),(9004,802,'DEPARTMENT_MANAGER',DATE '2021-01-01');
INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from)
VALUES (9001,801,'TEAM_MANAGER',DATE '2021-01-01');
INSERT INTO roles(code,name,default_scope,active) VALUES
 ('LAB_PC_TEAM','Synthetic team','TEAM',true),('LAB_PC_DEPT','Synthetic department','DEPARTMENT',true),
 ('LAB_PC_ORG','Synthetic organization','ORGANIZATION',true),('LAB_PC_SPLIT','Synthetic split','ORGANIZATION',true);
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
 WHERE (r.code IN ('LAB_PC_TEAM','LAB_PC_DEPT','LAB_PC_ORG') AND p.code IN ('employee.view','lifecycle.view'))
 OR (r.code='LAB_PC_SPLIT' AND p.code='employee.view');
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
 SELECT a.id,r.id,now()-interval '1 day',o.id,'Synthetic scope'
 FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
 WHERE o.account_type='SYSTEM_OWNER' AND (a.employee_id=9001 AND r.code IN ('LAB_PC_TEAM','LAB_PC_SPLIT')
 OR a.employee_id=9002 AND r.code='LAB_PC_DEPT' OR a.employee_id=9007 AND r.code='LAB_PC_ORG');

INSERT INTO workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
 SELECT 50000+e.id,'PC-LAB-'||e.id,'PERSONNEL_CHANGE',o.id,e.id,'Synthetic plan'
 FROM employees e CROSS JOIN user_accounts o WHERE e.id IN (9003,9004,9006,9008) AND o.account_type='SYSTEM_OWNER';
INSERT INTO personnel_change_requests(request_id,target_employee_id,from_assignment_id,old_department_id,old_team_id,
 old_position_id,old_management_level,proposed_effective_date,primary_action_id)
 SELECT w.id,a.employee_id,a.id,a.department_id,a.team_id,a.position_id,a.management_level,current_date+10,w.id
 FROM workflow_requests w JOIN employee_assignments a ON a.employee_id=w.target_employee_id WHERE w.id BETWEEN 59003 AND 59008;
INSERT INTO personnel_change_actions(id,request_id,target_employee_id,sequence_no,action_type,new_department_id,new_team_id)
 SELECT request_id,request_id,target_employee_id,1,'DEPARTMENT_TRANSFER',
 CASE old_department_id WHEN 801 THEN 802 ELSE 801 END,
 CASE old_department_id WHEN 801 THEN 804 ELSE 801 END FROM personnel_change_requests;
INSERT INTO personnel_change_actions(request_id,target_employee_id,sequence_no,action_type,new_management_level)
 VALUES(59003,9003,2,'PROMOTION','TEAM_MANAGER');
UPDATE workflow_requests SET status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),effective_date=current_date+10 WHERE id=59006;
INSERT INTO workflow_issues(request_id,code,blocking,reason,created_by_id)
 SELECT 59006,'SOURCE_CHANGED',true,'Synthetic review',id FROM user_accounts WHERE account_type='SYSTEM_OWNER';
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
VALUES (9010,802,804,801,CURRENT_DATE+5,'TEAM_MANAGER','Synthetic future','LIFE01');
-- Read fixture only, a decision with a different requester. No runtime approval command.
UPDATE workflow_requests SET requester_id=(SELECT id FROM user_accounts WHERE employee_id=9007)
 WHERE id=59008 AND status='DRAFT';
INSERT INTO approval_tasks(id,request_id,step_no,step_code,required_permission_id,assigned_to_id,routing_business_date,
  assigned_at,completed_at,status)
 SELECT 59008,59008,1,'SYNTHETIC_REVIEW',p.id,u.id,current_date,now(),now(),'REJECTED'
 FROM permissions p CROSS JOIN user_accounts u WHERE p.code='workflow.approve' AND u.account_type='SYSTEM_OWNER';
INSERT INTO approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,decision,
 decided_at,business_date,reason,idempotency_key,permission_id,authority_source,authority_scope,authorization_snapshot)
 SELECT t.id,w.id,w.requester_id,w.request_type,w.target_employee_id,t.assigned_to_id,'REJECT',t.completed_at,current_date,
 'Synthetic reason','life01-synthetic-59008',t.required_permission_id,'SYSTEM_OWNER','ORGANIZATION','{}'
 FROM approval_tasks t JOIN workflow_requests w ON w.id=t.request_id WHERE w.id=59008;
UPDATE workflow_requests SET status='REJECTED',submitted_at=now(),routing_snapshot='{}',decided_at=now() WHERE id=59008;
-- Synthetic permissions for testing the approved scopes. Never attach them to default roles.
INSERT INTO roles(code,name,default_scope,active) VALUES ('LAB_PC_REVIEW','Synthetic protected reader','ORGANIZATION',true);
INSERT INTO role_permissions(role_id,permission_id)
 SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
 WHERE (r.code IN ('LAB_PC_DEPT','LAB_PC_ORG','LAB_PC_REVIEW')
          AND p.code IN ('personnel_change.create','personnel_change.update_draft'))
    OR (r.code='LAB_PC_REVIEW' AND p.code IN ('employee.view','lifecycle.view','employee.view_protected'));
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
 SELECT a.id,r.id,now()-interval '1 day',o.id,'Synthetic independent protected read'
 FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
 WHERE o.account_type='SYSTEM_OWNER' AND a.employee_id=9005 AND r.code='LAB_PC_REVIEW';
-- CEO has no department or team. The position label alone does not confer that level.
INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT 9012,'ACTOR-12','actor12@example.test','Synthetic','Actor12',DATE '1990-01-01','OTHER',
    'contact12@example.test','123','Lab',decode(repeat('ab',29),'hex'),lpad('12',64,'0'),id,
    DATE '2020-01-01',DATE '2020-01-01','ACTIVE' FROM employee_types WHERE code='REGULAR';
INSERT INTO employee_assignments(employee_id,position_id,effective_from,management_level,reason,provenance)
VALUES(9012,801,DATE '2020-01-01','CEO','Synthetic CEO','LIFE01');
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
VALUES(9012,'ACTIVE',DATE '2020-01-01','lifefixture');
COMMIT;
