\set ON_ERROR_STOP on
-- Pass -v checkpoint=1, 2, 3 or 11. Run on a disposable Flyway database.
SELECT :'checkpoint'::INTEGER >= 2 AS employee_exists, :'checkpoint'::INTEGER >= 3 AS auth_exists \gset

DO $$
BEGIN
    IF current_database() !~ '^peoplebase_refactor13_' OR inet_server_port() <> 55439 THEN
        RAISE EXCEPTION 'Use the disposable Refactor 13 PostgreSQL cluster on port 55439';
    END IF;
END;
$$;

CREATE FUNCTION pg_temp.expect_foundation_error(command TEXT, expected_state TEXT, expected_constraint TEXT)
RETURNS VOID LANGUAGE plpgsql AS $$
DECLARE
    failed_constraint TEXT;
BEGIN
    BEGIN
        EXECUTE command;
    EXCEPTION WHEN OTHERS THEN
        GET STACKED DIAGNOSTICS failed_constraint=CONSTRAINT_NAME;
        IF SQLSTATE=expected_state AND (expected_constraint IS NULL OR failed_constraint=expected_constraint) THEN
            RETURN;
        END IF;
        RAISE EXCEPTION 'Expected % (%) but got % (%) for %',
            expected_state, expected_constraint, SQLSTATE, failed_constraint, command;
    END;
    RAISE EXCEPTION 'Expected % for %', expected_state, command;
END;
$$;

BEGIN;
INSERT INTO departments(id,code,name,is_hr_department)
VALUES (13001,'R13-HR','R13 Human Resources',TRUE),(13002,'R13-ENG','R13 Engineering',FALSE);
INSERT INTO positions(id,code,name) VALUES (13001,'R13-LEAD','R13 Lead');
INSERT INTO teams(id,department_id,code,name)
VALUES (13001,13001,'R13-A','R13 A'),(13002,13002,'R13-B','R13 B');
SELECT pg_temp.expect_foundation_error(
    $$INSERT INTO departments(code,name,is_hr_department) VALUES ('R13-HR-2','R13 Second HR',TRUE)$$,
    '23505','uk_departments_hr');

\if :employee_exists
    INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,
        phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
    SELECT n,'R13-'||n,'r13-'||n||'@example.test','Test','R13','1990-01-01','OTHER','fixture@example.test',
        '000','Fixture address',decode(repeat('00',29),'hex'),lpad(n::TEXT,64,'0'),t.id,'2025-01-01','2025-01-01','ACTIVE'
        FROM employee_types t CROSS JOIN (VALUES (13001),(13002)) AS fixture(n) WHERE t.code='REGULAR';
    INSERT INTO employee_status_periods(employee_id,status,effective_from,effective_to,actor_username)
    VALUES (13001,'ACTIVE','2025-01-01','2025-03-01','r13-owner');
    INSERT INTO employee_history(id,employee_id,action,actor_username)
    VALUES (13001,13001,'JOIN_CONFIRMED','r13-owner');
    SELECT pg_temp.expect_foundation_error(
        $$UPDATE employee_history SET reason='rewrite' WHERE id=13001$$,'23514',NULL);
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
          VALUES (13001,'ACTIVE','2025-02-01','r13-owner')$$,'23P01','ex_emp_status_dates');
\endif

INSERT INTO employee_assignments(id,employee_id,department_id,team_id,position_id,
    effective_from,effective_to,management_level,provenance,reason)
VALUES (13001,13001,13001,13001,13001,'2025-01-01','2025-03-01','TEAM_MANAGER','FIXTURE','First assignment'),
       (13002,13001,13001,13001,13001,'2025-03-01','2025-05-01','TEAM_MANAGER','FIXTURE','Adjacent revision');
INSERT INTO manager_assignments(id,manager_id,team_id,effective_from,effective_to,management_level)
VALUES (13001,13001,13001,'2025-02-01','2025-05-01','TEAM_MANAGER');
SELECT pg_temp.expect_foundation_error(
    $$UPDATE manager_assignments SET effective_to='2025-05-02' WHERE id=13001$$,
    '23503','fk_manager_team_membership');
SELECT pg_temp.expect_foundation_error(
    $$UPDATE employee_assignments SET department_id=13002 WHERE id=13001$$,
    '23503','fk_employee_assignments_team_department');
SELECT pg_temp.expect_foundation_error(
    $$UPDATE employee_assignments SET effective_to='2025-02-25' WHERE id=13001$$,
    '23503','fk_manager_team_membership');

\if :auth_exists
    INSERT INTO user_accounts(id,username,account_type,status,employee_id,password_hash,activated_at,password_changed_at)
    VALUES (13001,'r13-owner','SYSTEM_OWNER','ACTIVE',NULL,'fixture-hash','2025-01-01','2025-01-01'),
           (13002,'r13-member','MEMBER','PENDING_ACTIVATION',13001,NULL,NULL,NULL);
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO user_accounts(username,account_type,employee_id,status)
          VALUES ('r13-duplicate','MEMBER',13001,'PENDING_ACTIVATION')$$,
        '23505','user_accounts_employee_id_key');
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO user_accounts(username,account_type,employee_id,status)
          VALUES ('r13-missing','MEMBER',13999,'PENDING_ACTIVATION')$$,
        '23503','user_accounts_employee_id_fkey');
    INSERT INTO roles(id,code,name,default_scope) VALUES (13001,'R13_AUDITOR','R13 Auditor','ORGANIZATION');
    INSERT INTO role_permissions(role_id,permission_id)
    SELECT 13001,id FROM permissions WHERE code='workflow.approve';
    INSERT INTO account_roles(id,account_id,role_id,valid_from,granted_by_id,reason)
    VALUES (13001,13002,13001,'2025-01-01',13001,'Synthetic grant');
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
          VALUES (13002,13001,'2025-02-01',13002,'Self grant')$$,
        '23514','ck_account_roles_self');
    INSERT INTO audit_logs(id,actor_id,actor_username,action,entity_type,occurred_at)
    VALUES (13001,13001,'r13-owner','TEST_GRANT','account_roles','2025-01-01');
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO audit_logs(actor_id,actor_username,action,entity_type,occurred_at)
          VALUES (13999,'missing','INVALID','account_roles','2025-01-01')$$,
        '23503','audit_logs_actor_id_fkey');
    SELECT pg_temp.expect_foundation_error(
        $$UPDATE audit_logs SET action='REWRITE' WHERE id=13001$$,'23514',NULL);
    INSERT INTO document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
    VALUES (13001,'fixture/r13',repeat('0',64),'text/plain',0,'TEST',13001,'2025-01-01');
    SELECT pg_temp.expect_foundation_error(
        $$INSERT INTO organization_settings(singleton_key,revision,business_timezone,effective_from,approved_by_id,approved_at)
          VALUES (1,1,'UTC','2025-01-01',13999,'2025-01-01')$$,
        '23503','fk_organization_settings_approved_by_id');
\else
    INSERT INTO document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
    VALUES (13001,'fixture/r13',repeat('0',64),'text/plain',0,'TEST',13001,'2025-01-01');
\endif
SELECT pg_temp.expect_foundation_error(
    $$DELETE FROM document_assets WHERE id=13001$$,'23514',NULL);
COMMIT;

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM manager_assignments WHERE id=13001
        AND effective_period='[2025-02-01,2025-05-01)'::DATERANGE) THEN
        RAISE EXCEPTION 'Committed manager coverage did not survive invalid edits';
    END IF;
END;
$$;
\if :auth_exists
    DO $$
    BEGIN
        IF NOT EXISTS (
            SELECT FROM account_roles ar JOIN user_accounts u ON u.id=ar.account_id
            JOIN employee_assignments ea ON ea.employee_id=u.employee_id AND ea.management_level='TEAM_MANAGER'
            JOIN role_permissions rp ON rp.role_id=ar.role_id JOIN permissions p ON p.id=rp.permission_id
            JOIN audit_logs a ON a.actor_id=ar.granted_by_id AND a.id=13001
            JOIN document_assets d ON d.uploaded_by_id=a.actor_id AND d.id=13001
            WHERE ar.id=13001 AND p.code='workflow.approve'
        ) THEN
            RAISE EXCEPTION 'Committed grant, assignment, permission, actor and asset lineage missing';
        END IF;
    END;
    $$;
\endif
\echo PASS 13 Organization, Employee and Authentication checkpoint :checkpoint
