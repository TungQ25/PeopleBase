-- S06 exception review. Scope and protected-target grants remain explicit.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.resolve_exception', 'Xử lý ngoại lệ chấm công', 'attendance', true),
    ('attendance.resolve_exception_protected', 'Xử lý ngoại lệ chấm công cho đối tượng được bảo vệ', 'attendance', true);

-- A resolved issue still owns its evidence. Only a new run may detect it again.
CREATE UNIQUE INDEX uq_base_incomplete_issue ON attendance_issues(calculation_run_id, calculation_result_id)
    WHERE calculation_run_id IS NOT NULL AND code = 'INCOMPLETE';
CREATE UNIQUE INDEX uq_base_log_issue ON attendance_issues(calculation_run_id, log_id)
    WHERE calculation_run_id IS NOT NULL AND code IN ('UNMATCHED', 'UNSCHEDULED_ATTENDANCE');
CREATE UNIQUE INDEX uq_corrected_incomplete_issue ON attendance_issues(source_reconciliation_run_id, source_reconciliation_result_id)
    WHERE source_reconciliation_run_id IS NOT NULL AND code = 'INCOMPLETE';
CREATE UNIQUE INDEX uq_corrected_log_issue ON attendance_issues(source_reconciliation_run_id, log_id)
    WHERE source_reconciliation_run_id IS NOT NULL AND code IN ('UNMATCHED', 'UNSCHEDULED_ATTENDANCE');

CREATE VIEW reviewable_attendance_issues(issue_id, employee_id, schedule_id, work_date, run_id,
    result_id, log_id, source_type, code) AS
select i.id as issue_id, i.employee_id, r.schedule_id, r.work_date, r.id, i.calculation_result_id,
       i.log_id, 'BASE', i.code
from attendance_issues i
join current_attendance_calculations r on r.id=i.calculation_run_id and r.employee_id=i.employee_id
left join attendance_calculation_results v on v.id=i.calculation_result_id and v.run_id=r.id
left join attendance_calculation_matches m on m.log_id=i.log_id and m.run_id=r.id
where i.blocking and i.state='OPEN'
  and i.source_reconciliation_run_id is null and i.source_reconciliation_result_id is null
  and ((i.code='INCOMPLETE' and v.presence='INCOMPLETE' and i.log_id is null)
    or (i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and m.status=i.code
        and i.calculation_result_id is null))
union all
select i.id, i.employee_id, c.schedule_id, r.work_date, r.id, i.source_reconciliation_result_id, i.log_id, 'CORRECTED', i.code
from attendance_issues i
join current_schedule_source_reconciliations r
  on r.id=i.source_reconciliation_run_id and r.employee_id=i.employee_id
join schedule_source_corrections c on c.id=r.correction_id
left join schedule_source_reconciliation_results v
  on v.id=i.source_reconciliation_result_id and v.run_id=r.id
left join schedule_source_reconciliation_matches m on m.log_id=i.log_id and m.run_id=r.id
where i.blocking and i.state='OPEN'
  and i.calculation_run_id is null and i.calculation_result_id is null
  and ((i.code='INCOMPLETE' and v.presence='INCOMPLETE' and i.log_id is null)
    or (i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and m.status=i.code
        and i.source_reconciliation_result_id is null));

-- Only manual reviews with an exact source, period and matching audit may use this path.
CREATE FUNCTION valid_attendance_review(prior attendance_issues, reviewed attendance_issues)
RETURNS boolean LANGUAGE sql AS $$
    SELECT prior.state='OPEN' AND reviewed.state='RESOLVED'
        AND (to_jsonb(prior)-fields) = (to_jsonb(reviewed)-fields)
        AND EXISTS (
            SELECT FROM reviewable_attendance_issues v
            JOIN attendance_cycle_schedules cs ON cs.schedule_id=v.schedule_id AND cs.effective_period @> v.work_date
            JOIN attendance_periods p ON p.cycle_id=cs.cycle_id AND p.period_span @> v.work_date
            JOIN audit_logs a ON a.entity_type='AttendanceIssue' AND a.entity_id=v.issue_id
                AND a.action=reviewed.resolution AND a.actor_id=reviewed.resolved_by_id
                AND a.reason=reviewed.resolution_reason AND a.occurred_at=reviewed.resolved_at AT TIME ZONE 'UTC'
                AND a.after_data->'values'->>'periodId'=p.id::text
                AND a.after_data->'values'->>'runId'=v.run_id::text
                AND a.after_data->'values'->>'sourceType'=v.source_type
            WHERE v.issue_id=prior.id AND (prior.period_id IS NULL OR prior.period_id=p.id)
              AND ((reviewed.resolution='ACCEPT_AS_INCOMPLETE' AND v.code='INCOMPLETE' AND p.state='REVIEWING')
                OR (reviewed.resolution IN ('ACKNOWLEDGED_NO_ACTION','ATTENDANCE_CORRECTION') AND v.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE')
                    AND p.state IN ('OPEN','REVIEWING','REOPENED')))
        )
    FROM (SELECT ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at',
        'leave_source_type','overtime_match_status'] AS fields) f
$$;

CREATE OR REPLACE FUNCTION protect_calculation_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.calculation_run_id IS NOT NULL AND (TG_OP='DELETE' OR to_jsonb(NEW) IS DISTINCT FROM to_jsonb(OLD)) THEN
        IF TG_OP='UPDATE' AND NEW.resolution IN ('ACCEPT_AS_INCOMPLETE','ACKNOWLEDGED_NO_ACTION','ATTENDANCE_CORRECTION')
            AND valid_attendance_review(OLD, NEW) THEN RETURN NEW; END IF;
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

CREATE OR REPLACE FUNCTION protect_schedule_reconciliation_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF (OLD.source_reconciliation_run_id IS NOT NULL OR EXISTS(SELECT 1 FROM schedule_source_invalidations WHERE issue_id=OLD.id)
        OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_resolutions WHERE issue_id=OLD.id))
        AND (TG_OP='DELETE' OR to_jsonb(NEW) IS DISTINCT FROM to_jsonb(OLD)) THEN
        IF TG_OP='UPDATE' AND NEW.resolution IN ('ACCEPT_AS_INCOMPLETE','ACKNOWLEDGED_NO_ACTION','ATTENDANCE_CORRECTION')
            AND valid_attendance_review(OLD, NEW) THEN RETURN NEW; END IF;
        IF TG_OP='DELETE' OR NEW.state<>'RESOLVED' OR NEW.resolution<>'SOURCE_RESOLVED'
            -- Stored generated values are not populated on NEW in a BEFORE trigger.
            OR (to_jsonb(NEW)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
                IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
            OR NOT EXISTS(SELECT 1 FROM schedule_source_reconciliation_resolutions l
                JOIN current_schedule_source_reconciliations r ON r.id=l.run_id
                WHERE l.issue_id=OLD.id AND r.employee_id=OLD.employee_id AND r.actor_id=NEW.resolved_by_id
                AND (OLD.source_reconciliation_run_id IS NULL OR EXISTS(SELECT 1 FROM schedule_source_reconciliations old_run
                    WHERE old_run.id=OLD.source_reconciliation_run_id AND old_run.work_date=r.work_date AND old_run.id<>r.id))
                AND NOT EXISTS(SELECT 1 FROM schedule_source_invalidations v WHERE v.issue_id=OLD.id
                    AND (v.employee_id<>r.employee_id OR v.work_date<>r.work_date)))
            THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='SCHEDULE_SOURCE_RECONCILIATION_ENGINE_HOLD';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF; RETURN NEW;
END $$;

-- The review changes the input key. Require the replacement run before committing.
CREATE FUNCTION assert_exception_recalculated() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='INSERT' OR NOT EXISTS (
        SELECT FROM attendance_calculation_runs prior
        JOIN current_attendance_calculations r ON r.employee_id=prior.employee_id AND r.work_date=prior.work_date
        JOIN attendance_calculation_matches m ON m.run_id=r.id AND m.log_id=NEW.log_id
        WHERE prior.id=NEW.calculation_run_id AND r.revision_no>prior.revision_no
          AND r.actor_id=NEW.resolved_by_id AND m.excluded AND m.status='EXCLUDED'
        UNION ALL
        SELECT FROM schedule_source_reconciliations prior
        JOIN current_schedule_source_reconciliations r ON r.correction_id=prior.correction_id
        JOIN schedule_source_reconciliation_matches m ON m.run_id=r.id AND m.log_id=NEW.log_id
        WHERE prior.id=NEW.source_reconciliation_run_id AND r.revision_no>prior.revision_no
          AND r.actor_id=NEW.resolved_by_id AND m.excluded AND m.status='EXCLUDED'
    ) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='ATTENDANCE_CORRECTION_REQUIRES_RECALCULATION';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER exception_correction_complete AFTER INSERT OR UPDATE ON attendance_issues
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
    WHEN (NEW.resolution='ATTENDANCE_CORRECTION')
    EXECUTE FUNCTION assert_exception_recalculated();
