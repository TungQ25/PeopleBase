-- Isolated overlay immediately after life01-fixture.sql and life02-fixture.sql.
-- Use a different fresh lab for LIFE-02 regression, which reserves some of these subjects.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
    IF current_database()<>'life01' OR current_user<>'lifelab' OR inet_server_port() IS DISTINCT FROM 55451
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
       OR NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='57' AND success AND checksum=836534639)
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='lifefixture' AND account_type='SYSTEM_OWNER')
       OR NOT EXISTS (SELECT FROM roles WHERE code='LAB_WF_HEAD')
       OR (SELECT count(*) FROM employees WHERE company_email LIKE 'actor%@example.test')<>12
       OR (SELECT count(*) FROM employees)<>22 OR (SELECT count(*) FROM workflow_requests)<>4
       OR (SELECT count(*) FROM workflow_requests WHERE id IN (59003,59004,59006,59008)
           AND request_code='PC-LAB-'||target_employee_id AND request_type='PERSONNEL_CHANGE')<>4
       OR EXISTS (SELECT FROM workflow_applications)
    THEN RAISE EXCEPTION 'Expected fresh isolated LIFE-03 lab'; END IF;
END $$;

INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
    cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT 9000+i,'ACTOR-'||i,'change'||i||'@example.test','Synthetic','Change'||i,
    date '1990-01-01','OTHER','test'||i||'@example.test','123','Lab',decode(repeat('ab',29),'hex'),
    lpad(i::text,64,'0'),employee_type_id,hire_date,actual_join_date,status
FROM employees CROSS JOIN generate_series(201,240) i WHERE id=9003;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
SELECT id,801,801,801,CASE WHEN id=9210 THEN current_date ELSE hire_date END,
       CASE WHEN id IN (9204,9206) THEN 'TEAM_MANAGER' ELSE 'EMPLOYEE' END,'Synthetic change',
       CASE WHEN id=9210 THEN 'EMPLOYEE_CREATION' ELSE 'LIFE03' END
FROM employees WHERE id BETWEEN 9201 AND 9240;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',hire_date,'lifefixture' FROM employees WHERE id BETWEEN 9201 AND 9240;

INSERT INTO departments(id,code,name,active) VALUES (805,'LAB03','Fixture destination',true);
INSERT INTO teams(id,code,name,department_id,active) VALUES
    (815,'REMOTE','Remote',805,true),(806,'RACE','Race',801,true),(807,'PLAN','Planned',801,true);

-- Model an actual prior appointment and its grant, with the same boundary as EMP-03.
UPDATE employee_assignments SET effective_from=date '2021-01-01', provenance='MANAGER_APPOINTMENT'
    WHERE employee_id IN (9001,9002,9004);
UPDATE account_roles SET valid_from=date '2021-01-01'::timestamptz
    WHERE hr_appointment_id=(SELECT id FROM manager_assignments WHERE manager_id=9004);

-- Existing synthetic roles only. Neither the default matrix nor the permission catalog changes.
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE r.code IN ('LAB_WF_HEAD','LAB_WF_MINOR','LAB_WF_DEPT') AND p.code='lifecycle.apply';
COMMIT;
