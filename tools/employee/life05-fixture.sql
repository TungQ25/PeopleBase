-- After life01 and life02 in a disposable lab. Synthetic roles never change default mappings.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
    IF current_database()<>'life01' OR current_user<>'lifelab' OR inet_server_port() IS DISTINCT FROM 55451
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
       OR NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='59' AND success AND checksum=555826389)
       OR (SELECT count(*) FROM permissions WHERE active)<>214
       OR (SELECT count(*) FROM permissions WHERE code LIKE 'resignation.%' AND active)<>9
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='lifefixture' AND account_type='SYSTEM_OWNER')
       OR NOT EXISTS (SELECT FROM roles WHERE code='LAB_TI_HEAD')
       OR (SELECT count(*) FROM employees WHERE company_email LIKE 'actor%@example.test')<>12
       OR EXISTS(SELECT FROM resignation_requests)
       OR EXISTS(SELECT FROM role_permissions x JOIN permissions p ON p.id=x.permission_id
                 WHERE p.code LIKE 'resignation.%')
    THEN RAISE EXCEPTION 'Expected isolated LIFE-05 fixture after LIFE-01/02/04'; END IF;
END $$;

INSERT INTO roles(code,name,default_scope,active) VALUES
 ('LAB_RES_SELF','Synthetic self','SELF',true),
 ('LAB_RES_TEAM','Synthetic team','TEAM',true),
 ('LAB_RES_DEPT','Synthetic department','DEPARTMENT',true),
 ('LAB_RES_CEO','Synthetic reporting manager','ORGANIZATION',true),
 ('LAB_RES_HR','Synthetic personnel','ORGANIZATION',true),
 ('LAB_RES_HEAD','Synthetic operator','ORGANIZATION',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p WHERE r.code LIKE 'LAB_RES_%' AND (
   r.code='LAB_RES_SELF' AND p.code='resignation.create_self'
   OR p.code IN ('resignation.update_draft','resignation.cancel','resignation.submit')
   OR r.code<>'LAB_RES_SELF' AND p.code IN ('lifecycle.view','employee.view','resignation.create_for_others')
   OR r.code IN ('LAB_RES_TEAM','LAB_RES_DEPT','LAB_RES_CEO') AND p.code='resignation.decide_manager'
   OR r.code IN ('LAB_RES_HR','LAB_RES_HEAD') AND p.code='resignation.decide_hr'
   OR r.code IN ('LAB_RES_HR','LAB_RES_HEAD','LAB_RES_CEO') AND p.code IN ('employee.view_protected','employee.update_protected')
   OR r.code='LAB_RES_HEAD' AND p.code IN ('resignation.reroute','resignation.reconcile','contract.view','leave.view','leave.view_protected','overtime.view','overtime.view_protected','lifecycle.apply'));
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,now()-interval '1 hour',o.id,'Synthetic resignation test'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE o.account_type='SYSTEM_OWNER' AND a.employee_id between 9001 and 9012 AND (
  r.code='LAB_RES_SELF' OR a.employee_id=9001 AND r.code='LAB_RES_TEAM'
  OR a.employee_id=9002 AND r.code='LAB_RES_DEPT' OR a.employee_id=9004 AND r.code='LAB_RES_HEAD'
  OR a.employee_id=9005 AND r.code='LAB_RES_HR' OR a.employee_id=9012 AND r.code='LAB_RES_CEO');
-- Match the effective appointment boundary in the dedicated HR Head scenario.
UPDATE employee_assignments SET effective_from=date '2021-01-01',provenance='MANAGER_APPOINTMENT'
WHERE employee_id IN (9001,9002,9004);
UPDATE account_roles SET valid_from=date '2021-01-01'::timestamptz
WHERE hr_appointment_id=(SELECT id FROM manager_assignments WHERE manager_id=9004);
COMMIT;
