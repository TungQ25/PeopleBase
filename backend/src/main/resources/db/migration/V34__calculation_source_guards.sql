-- Preserve V33 history; aliases must not shadow the PL/pgSQL OLD trigger record.
-- The stored Holiday flag remains an exact source fact even when approved LWD
-- supplies the higher-priority NOT_REQUIRED reason (same rule as the V29 engine).
ALTER TABLE attendance_calculation_results DROP CONSTRAINT attendance_calculation_results_check;
ALTER TABLE attendance_calculation_results ADD CONSTRAINT ck_calculation_holiday_source CHECK (
    is_holiday=(covering_reason IS NOT DISTINCT FROM 'HOLIDAY')
    OR (is_holiday AND covering_reason IS NOT DISTINCT FROM 'AFTER_APPROVED_LWD'));

CREATE FUNCTION assert_calculation_cover_source() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.covering_reason='AFTER_APPROVED_LWD' AND NOT EXISTS(
        SELECT 1 FROM resignation_requests s JOIN workflow_requests w ON w.id=s.request_id
        WHERE w.status='APPROVED' AND w.target_employee_id=NEW.employee_id AND s.approved_last_working_date<NEW.work_date))
        OR (NEW.covering_reason='TEMPORARY_INACTIVE' AND NOT EXISTS(
            SELECT 1 FROM employee_status_periods s WHERE s.employee_id=NEW.employee_id
            AND s.status='TEMPORARILY_INACTIVE' AND s.effective_period @> NEW.work_date))
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='ATTENDANCE_CALCULATION_COVER_SOURCE_INVALID';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER calculation_cover_source AFTER INSERT ON attendance_calculation_results
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_calculation_cover_source();

CREATE OR REPLACE FUNCTION assert_calculation_issue_resolution() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM attendance_issues i JOIN current_attendance_calculations r ON r.id=NEW.run_id
        WHERE i.id=NEW.issue_id AND i.employee_id=r.employee_id AND i.state='RESOLVED' AND i.resolution='SOURCE_RESOLVED' AND i.resolved_by_id=r.actor_id
            AND (EXISTS(SELECT 1 FROM attendance_calculation_runs prior_source WHERE prior_source.id=i.calculation_run_id AND prior_source.work_date=r.work_date AND prior_source.id<>r.id)
                OR EXISTS(SELECT 1 FROM attendance_results prior_source JOIN attendance_calculation_results n ON n.scheduled_shift_id=prior_source.scheduled_shift_id WHERE prior_source.id=i.result_id AND n.run_id=r.id)
                OR (i.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE') AND EXISTS(SELECT 1 FROM attendance_calculation_matches m WHERE m.run_id=r.id AND m.log_id=i.log_id))))
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='ATTENDANCE_CALCULATION_RESOLUTION_INCOMPLETE';
    END IF;
    RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION protect_calculation_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.calculation_run_id IS NOT NULL AND (TG_OP='DELETE' OR to_jsonb(NEW) IS DISTINCT FROM to_jsonb(OLD)) THEN
        IF TG_OP='DELETE' OR NEW.state<>'RESOLVED' OR NEW.resolution<>'SOURCE_RESOLVED'
            OR (to_jsonb(NEW)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
                IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
            OR NOT (EXISTS(SELECT 1 FROM attendance_calculation_resolutions l JOIN current_attendance_calculations r ON r.id=l.run_id
                    WHERE l.issue_id=OLD.id AND r.employee_id=OLD.employee_id AND r.actor_id=NEW.resolved_by_id)
                OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_resolutions l JOIN current_schedule_source_reconciliations r ON r.id=l.run_id
                    JOIN attendance_calculation_runs prior_source ON prior_source.id=OLD.calculation_run_id
                    WHERE l.issue_id=OLD.id AND r.employee_id=OLD.employee_id AND r.work_date=prior_source.work_date AND r.actor_id=NEW.resolved_by_id))
            THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='ATTENDANCE_CALCULATION_ISSUE_REQUIRES_REAL_RUN';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF; RETURN NEW;
END $$;
