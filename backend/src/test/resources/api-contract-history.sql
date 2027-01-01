-- Simulate a legacy row with no audit origin. Fault injection is local to this rolled-back fixture.
CREATE FUNCTION pg_temp.history_without_origin() RETURNS trigger LANGUAGE plpgsql AS '
BEGIN
    IF NEW.entity_type=''Contract'' AND NEW.entity_id=900 AND NEW.action=''CREATE'' THEN RETURN NULL; END IF;
    RETURN NEW;
END';
CREATE TRIGGER history_without_origin BEFORE INSERT ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION pg_temp.history_without_origin();
INSERT INTO contracts(id,contract_code,employee_id,contract_type,start_date,end_date,updated_by_id)
VALUES(900,'LEGACY-HISTORY',103,'FIXED_TERM',CURRENT_DATE+20,CURRENT_DATE+30,106);
DROP TRIGGER history_without_origin ON audit_logs;
