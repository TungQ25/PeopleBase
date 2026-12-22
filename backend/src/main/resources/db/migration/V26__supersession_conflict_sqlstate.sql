-- Keep the integration HOLD; classify it as an integrity conflict so pooled
-- transactions retain their connection and can report/rollback the original error.
CREATE OR REPLACE FUNCTION guard_superseded_schedule_consumer() RETURNS TRIGGER LANGUAGE plpgsql AS $$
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
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='SCHEDULE_SUPERSESSION_CONSUMER_INTEGRATION_HOLD';
    END IF;
    RETURN NEW;
END $$;
