-- Independent, rollback-only Contract/LIFE evidence. No Development data or clocks changed.
UPDATE user_accounts SET status='ACTIVE' WHERE id=108;
INSERT INTO roles(id,code,name,default_scope) VALUES
 (981,'EXPIRATION_READ','Contract viewer','ORGANIZATION'),
 (982,'EXPIRATION_WRITE','Natural expiration','ORGANIZATION'),
 (983,'EXPIRATION_SELF','Personal contract viewer','SELF'),
 (984,'EXPIRATION_TEAM','Scoped expiration','TEAM');
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM roles r CROSS JOIN permissions p
WHERE r.id IN (981,983) AND p.code='contract.view' OR r.id IN (982,984) AND p.code='contract.expire';
INSERT INTO account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason)
SELECT member_id,role_id,now()+starts*interval '1 day',now()+ends*interval '1 day',a.id,'Expiration fixture'
FROM (VALUES(106,981,-1,1),(106,982,-1,1),(102,981,-1,1),(108,983,-1,1),
            (105,981,-1,1),(105,982,-1,1),(101,981,-1,1),(101,984,-1,1),
            (109,981,-1,1),(109,982,-2,-1),(110,981,-1,1),(110,982,1,2)) AS g(member_id,role_id,starts,ends)
CROSS JOIN user_accounts a WHERE a.username='apiowner';
INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
SELECT id,'ACTIVE',actual_join_date,'apiowner' FROM employees WHERE id BETWEEN 101 AND 116;
CREATE FUNCTION pg_temp.expiration_fixture_time() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
    NEW.occurred_at := (CURRENT_TIMESTAMP - CASE WHEN NEW.entity_id=904 AND NEW.action=''FINALIZE'' THEN interval ''0 days''
                    WHEN NEW.action IN (''CREATE'',''RENEW'') THEN interval ''8 days'' ELSE interval ''6 days'' END) AT TIME ZONE ''UTC'';
    RETURN NEW;
END';
CREATE TRIGGER expiration_fixture_clock BEFORE INSERT ON audit_logs FOR EACH ROW
    WHEN (NEW.entity_type='Contract' AND NEW.entity_id BETWEEN 901 AND 916)
    EXECUTE FUNCTION pg_temp.expiration_fixture_time();
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id)
SELECT n,'EXP-'||n,employee,CASE WHEN ending IS NULL THEN 'INDEFINITE_TERM' ELSE 'FIXED_TERM' END,
       CURRENT_DATE-8,CURRENT_DATE+ending,CURRENT_DATE-9,now()-interval '8 days',106
FROM (VALUES(901,108,-1),(902,111,0),(903,112,1),(904,113,-1),(905,114,NULL),
       (906,106,-1),(907,104,-1),(908,105,-1),(909,103,-1),(910,109,-2),(911,110,-1),
       (912,101,-1),(913,102,-1),(914,115,-1),(916,116,-1)) AS t(n,employee,ending);
UPDATE contracts SET status='ACTIVE',finalized_by_id=106,finalized_at=now()-interval '6 days' WHERE id BETWEEN 901 AND 916;
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,signed_date,created_at,updated_by_id,previous_contract_id)
VALUES(915,'EXP-915',116,'FIXED_TERM',CURRENT_DATE,CURRENT_DATE+4,CURRENT_DATE-9,now()-interval '8 days',106,916);
UPDATE contracts SET finalized_by_id=106,finalized_at=now()-interval '6 days',status='PENDING_EFFECTIVE' WHERE id=915;
DROP TRIGGER expiration_fixture_clock ON audit_logs;
