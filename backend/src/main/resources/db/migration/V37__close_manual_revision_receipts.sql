-- Add a write boundary without rewriting existing receipt business facts. Existing
-- rows are closed at this migration; new rows accept children only in their own tx.
ALTER TABLE attendance_manual_revision_commands ADD COLUMN receipt_write_xact XID8 NOT NULL DEFAULT pg_current_xact_id();

CREATE FUNCTION guard_manual_revision_day_insert() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE c attendance_manual_revision_commands;
BEGIN
    SELECT * INTO STRICT c FROM attendance_manual_revision_commands WHERE revision_id=NEW.revision_id;
    IF c.receipt_write_xact<>pg_current_xact_id() THEN
        RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_REVISION_RECEIPT_CLOSED';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM attendance_manual_revision_required_days(c.log_id,c.from_work_date,c.work_date) d WHERE d.work_date=NEW.work_date) THEN
        RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_REVISION_DAY_OUTSIDE_IMPACT';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER manual_revision_day_insert_guard BEFORE INSERT ON attendance_manual_revision_days
    FOR EACH ROW EXECUTE FUNCTION guard_manual_revision_day_insert();
