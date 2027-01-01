-- Synthetic grants on top of api-contracts.sql and api-contract-drafts.sql.
INSERT INTO roles(id, code, name, default_scope)
VALUES (208, 'RENEW_SOURCE', 'Renew source', 'ORGANIZATION'),
       (209, 'RENEW_PERSONAL', 'Personal renew', 'SELF');
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE r.id IN (208,209) AND p.code='contract.renew';

INSERT INTO account_roles(account_id, role_id, valid_from, valid_to, granted_by_id, reason)
SELECT member_id, role_id, now()-interval '1 day', now()+interval '1 day', a.id, 'Renewal fixture'
FROM (VALUES (106,208), (102,209), (102,205), (102,102), (112,208)) AS grants(member_id,role_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';

INSERT INTO contracts(id, contract_code, employee_id, contract_type, start_date, end_date, signed_date, updated_by_id)
SELECT n, 'PAST-' || n, employee, 'FIXED_TERM', CURRENT_DATE-9, CURRENT_DATE-6, CURRENT_DATE-10, a.id
FROM (VALUES (220,107),(221,113),(222,114),(223,105),(224,109)) AS terms(n,employee)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
-- Preserve the original v3 source using three genuine consecutive version updates.
UPDATE contracts SET version=version+1 WHERE id BETWEEN 220 AND 224;
UPDATE contracts SET version=version+1 WHERE id BETWEEN 220 AND 224;
UPDATE contracts SET finalized_at=now(), finalized_by_id=updated_by_id, status='EXPIRED'
WHERE id BETWEEN 220 AND 224;
