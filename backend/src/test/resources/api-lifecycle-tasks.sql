-- Synthetic grants for isolated API CI only; production V75 has zero default grants.
INSERT INTO roles(id,code,name,default_scope) VALUES
(820,'LIFE07_MANAGER','Synthetic lifecycle manager','ORGANIZATION'),
(821,'LIFE07_PERFORMER','Synthetic lifecycle performer','SELF');
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r JOIN permissions p ON
(r.id=820 AND p.code IN ('lifecycle.view','employee.view','lifecycle_task.view','lifecycle_task.manage',
    'lifecycle_task.verify','lifecycle_task.waive','lifecycle_task.cancel')) OR
(r.id=821 AND p.code IN ('lifecycle_task.view_self','lifecycle_task.progress_self'));
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT account_id,role_id,now()-interval '1 day',a.id,'Synthetic LIFE07 grant'
FROM (VALUES (106,820),(109,820),(107,821),(108,821)) AS g(account_id,role_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';

-- Additional independent subjects; never modify employment to make a task test pass.
INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,
    phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
SELECT n,'LIFE07'||n,n||'@example.test','Lifecycle','Subject'||n,date '1990-01-01','OTHER',n||'@private.test',
    '0000000000','Lab',decode(repeat('00',32),'hex'),lpad(n::text,64,'0'),
    (select id from employee_types where code='REGULAR'),current_date-10,current_date-10,'ACTIVE'
FROM generate_series(117,138) n;
INSERT INTO employee_assignments(employee_id,department_id,team_id,position_id,effective_from,reason,management_level,provenance)
SELECT id,101,CASE WHEN id=131 THEN 101 ELSE 102 END,101,current_date-10,'Synthetic lifecycle source','EMPLOYEE','INITIAL' FROM employees WHERE id between 117 and 138;
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',current_date-10,'apiowner' FROM employees WHERE id between 117 and 138 AND id<>135;
UPDATE employees SET hire_date=current_date,actual_join_date=null,status='PENDING_ONBOARDING' WHERE id=135;
INSERT INTO roles(id,code,name,default_scope) VALUES (822,'LIFE07_TEAM','Synthetic scoped task manager','TEAM');
INSERT INTO role_permissions(role_id,permission_id)
SELECT 822,id FROM permissions WHERE code IN ('lifecycle_task.view','lifecycle_task.manage','lifecycle.view','employee.view');
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT 101,r.id,now()-interval '1 day',a.id,'Synthetic scope fixture'
FROM roles r CROSS JOIN user_accounts a WHERE r.id IN (822,102) AND a.username='apiowner';
INSERT INTO role_permissions(role_id,permission_id) SELECT 820,id FROM permissions WHERE code='employee.confirm_join';
-- The existing resignation workflow still requires its own genuine HR role and action grants.
INSERT INTO role_permissions(role_id,permission_id)
SELECT 820,id FROM permissions WHERE code='resignation.decide_hr';
INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
SELECT 109,r.id,now()-interval '1 day',a.id,'Synthetic resignation reviewer'
FROM roles r CROSS JOIN user_accounts a WHERE r.code='HR_SPECIALIST' AND a.username='apiowner';
