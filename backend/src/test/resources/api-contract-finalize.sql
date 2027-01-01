-- Isolated fixtures on top of api-contracts, api-contract-drafts and api-contract-renewals.
INSERT INTO roles(id,code,name,default_scope) VALUES (210,'SIGN_OFF','Finalize permission','ORGANIZATION');
INSERT INTO role_permissions(role_id,permission_id) SELECT 210,id FROM permissions WHERE code='contract.finalize';
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT member_id,role_id,now()-interval '1 day',now()+interval '1 day',a.id,'Test permission'
FROM (VALUES (105,201),(105,210),(106,210),(108,202)) AS grants(member_id,role_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
INSERT INTO account_roles(account_id,role_id,hr_appointment_id,valid_from,valid_to,granted_by_id,reason)
SELECT 105,r.id,m.id,now()-interval '1 day',now()+interval '1 day',a.id,'Bound HR head'
FROM roles r CROSS JOIN manager_assignments m CROSS JOIN user_accounts a
WHERE r.code='HR_MANAGER' AND a.username='apiowner' AND m.manager_id=105;
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT 106,r.id,now()-interval '1 day',a.id,'HR specialist'
FROM roles r CROSS JOIN user_accounts a WHERE r.code='HR_SPECIALIST' AND a.username='apiowner';

UPDATE employees SET status='TEMPORARILY_INACTIVE' WHERE id=111;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
VALUES (108,'ACTIVE',CURRENT_DATE-10,'apiowner');
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,updated_by_id)
SELECT n,'FIN-'||n,employee,case when ending is null then 'INDEFINITE_TERM' else 'FIXED_TERM' end,
       CURRENT_DATE+starting,CURRENT_DATE+ending,case when n<>308 then CURRENT_DATE-5 end,106
FROM (VALUES (301,108,0,4),(302,108,1,6),(303,108,-4,0),(304,108,5,7),(305,108,-4,-1),
             (306,102,0,NULL),(307,103,31,42),(308,108,0,2),(309,115,1,2),(310,113,1,2),
             (311,114,1,2),(312,111,0,4),(313,107,32,40),(314,108,-11,0),(315,109,0,5),
             (316,101,0,0),(317,101,10,11),(318,110,-1,1),(319,104,11,12),(320,105,11,12),
             (321,109,-1,0),(322,112,1,10),(323,112,10,12),(324,110,0,2),(325,108,0,0),
             (326,108,8,NULL),(327,108,0,5),(328,109,0,6)) AS terms(n,employee,starting,ending);
