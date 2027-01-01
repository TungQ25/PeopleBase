-- Rolled back per API test. Production V66 grants nobody.
INSERT INTO roles(id,code,name,default_scope) VALUES
(901,'CONTRACT_DOWNLOAD_TEST','Download test','ORGANIZATION'),
(902,'CONTRACT_UPLOAD_TEST','Upload test','ORGANIZATION'),
(903,'CONTRACT_DOCUMENT_SELF_TEST','Self test','SELF');
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p WHERE
(r.id=901 AND p.code='contract.download_file') OR
(r.id=902 AND p.code='contract.upload_file') OR
(r.id=903 AND p.code IN ('contract.view','contract.download_file','contract.upload_file'));
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT n,r,now()-interval '1 day',now()+interval '1 day',a.id,'Documents API test'
FROM (VALUES(106,901),(106,902),(102,902),(103,903)) AS g(n,r)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
