-- Synthetic scoped grants. The HR Head and specialist assignments come from api-contract-finalize.
INSERT INTO roles(id,code,name,default_scope) VALUES
 (211,'RETURN_PENDING','Return pending to draft','ORGANIZATION'),
 (212,'CANCEL_CONTRACT','Cancel contract','ORGANIZATION');
INSERT INTO role_permissions(role_id,permission_id)
SELECT 211,id FROM permissions WHERE code='contract.return_to_draft'
UNION ALL SELECT 212,id FROM permissions WHERE code='contract.cancel';
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT member_id,role_id,now()-interval '1 day',now()+interval '1 day',a.id,'Isolated contract decision'
FROM (VALUES (105,211),(105,212),(106,211),(106,212)) AS grants(member_id,role_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
