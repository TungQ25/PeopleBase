INSERT INTO roles(id,code,name,default_scope)
VALUES (213,'END_CONTRACT','Terminate effective contract','ORGANIZATION');
INSERT INTO role_permissions(role_id,permission_id) SELECT 213,id FROM permissions WHERE code='contract.terminate';
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT member_id,213,now()-interval '1 day',now()+interval '1 day',a.id,'Termination fixture'
FROM (VALUES (105),(106)) AS grants(member_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';

-- Stored ACTIVE alone proves neither actual commencement nor a current term.
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
VALUES (701,'STALE-ACTIVE',112,'FIXED_TERM',current_date-7,current_date-1,current_date-8,106),
       (702,'EARLY-ACTIVE',112,'FIXED_TERM',current_date+1,current_date+3,current_date,106);
UPDATE contracts SET finalized_at=now(), finalized_by_id=106, status='ACTIVE' WHERE id IN (701,702);
