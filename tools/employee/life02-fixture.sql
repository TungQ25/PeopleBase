-- Synthetic overlay after life01-fixture.sql and the LIFE-01 regression. Never use on a shared database.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
  IF current_database()<>'life01' OR current_user<>'lifelab' OR inet_server_port() IS DISTINCT FROM 55451
     OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
     OR NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='37.3' AND success AND checksum=836534639)
     OR NOT EXISTS (SELECT FROM user_accounts WHERE username='lifefixture' AND account_type='SYSTEM_OWNER')
     OR (SELECT count(*) FROM employees WHERE company_email LIKE 'actor%@example.test')<>12
     OR (SELECT count(*) FROM employees)<>12 OR EXISTS (SELECT FROM roles WHERE code LIKE 'LAB_WF_%')
  THEN RAISE EXCEPTION 'Expected isolated LIFE-02 synthetic lab'; END IF;
END $$;

INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
SELECT e.company_email,e.id,'MEMBER','ACTIVE',u.password_hash,now(),now()
FROM employees e CROSS JOIN user_accounts u WHERE e.id=9012 AND u.account_type='SYSTEM_OWNER';

-- The synthetic head already holds the HR appointment. Its eligibility grant is bound to that exact term.
INSERT INTO account_roles(account_id,role_id,hr_appointment_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,m.id,now()-interval '1 hour',o.id,'Synthetic HR appointment'
FROM user_accounts a JOIN manager_assignments m ON m.manager_id=a.employee_id
JOIN departments d ON d.id=m.department_id AND d.is_hr_department
CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE a.employee_id=9004 AND r.code='HR_MANAGER' AND o.account_type='SYSTEM_OWNER'
AND m.effective_period @> CURRENT_DATE;

INSERT INTO roles(code,name,default_scope,active) VALUES
 ('LAB_WF_WRITER','Synthetic workflow author','ORGANIZATION',true),
 ('LAB_WF_HEAD','Synthetic HR review','ORGANIZATION',true),
 ('LAB_WF_CEO','Synthetic CEO review','ORGANIZATION',true),
 ('LAB_WF_MINOR','Synthetic minor review','ORGANIZATION',true),
 ('LAB_WF_DEPT','Synthetic department authority','DEPARTMENT',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p WHERE r.code LIKE 'LAB_WF_%' AND (
  p.code IN ('lifecycle.view','employee.view','employee.view_protected')
  OR r.code IN ('LAB_WF_WRITER','LAB_WF_DEPT') AND p.code IN
    ('personnel_change.submit','personnel_change.cancel','personnel_change.create','personnel_change.update_draft')
  OR r.code IN ('LAB_WF_HEAD','LAB_WF_MINOR','LAB_WF_WRITER') AND p.code='personnel_change.decide_minor'
  OR r.code IN ('LAB_WF_HEAD','LAB_WF_MINOR') AND p.code='personnel_change.decide_major_hr'
  OR r.code='LAB_WF_CEO' AND p.code IN ('employee.update_protected','personnel_change.decide_major_ceo')
);
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,now()-interval '1 hour',o.id,'Synthetic workflow test'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE o.account_type='SYSTEM_OWNER' AND (
  a.employee_id IN (9004,9005,9007) AND r.code='LAB_WF_WRITER'
  OR a.employee_id=9002 AND r.code='LAB_WF_DEPT'
  OR a.employee_id=9004 AND r.code='LAB_WF_HEAD'
  OR a.employee_id=9005 AND r.code='LAB_WF_MINOR'
  OR a.employee_id=9012 AND r.code='LAB_WF_CEO'
);
-- Independent subjects for successful final decisions. One unapplied approval reserves each subject.
INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT 9000+i,'ACTOR-'||i,'subject'||i||'@example.test','Synthetic','Subject'||i,
    date '1990-01-01','OTHER','contact'||i||'@example.test','123','Lab',decode(repeat('ab',29),'hex'),
    lpad(i::text,64,'0'),employee_type_id,hire_date,actual_join_date,status
FROM employees CROSS JOIN generate_series(101,110) i WHERE id=9003;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
SELECT id,801,801,801,hire_date,'EMPLOYEE','Synthetic regression','LIFE02'
FROM employees WHERE id BETWEEN 9101 AND 9110;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',hire_date,'lifefixture' FROM employees WHERE id BETWEEN 9101 AND 9110;
COMMIT;
