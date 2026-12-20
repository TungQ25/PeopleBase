-- After life01 and life02 in a disposable lab. Synthetic roles never change default mappings.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
DO $$
BEGIN
    IF current_database()<>'life01' OR current_user<>'lifelab' OR inet_server_port() IS DISTINCT FROM 55451
       OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
       OR NOT EXISTS (SELECT FROM flyway_schema_history WHERE version='58' AND success)
       OR (SELECT count(*) FROM permissions WHERE active)<>(CASE
         WHEN EXISTS(SELECT FROM flyway_schema_history WHERE version='59' AND success AND checksum=555826389)
         THEN 214 ELSE 205 END)
       OR (SELECT count(*) FROM permissions WHERE code LIKE 'temporary_inactive.%' AND active)<>9
       OR NOT EXISTS (SELECT FROM user_accounts WHERE username='lifefixture' AND account_type='SYSTEM_OWNER')
       OR NOT EXISTS (SELECT FROM roles WHERE code='LAB_WF_HEAD')
       OR (SELECT count(*) FROM employees WHERE company_email LIKE 'actor%@example.test')<>12
       OR (SELECT count(*) FROM employees)<>22 OR EXISTS(SELECT FROM temporary_inactive_requests)
       OR EXISTS(SELECT FROM role_permissions x JOIN permissions p ON p.id=x.permission_id
                 WHERE p.code LIKE 'temporary_inactive.%')
    THEN RAISE EXCEPTION 'Expected isolated LIFE-04 fixture'; END IF;
END $$;

INSERT INTO roles(code,name,default_scope,active) VALUES
 ('LAB_TI_SELF','Synthetic self','SELF',true),
 ('LAB_TI_TEAM','Synthetic team','TEAM',true),
 ('LAB_TI_DEPT','Synthetic department','DEPARTMENT',true),
 ('LAB_TI_CEO','Synthetic reporting manager','ORGANIZATION',true),
 ('LAB_TI_HR','Synthetic personnel','ORGANIZATION',true),
 ('LAB_TI_HEAD','Synthetic operator','ORGANIZATION',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p WHERE r.code LIKE 'LAB_TI_%' AND (
   r.code='LAB_TI_SELF' AND p.code='temporary_inactive.create_self'
   OR p.code IN ('temporary_inactive.update_draft','temporary_inactive.cancel','temporary_inactive.submit')
   OR r.code<>'LAB_TI_SELF' AND p.code IN ('lifecycle.view','employee.view','temporary_inactive.create_for_others')
   OR r.code IN ('LAB_TI_TEAM','LAB_TI_DEPT','LAB_TI_CEO') AND p.code='temporary_inactive.decide_manager'
   OR r.code IN ('LAB_TI_HR','LAB_TI_HEAD') AND p.code='temporary_inactive.decide_hr'
   OR r.code IN ('LAB_TI_HR','LAB_TI_HEAD','LAB_TI_CEO') AND p.code IN ('employee.view_protected','employee.update_protected')
   OR r.code='LAB_TI_HEAD' AND p.code IN ('temporary_inactive.reroute','temporary_inactive.return','lifecycle.apply'));
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT a.id,r.id,now()-interval '1 hour',o.id,'Synthetic TI test'
FROM user_accounts a CROSS JOIN roles r CROSS JOIN user_accounts o
WHERE o.account_type='SYSTEM_OWNER' AND a.employee_id between 9001 and 9012 AND (
  r.code='LAB_TI_SELF' OR a.employee_id=9001 AND r.code='LAB_TI_TEAM'
  OR a.employee_id=9002 AND r.code='LAB_TI_DEPT' OR a.employee_id=9004 AND r.code='LAB_TI_HEAD'
  OR a.employee_id=9005 AND r.code='LAB_TI_HR' OR a.employee_id=9012 AND r.code='LAB_TI_CEO');
COMMIT;
