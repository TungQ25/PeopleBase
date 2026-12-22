\set ON_ERROR_STOP on
-- Use a disposable PostgreSQL database migrated through V5.
SET TIME ZONE 'UTC';

CREATE FUNCTION pg_temp.expect_failure(statement TEXT, expected_state TEXT, expected_constraint TEXT DEFAULT NULL)
RETURNS VOID LANGUAGE plpgsql AS $$
DECLARE
    failed_constraint TEXT;
BEGIN
    BEGIN
        EXECUTE statement;
    EXCEPTION WHEN OTHERS THEN
        GET STACKED DIAGNOSTICS failed_constraint = CONSTRAINT_NAME;
        IF SQLSTATE <> expected_state OR (expected_constraint IS NOT NULL AND failed_constraint IS DISTINCT FROM expected_constraint) THEN
            RAISE EXCEPTION 'Expected % (%), got % (%) for %', expected_state, expected_constraint,
                SQLSTATE, failed_constraint, statement;
        END IF;
        RETURN;
    END;
    RAISE EXCEPTION 'Expected % for %', expected_state, statement;
END $$;

BEGIN;
INSERT INTO departments(id, code, name) VALUES
    (501, 'LC05-A', 'Lifecycle fixture A'), (502, 'LC05-B', 'Lifecycle fixture B');
INSERT INTO teams(id, department_id, code, name) VALUES
    (501, 501, 'LC05-A', 'Lifecycle source team'),
    (502, 502, 'LC05-B', 'Lifecycle destination team'),
    (503, 501, 'LC05-C', 'Another team in source department');
INSERT INTO positions(id, code, name) VALUES
    (501, 'LC05', 'Lifecycle fixture position'), (502, 'LC05-OTHER', 'Unrelated position fixture');

INSERT INTO employees(id, employee_code, company_email, first_name, last_name, date_of_birth, gender, personal_email,
    phone, address, cccd_ciphertext, cccd_fingerprint, employee_type_id, hire_date, actual_join_date, status)
SELECT employee_id, 'LC05-' || employee_id, 'lc05-' || employee_id || '@example.test',
    'Lifecycle', 'Fixture ' || employee_id, DATE '1990-01-01', 'OTHER', 'lc05-' || employee_id || '@example.test',
    '000000', 'Fixture address', decode(repeat('22', 32), 'hex'), lpad(employee_id::text, 64, '0'),
    (SELECT id FROM employee_types WHERE code = 'REGULAR'), DATE '2024-01-01', DATE '2024-01-01', 'ACTIVE'
FROM generate_series(501, 503) AS fixture(employee_id);
INSERT INTO user_accounts(id, username, account_type, status, password_hash, activated_at, password_changed_at)
VALUES (591, 'lifecycle-owner@example.test', 'SYSTEM_OWNER', 'ACTIVE', 'SQL test fixture only', '2024-01-01', '2024-01-01');

INSERT INTO employee_assignments(id, employee_id, department_id, team_id, position_id, management_level, effective_from, reason, provenance)
VALUES (501, 501, 501, 501, 501, 'TEAM_MANAGER', '2024-01-01', 'Source fixture', 'TEST'),
       (502, 502, 501, 501, 501, 'EMPLOYEE', '2024-01-01', 'Other employee fixture', 'TEST'),
       (503, 503, 501, 503, 501, 'TEAM_MANAGER', '2024-01-01', 'Other manager fixture', 'TEST');
INSERT INTO manager_assignments(id, manager_id, team_id, effective_from, management_level)
VALUES (501, 501, 501, '2024-01-01', 'TEAM_MANAGER'), (503, 503, 503, '2024-01-01', 'TEAM_MANAGER');
INSERT INTO employee_status_periods(id, employee_id, status, effective_from, actor_username)
VALUES (501, 501, 'ACTIVE', '2024-01-01', 'lifecycle-owner@example.test');

INSERT INTO workflow_requests(id, request_code, request_type, requester_id, target_employee_id, reason)
VALUES (501, 'LC05-COMBINED', 'PERSONNEL_CHANGE', 591, 501, 'Department transfer and promotion'),
       (502, 'LC05-INACTIVE', 'TEMPORARY_INACTIVE', 591, 501, 'Temporary Inactive fixture'),
       (503, 'LC05-RESIGNATION', 'RESIGNATION', 591, 501, 'Resignation fixture'),
       (504, 'LC05-LEAVE', 'LEAVE', 591, 502, 'Type owned by later module'),
       (505, 'LC05-PROMOTION', 'PERSONNEL_CHANGE', 591, 502, 'A manager can be promoted without an appointment'),
       (506, 'LC05-INACTIVE-DRAFT', 'TEMPORARY_INACTIVE', 591, 502, 'Date validation fixture'),
       (507, 'LC05-RESIGNATION-DRAFT', 'RESIGNATION', 591, 501, 'Duplicate processing fixture');
-- The wrong-type test below needs a real Leave payload when replayed on V8+.
DO $$
BEGIN
    IF to_regclass('public.leave_requests') IS NOT NULL THEN
        INSERT INTO leave_requests(request_id,employee_id,leave_type_code) VALUES (504,502,'UNPAID_LEAVE');
    END IF;
END;
$$;
INSERT INTO personnel_change_actions(
    id, request_id, target_employee_id, sequence_no, action_type, new_department_id, new_team_id, new_management_level,
    old_manager_assignment_id, old_manager_team_id, manager_department_id
) VALUES
    (501, 501, 501, 1, 'DEPARTMENT_TRANSFER', 502, 502, NULL, NULL, NULL, NULL),
    (502, 501, 501, 2, 'PROMOTION', NULL, NULL, 'DEPARTMENT_MANAGER', NULL, NULL, NULL),
    (503, 501, 501, 3, 'MANAGER_ASSIGNMENT', NULL, NULL, NULL, 501, 501, 502),
    (505, 505, 502, 1, 'PROMOTION', NULL, NULL, 'TEAM_MANAGER', NULL, NULL, NULL);
INSERT INTO personnel_change_requests(request_id, target_employee_id, from_assignment_id, old_department_id, old_team_id,
    old_position_id, old_management_level, proposed_effective_date, primary_action_id)
VALUES (501, 501, 501, 501, 501, 501, 'TEAM_MANAGER', '2025-03-01', 501),
       (505, 502, 502, 501, 501, 501, 'EMPLOYEE', '2025-03-01', 505);
INSERT INTO temporary_inactive_requests(request_id, target_employee_id, start_date, end_date)
VALUES (502, 501, '2025-04-01', '2025-04-30'), (506, 502, '2025-05-01', '2025-05-15');
INSERT INTO resignation_requests(request_id, target_employee_id, proposed_last_working_date, approved_last_working_date)
VALUES (503, 501, '2025-05-30', '2025-05-31'), (507, 501, '2025-06-01', NULL);

UPDATE workflow_requests SET status = 'APPROVED', submitted_at = '2025-01-01 09:00+00',
    routing_snapshot = '{}', decided_at = '2025-01-02 09:00+00', effective_date = fixture.effective_date
FROM (VALUES (501, DATE '2025-03-01'), (502, DATE '2025-04-01'), (503, DATE '2025-06-01')) AS fixture(id, effective_date)
WHERE workflow_requests.id = fixture.id;
UPDATE workflow_requests SET status = 'APPLIED', application_key = 'lc05-combined' WHERE id = 501;
INSERT INTO workflow_applications(request_id, request_type, target_employee_id, business_date, application_key,
    applied_at, actor_id, before_data, after_data)
VALUES (501, 'PERSONNEL_CHANGE', 501, '2025-03-01', 'lc05-combined', '2025-03-01 09:00+00', 591, '{}', '{}');

-- The writer closes the old manager interval first so its temporal FK remains valid.
UPDATE manager_assignments SET effective_to = '2025-03-01' WHERE id = 501;
UPDATE employee_assignments SET effective_to = '2025-03-01' WHERE id = 501;
INSERT INTO employee_assignments(id, employee_id, department_id, team_id, position_id, management_level, effective_from,
    source_request_id, personnel_action_id, reason, provenance)
VALUES (511, 501, 502, 502, 501, 'DEPARTMENT_MANAGER', '2025-03-01', 501, 501, 'Applied combined fixture', 'TEST');
INSERT INTO manager_assignments(id, manager_id, department_id, management_level, effective_from, source_request_id, personnel_action_id)
VALUES (511, 501, 502, 'DEPARTMENT_MANAGER', '2025-03-01', 501, 503);
UPDATE employee_status_periods SET effective_to = '2025-04-01' WHERE id = 501;
INSERT INTO employee_status_periods(id, employee_id, status, effective_from, effective_to, source_request_id, actor_username)
VALUES (502, 501, 'TEMPORARILY_INACTIVE', '2025-04-01', '2025-05-01', 502, 'lifecycle-owner@example.test');
COMMIT;

BEGIN;
-- These separate transactions exercise closing a period that was already committed.
UPDATE temporary_inactive_requests SET actual_end_date = '2025-04-10', end_reason = 'Early return',
    ended_by_id = 591, ended_at = '2025-04-10 10:00+00' WHERE request_id = 502;
UPDATE employee_status_periods SET effective_to = '2025-04-11' WHERE id = 502;
INSERT INTO employee_status_periods(id, employee_id, status, effective_from, source_request_id, actor_username)
VALUES (503, 501, 'ACTIVE', '2025-04-11', 502, 'lifecycle-owner@example.test');
UPDATE workflow_requests SET status = 'COMPLETED' WHERE id = 502;
UPDATE employee_status_periods SET effective_to = '2025-06-01' WHERE id = 503;
INSERT INTO employee_status_periods(id, employee_id, status, effective_from, source_request_id, actor_username)
VALUES (504, 501, 'RESIGNED', '2025-06-01', 503, 'lifecycle-owner@example.test');
UPDATE manager_assignments SET effective_to = '2025-06-01' WHERE id = 511;
UPDATE employee_assignments SET effective_to = '2025-06-01' WHERE id = 511;
COMMIT;

BEGIN;
SET CONSTRAINTS ALL IMMEDIATE;

SELECT pg_temp.expect_failure(
    $$INSERT INTO workflow_requests(id, request_code, request_type, requester_id, target_employee_id)
        VALUES (599, 'LC05-MISSING', 'PERSONNEL_CHANGE', 591, 501)$$,
    '23503', 'fk_workflow_personnel_payload');
SELECT pg_temp.expect_failure(
    $$INSERT INTO temporary_inactive_requests(request_id, target_employee_id, start_date, end_date)
        VALUES (504, 502, '2025-04-01', '2025-04-02')$$, '23503', 'fk_temporary_inactive_workflow');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET target_employee_id=503 WHERE request_id=506$$,
    '23503', 'fk_temporary_inactive_workflow');
SELECT pg_temp.expect_failure(
    $$UPDATE personnel_change_requests SET primary_action_id=501 WHERE request_id=505$$,
    '23503', 'fk_personnel_change_primary_action');
SELECT pg_temp.expect_failure(
    $$UPDATE personnel_change_requests SET from_assignment_id=501 WHERE request_id=505$$,
    '23503', 'fk_personnel_change_before');
SELECT pg_temp.expect_failure(
    $$UPDATE personnel_change_actions SET target_employee_id=501 WHERE id=505$$, '23503');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, new_management_level)
        VALUES (505, 502, 2, 'PROMOTION', 'TEAM_MANAGER')$$, '23505', 'uk_personnel_action_level');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, new_department_id, new_team_id)
        VALUES (505, 502, 2, 'TEAM_TRANSFER', 501, 502)$$, '23503', 'fk_personnel_action_destination');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, new_department_id, new_team_id)
        VALUES (505, 502, 2, 'TEAM_TRANSFER', 502, 502)$$, '23514');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, new_department_id, new_team_id)
        VALUES (505, 502, 1, 'TEAM_TRANSFER', 501, 503)$$, '23505', 'uk_personnel_action_sequence');
SELECT pg_temp.expect_failure(
    $$UPDATE personnel_change_actions SET new_management_level='DEPARTMENT_MANAGER' WHERE id=505$$, '23514');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, old_manager_assignment_id, old_manager_team_id)
        VALUES (505, 502, 2, 'MANAGER_ASSIGNMENT', 503, 503)$$, '23503', 'fk_personnel_action_old_manager_team');
SELECT pg_temp.expect_failure(
    $$INSERT INTO personnel_change_actions(request_id, target_employee_id, sequence_no, action_type, manager_department_id)
        VALUES (505, 502, 2, 'MANAGER_ASSIGNMENT', 501)$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE employee_assignments SET source_request_id=501 WHERE id=502$$, '23514', 'ck_employee_action_source');
SELECT pg_temp.expect_failure(
    $$UPDATE employee_assignments SET source_request_id=505, personnel_action_id=501 WHERE id=502$$,
    '23503', 'fk_employee_assignment_personnel_action');
SELECT pg_temp.expect_failure(
    $$UPDATE manager_assignments SET source_request_id=505, personnel_action_id=505 WHERE id=503$$, '23503');
SELECT pg_temp.expect_failure(
    $$UPDATE employee_assignments SET position_id=502 WHERE id=501$$, '23503', 'fk_personnel_change_before');
SELECT pg_temp.expect_failure(
    $$UPDATE personnel_change_actions SET new_team_id=503, new_department_id=501 WHERE id=501$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET target_employee_id=503 WHERE id=505$$, '23503', 'fk_personnel_change_workflow');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET reason='Rewrite after apply' WHERE id=501$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET status='DRAFT', decided_at=NULL, submitted_at=NULL, routing_snapshot=NULL WHERE id=501$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE employee_assignments SET source_request_id=NULL, personnel_action_id=NULL WHERE id=511$$, '23514');
SELECT pg_temp.expect_failure(
    $$DELETE FROM manager_assignments WHERE id=511$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE employee_assignments SET effective_to='2025-07-01' WHERE id=511$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET end_date='2025-04-30' WHERE request_id=506$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET actual_end_date='2025-05-16', end_reason='Invalid',
        ended_by_id=591, ended_at='2025-05-16 10:00+00' WHERE request_id=506$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET actual_end_date='2025-05-10' WHERE request_id=506$$,
    '23514', 'ck_temporary_inactive_end_evidence');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET actual_end_date='2025-04-12' WHERE request_id=502$$,
    '23503', 'fk_status_return_source');
SELECT pg_temp.expect_failure(
    $$UPDATE temporary_inactive_requests SET end_reason='Rewritten reason' WHERE request_id=502$$, '23514');
SELECT pg_temp.expect_failure(
    $$INSERT INTO employee_status_periods(employee_id, status, effective_from, source_request_id, actor_username)
        VALUES (502, 'TEMPORARILY_INACTIVE', '2025-04-01', 504, 'lifecycle-owner@example.test')$$,
    '23503', 'fk_status_inactive_source');
SELECT pg_temp.expect_failure(
    $$INSERT INTO employee_status_periods(employee_id, status, effective_from, source_request_id, actor_username)
        VALUES (502, 'ACTIVE', '2025-05-17', 506, 'lifecycle-owner@example.test')$$,
    '23503', 'fk_status_return_source');
SELECT pg_temp.expect_failure(
    $$INSERT INTO employee_status_periods(employee_id, status, effective_from, source_request_id, actor_username)
        VALUES (501, 'RESIGNED', '2025-05-31', 503, 'lifecycle-owner@example.test')$$, '23P01');
SELECT pg_temp.expect_failure(
    $$INSERT INTO employee_status_periods(employee_id, status, effective_from, source_request_id, actor_username)
        VALUES (502, 'RESIGNED', '2025-05-31', 503, 'lifecycle-owner@example.test')$$,
    '23503', 'fk_status_resignation_source');
SELECT pg_temp.expect_failure(
    $$INSERT INTO employee_status_periods(employee_id, status, effective_from, effective_to, source_request_id, actor_username)
        VALUES (501, 'RESIGNED', '2023-05-31', '2023-06-01', 503, 'lifecycle-owner@example.test')$$,
    '23503', 'fk_status_resignation_source');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET effective_date=effective_date+1 WHERE id=503$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET status='COMPLETED' WHERE id=503$$, '23514');
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_requests SET status='APPROVED', submitted_at='2025-01-03 09:00+00', routing_snapshot='{}',
        decided_at='2025-01-03 10:00+00', effective_date='2025-06-02' WHERE id=507$$,
    '23505', 'uk_resignation_processing');
SELECT pg_temp.expect_failure(
    $$UPDATE resignation_requests SET reconciliation_completed_at='2025-06-04 10:00+00' WHERE request_id=503$$,
    '23514', 'ck_resignation_reconciliation');
ROLLBACK;

BEGIN;
UPDATE resignation_requests SET contract_basis_confirmed_by_id = 591, reconciliation_completed_at = '2025-06-04 10:00+00'
WHERE request_id = 503;
UPDATE workflow_requests SET status = 'COMPLETED' WHERE id = 503;
COMMIT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM employee_assignments a JOIN personnel_change_requests p ON p.from_assignment_id = a.id
        JOIN employee_assignments output ON output.source_request_id = p.request_id
        WHERE p.request_id = 501 AND a.department_id = 501 AND a.management_level = 'TEAM_MANAGER'
            AND a.effective_to = output.effective_from AND output.department_id = 502
            AND output.position_id = a.position_id AND output.management_level = 'DEPARTMENT_MANAGER'
            AND output.effective_to = DATE '2025-06-01'
    ) OR NOT EXISTS (
        SELECT FROM employee_status_periods inactive JOIN employee_status_periods returned
            ON returned.effective_from = inactive.effective_to AND returned.employee_id = inactive.employee_id
        JOIN employee_status_periods resigned ON resigned.effective_from = returned.effective_to
            AND resigned.employee_id = returned.employee_id
        JOIN resignation_requests resignation ON resignation.request_id = resigned.source_request_id
        JOIN workflow_requests w ON w.id = resignation.request_id
        WHERE inactive.id = 502 AND returned.id = 503 AND resigned.id = 504
            AND resignation.approved_last_working_date + 1 = resigned.effective_from AND w.status = 'COMPLETED'
    ) THEN
        RAISE EXCEPTION 'Committed Lifecycle facts or their history are missing';
    END IF;
END $$;
\echo 'PASS: Lifecycle payload and action integrity, attributed history, early return, Last Working Date and reconciliation'
