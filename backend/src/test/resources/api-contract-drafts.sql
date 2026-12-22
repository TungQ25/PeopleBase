-- Synthetic writer roles. Do not update the default grants.
INSERT INTO roles(id, code, name, default_scope)
VALUES (205, 'DRAFT_WRITE', 'Draft author', 'ORGANIZATION'),
       (206, 'DRAFT_PERSONAL', 'Wrong scope', 'SELF'),
       (207, 'DRAFT_LEGACY', 'Legacy update', 'ORGANIZATION');
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE (r.id IN (205,206) AND p.code IN ('contract.create','contract.update_draft'))
   OR (r.id=207 AND p.code='contract.update');
INSERT INTO account_roles(account_id, role_id, valid_from, valid_to, granted_by_id, reason)
SELECT member_id, role_id, now()+starts*interval '1 day', now()+ends*interval '1 day', a.id, 'Draft fixture'
FROM (VALUES (106,205,-1,1), (102,206,-1,1), (102,207,-1,1), (103,205,-1,1),
             (112,201,-1,1), (112,205,-2,-1), (112,102,-1,1))
     AS grants(member_id,role_id,starts,ends)
CROSS JOIN user_accounts a WHERE a.username='apiowner';

UPDATE employees SET status='PENDING_ONBOARDING',actual_join_date=NULL WHERE id IN (113,115);
UPDATE employees SET onboarding_closed_at=now() WHERE id=113;
UPDATE employees SET status='RESIGNED',termination_date=CURRENT_DATE-1 WHERE id=114;
UPDATE employees SET status='TEMPORARILY_INACTIVE' WHERE id=116;
INSERT INTO workflow_requests(id,request_code,request_type,requester_id,target_employee_id,reason)
VALUES (501,'DRAFT-LWD','RESIGNATION',107,107,'API fixture');
INSERT INTO resignation_requests(request_id,target_employee_id,proposed_last_working_date,approved_last_working_date)
VALUES (501,107,CURRENT_DATE+5,CURRENT_DATE+5);
UPDATE workflow_requests SET status='APPROVED',submitted_at=now(),routing_snapshot='{}',decided_at=now(),
    effective_date=CURRENT_DATE+6 WHERE id=501;
