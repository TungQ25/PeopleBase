\set ON_ERROR_STOP on
-- Use a fresh disposable database migrated through V11.
DO $$
BEGIN
    IF current_database() !~ '^peoplebase_refactor13_' OR inet_server_port() <> 55439 THEN
        RAISE EXCEPTION 'Use the disposable Refactor 13 PostgreSQL cluster on port 55439';
    END IF;
END;
$$;

\ir lifecycle_refactor_05.sql

BEGIN;
INSERT INTO user_accounts(id,username,account_type,employee_id,status)
VALUES (592,'r13-approver@example.test','MEMBER',503,'PENDING_ACTIVATION');
INSERT INTO roles(id,code,name,default_scope) VALUES (591,'R13_LIFECYCLE_APPROVER','R13 Approver','ORGANIZATION');
INSERT INTO role_permissions(role_id,permission_id) SELECT 591,id FROM permissions WHERE code='workflow.approve';
INSERT INTO account_roles(id,account_id,role_id,valid_from,granted_by_id,reason)
VALUES (591,592,591,'2025-01-01',591,'Synthetic approval evidence');
INSERT INTO document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
VALUES (591,'fixture/lwd',repeat('0',64),'application/pdf',0,'TEST',591,'2025-01-01'),
       (592,'fixture/future-original',repeat('1',64),'application/pdf',0,'TEST',591,'2025-01-01'),
       (593,'fixture/future-revision',repeat('2',64),'application/pdf',0,'TEST',591,'2025-01-01');
INSERT INTO approval_tasks(id,request_id,step_no,step_code,required_permission_id,assigned_to_id,routing_business_date,
    assigned_at,status,completed_at)
SELECT 591,503,1,'R13-LWD',id,592,'2025-01-01','2025-01-01 09:00+00','APPROVED','2025-01-02 09:00+00'
FROM permissions WHERE code='workflow.approve';
INSERT INTO approval_decisions(id,task_id,request_id,requester_id,request_type,target_employee_id,actor_id,decision,
    decided_at,business_date,evidence_asset_id,idempotency_key,permission_id,authority_source,authority_scope,
    role_grant_id,role_id,authorization_snapshot)
SELECT 591,t.id,t.request_id,591,'RESIGNATION',501,592,'APPROVE',t.completed_at,'2025-01-02',591,
    'r13-workflow-contract',t.required_permission_id,'ROLE','ORGANIZATION',591,591,'{}'
FROM approval_tasks t WHERE t.id=591;

INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
VALUES (591,'R13-LWD',501,'FIXED_TERM','2024-01-01','2025-12-31','2023-12-31',591);
UPDATE contracts SET status='ACTIVE',finalized_by_id=591,finalized_at='2024-01-01' WHERE id=591;
UPDATE contracts SET status='TERMINATED',termination_date='2025-05-31',termination_reason='Resignation evidence',
    terminated_by_id=591,terminated_at='2025-05-31 09:00+00',termination_asset_id=591 WHERE id=591;
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,previous_contract_id,updated_by_id)
VALUES (592,'R13-FUTURE',501,'FIXED_TERM','2026-01-01','2026-12-31','2025-01-01',591,591);
UPDATE contracts SET status='PENDING_EFFECTIVE',finalized_by_id=591,finalized_at='2025-01-01' WHERE id=592;
INSERT INTO contract_documents(id,contract_id,asset_id,created_by_id) VALUES (591,592,592,591);
INSERT INTO contract_documents(id,contract_id,asset_id,supersedes_id,created_by_id) VALUES (592,592,593,591,591);
INSERT INTO workflow_issues(id,request_id,code,blocking,reason,created_by_id,contract_id,contract_employee_id)
VALUES (591,503,'FUTURE_CONTRACT',TRUE,'Review future contract after LWD',591,592,501);
SELECT pg_temp.expect_failure(
    $$UPDATE workflow_issues SET contract_employee_id=502 WHERE id=591$$,'23503');
SELECT pg_temp.expect_failure(
    $$UPDATE contract_documents SET supersedes_id=NULL WHERE id=592$$,'23514');
SELECT pg_temp.expect_failure(
    $$UPDATE contracts SET end_date='2025-05-31' WHERE id=591$$,'23514');
COMMIT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM workflow_requests w
        JOIN resignation_requests r ON r.request_id=w.id AND r.target_employee_id=w.target_employee_id
        JOIN approval_decisions d ON d.request_id=w.id AND d.target_employee_id=w.target_employee_id
        JOIN account_roles ar ON ar.id=d.role_grant_id AND ar.account_id=d.actor_id
        JOIN employee_status_periods s ON s.source_request_id=w.id AND s.employee_id=w.target_employee_id
        JOIN employee_assignments ea ON ea.employee_id=s.employee_id AND ea.id=511
        JOIN personnel_change_actions pa ON pa.id=ea.personnel_action_id AND pa.target_employee_id=ea.employee_id
        JOIN workflow_applications wa ON wa.request_id=pa.request_id AND wa.target_employee_id=pa.target_employee_id
        JOIN contracts original ON original.employee_id=w.target_employee_id AND original.termination_asset_id=d.evidence_asset_id
        JOIN contracts future ON future.previous_contract_id=original.id AND future.employee_id=original.employee_id
        JOIN workflow_issues i ON i.request_id=w.id AND i.contract_id=future.id
        JOIN contract_documents latest ON latest.contract_id=future.id AND latest.id=592
        JOIN contract_documents previous ON previous.id=latest.supersedes_id AND previous.contract_id=latest.contract_id
        JOIN audit_logs a ON a.entity_type='Contract' AND a.entity_id=latest.contract_id AND a.action='REPLACE_FILE'
            AND a.actor_id=latest.created_by_id AND (a.after_data->>'asset_id')::BIGINT=latest.asset_id
        WHERE w.id=503 AND d.decision='APPROVE' AND s.status='RESIGNED' AND s.effective_from=w.effective_date
            AND r.approved_last_working_date+1=s.effective_from
            AND ea.effective_to=s.effective_from AND original.termination_date=r.approved_last_working_date
            AND original.effective_period @> r.approved_last_working_date AND original.end_date='2025-12-31'
            AND future.start_date>r.approved_last_working_date AND future.status='PENDING_EFFECTIVE'
    ) THEN
        RAISE EXCEPTION 'Committed Workflow, Lifecycle, and Contract lineage is incomplete';
    END IF;
END;
$$;
\echo PASS 13 Workflow approval, Resignation LWD, personnel output and Contract document lineage
