-- Consumers still using V7's base ScheduledShift FK cannot interpret a superseded
-- source as current. Keep those paths closed until their owning engines pin the
-- new source-version contract. Raw Attendance evidence remains append-only/allowed.
CREATE FUNCTION guard_superseded_schedule_consumer() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE employee BIGINT; source_date DATE; matched_shift BIGINT; instant_at TIMESTAMPTZ;
BEGIN
    IF TG_TABLE_NAME='missing_attendance_requests' THEN
        employee:=NEW.target_employee_id;
        SELECT work_date INTO source_date FROM scheduled_shifts WHERE id=NEW.scheduled_shift_id;
    ELSIF TG_TABLE_NAME='attendance_log_matches' THEN
        employee:=NEW.employee_id; matched_shift:=NEW.scheduled_shift_id; instant_at:=NEW.event_at;
        SELECT work_date INTO source_date FROM scheduled_shifts WHERE id=matched_shift;
    ELSE employee:=NEW.employee_id; source_date:=NEW.work_date;
    END IF;
    -- Same first lock as module commands, then Employee. Hold through COMMIT so
    -- consumer-first and correction-first orders cannot both publish stale sources.
    PERFORM FROM user_accounts WHERE account_type='SYSTEM_OWNER' FOR UPDATE;
    PERFORM FROM employees WHERE id=employee FOR UPDATE;
    IF EXISTS(SELECT 1 FROM schedule_source_corrections c WHERE c.employee_id=employee
        AND (c.work_date=source_date OR (instant_at IS NOT NULL
            AND instant_at>=c.work_date::TIMESTAMP AT TIME ZONE c.business_timezone
            AND instant_at<(c.work_date+1)::TIMESTAMP AT TIME ZONE c.business_timezone))) THEN
        RAISE EXCEPTION USING ERRCODE='0A000', MESSAGE='SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON attendance_results
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON attendance_log_matches
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON missing_attendance_requests
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON leave_request_days
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON overtime_request_details
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON payroll_work_credit_results
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();

CREATE INDEX idx_correction_settings ON schedule_source_corrections(organization_settings_id,work_date);
CREATE INDEX idx_correction_inclusion ON schedule_source_corrections(cycle_inclusion_id,work_date);
CREATE INDEX idx_correction_revision ON schedule_source_correction_slots(shift_revision_id,work_date);
