-- Isolated, dated Contract history. Only fixture events use a historical clock.
UPDATE user_accounts SET status='ACTIVE' WHERE id=108;
INSERT INTO roles(id,code,name,default_scope)
VALUES (801,'ACTIVATION_READ','Contract viewer','ORGANIZATION'),
       (802,'ACTIVATION_WRITE','Contract activator','ORGANIZATION'),
       (803,'ACTIVATION_SELF','Personal contract viewer','SELF');
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE r.id IN (801,803) AND p.code='contract.view' OR r.id=802 AND p.code='contract.activate';
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT member_id,role_id,now()-interval '1 day',now()+interval '1 day',a.id,'Activation fixture'
FROM (VALUES(106,801),(106,802),(102,801),(108,803),(105,801),(105,802)) AS grants(member_id,role_id)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',actual_join_date,'apiowner' FROM employees WHERE id BETWEEN 101 AND 116;

CREATE FUNCTION pg_temp.activation_fixture_time() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
    NEW.occurred_at := (CURRENT_TIMESTAMP - CASE WHEN NEW.action=''CREATE'' THEN interval ''8 days''
                        ELSE interval ''6 days'' END) AT TIME ZONE ''UTC'';
    RETURN NEW;
END';
CREATE TRIGGER activation_fixture_clock BEFORE INSERT ON audit_logs FOR EACH ROW
    WHEN (NEW.entity_type='Contract' AND NEW.entity_id BETWEEN 801 AND 816)
    EXECUTE FUNCTION pg_temp.activation_fixture_time();
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id)
SELECT n,'ACT-'||n,employee,CASE WHEN ending IS NULL THEN 'INDEFINITE_TERM' ELSE 'FIXED_TERM' END,
       CURRENT_DATE+starting,CURRENT_DATE+ending,CURRENT_DATE-9,now()-interval '8 days',106
FROM (VALUES(801,108,-3,4),(802,111,0,4),(803,112,1,4),(804,113,-5,-1),(805,114,0,NULL),
       (806,106,0,4),(807,104,0,4),(808,105,-1,4),(809,103,0,4),(810,109,0,0),
            (811,110,0,4),(812,101,0,4),(813,102,0,4),(814,115,0,4))
     AS terms(n,employee,starting,ending);
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id)
VALUES(816,'ACT-SOURCE',116,'FIXED_TERM',CURRENT_DATE-10,CURRENT_DATE-1,CURRENT_DATE-9,now()-interval '8 days',106);
UPDATE contracts SET finalized_by_id=106,finalized_at=now()-interval '6 days',status='ACTIVE' WHERE id=816;
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id,previous_contract_id)
VALUES(815,'ACT-815',116,'FIXED_TERM',CURRENT_DATE,CURRENT_DATE+4,CURRENT_DATE-9,now()-interval '8 days',106,816);
UPDATE contracts SET finalized_by_id=106,finalized_at=now()-interval '6 days',status='PENDING_EFFECTIVE'
WHERE id BETWEEN 801 AND 815;
DROP TRIGGER activation_fixture_clock ON audit_logs;
