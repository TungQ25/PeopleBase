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

-- V8 matches stay pinned to the current day. V32 matches retain immutable Leave
-- identity even after an authorized correction moves that day to another shift.
ALTER TABLE attendance_issues
    DROP CONSTRAINT fk_attendance_issue_leave_day,
    DROP CONSTRAINT ck_attendance_issue_leave_conflict,
    ADD COLUMN leave_original_shift_id bigint,
    ADD COLUMN leave_revision bigint,
    ADD COLUMN legacy_leave_shift_id bigint GENERATED ALWAYS AS
        (CASE WHEN leave_conflict_match_id IS NOT NULL THEN scheduled_shift_id END) STORED,
    ADD FOREIGN KEY(leave_request_id,employee_id,legacy_leave_shift_id)
        REFERENCES leave_current_days(request_id,employee_id,scheduled_shift_id),
    ADD FOREIGN KEY(leave_request_id,employee_id,leave_original_shift_id)
        REFERENCES leave_request_days(request_id,employee_id,scheduled_shift_id),
    ADD CONSTRAINT ck_attendance_issue_leave_conflict CHECK (
        CASE WHEN code='LEAVE_ATTENDANCE_CONFLICT' THEN
            num_nonnulls(leave_request_id,log_id,scheduled_shift_id)=3 AND (state<>'OPEN' OR blocking)
            AND ((leave_conflict_match_id IS NOT NULL AND leave_original_shift_id IS NULL AND leave_revision IS NULL)
              OR (leave_conflict_match_id IS NULL AND leave_original_shift_id IS NOT NULL
                  AND leave_revision IS NOT NULL AND leave_revision>=0 AND calculation_run_id IS NOT NULL
                  AND num_nonnulls(calculation_result_id,source_reconciliation_run_id,source_reconciliation_result_id)=0))
        ELSE num_nonnulls(leave_request_id,leave_conflict_match_id,leave_original_shift_id,leave_revision)=0 END);
CREATE UNIQUE INDEX uq_leave_base_match ON attendance_issues
    (calculation_run_id,log_id,leave_request_id,leave_original_shift_id,leave_revision)
    WHERE leave_revision IS NOT NULL;

-- Apply the current Leave revision without rewriting calculation history.
CREATE VIEW current_attendance_leave_results AS
SELECT v.id AS result_id,l.request_id,l.original_shift_id,l.correction_revision,l.decision_id,
       l.presence,l.covering_reason
FROM attendance_calculation_results v
JOIN current_attendance_calculations r ON r.id=v.run_id
JOIN leave_effective_slots l ON l.employee_id=v.employee_id AND l.work_date=v.work_date
    AND l.scheduled_shift_id=v.scheduled_shift_id AND l.slot=v.slot
WHERE v.presence='ABSENT' AND v.completion='NO_ATTENDANCE';

CREATE VIEW attendance_leave_matches AS
SELECT r.id AS run_id,r.employee_id,r.work_date,m.log_id,m.scheduled_shift_id,
       l.request_id,l.original_shift_id,l.correction_revision
FROM current_attendance_calculations r
JOIN attendance_calculation_matches m ON m.run_id=r.id
JOIN leave_effective_slots l ON l.employee_id=r.employee_id AND l.work_date=r.work_date
    AND l.scheduled_shift_id=m.scheduled_shift_id AND l.slot=m.slot
WHERE m.status='MATCHED' AND NOT m.voided AND NOT m.excluded;

CREATE FUNCTION check_leave_match_source() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.leave_revision IS NOT NULL AND (NEW.state<>'OPEN' OR NOT EXISTS (
        SELECT FROM attendance_leave_matches m WHERE m.run_id=NEW.calculation_run_id
          AND m.log_id=NEW.log_id AND m.employee_id=NEW.employee_id AND m.scheduled_shift_id=NEW.scheduled_shift_id
          AND m.request_id=NEW.leave_request_id AND m.original_shift_id=NEW.leave_original_shift_id
          AND m.correction_revision=NEW.leave_revision
    )) THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='INVALID_LEAVE_ATTENDANCE_MATCH'; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER verify_leave_match BEFORE INSERT ON attendance_issues
    FOR EACH ROW EXECUTE FUNCTION check_leave_match_source();

CREATE FUNCTION record_leave_conflicts(target_run bigint,target_request bigint,actor bigint)
RETURNS integer LANGUAGE sql AS $$
    WITH added AS (
        INSERT INTO attendance_issues(employee_id,scheduled_shift_id,log_id,calculation_run_id,
            leave_request_id,leave_original_shift_id,leave_revision,code,blocking,details,created_by_id)
        SELECT employee_id,scheduled_shift_id,log_id,run_id,request_id,original_shift_id,correction_revision,
            'LEAVE_ATTENDANCE_CONFLICT',true,'Approved leave overlaps matched attendance',actor
        FROM attendance_leave_matches
        WHERE run_id=target_run OR request_id=target_request
        ON CONFLICT DO NOTHING RETURNING id
    ) SELECT count(*)::integer FROM added
$$;

CREATE FUNCTION leave_conflict_removed(i attendance_issues, actor bigint) RETURNS boolean LANGUAGE sql AS $$
    SELECT i.leave_revision IS NOT NULL AND (
        EXISTS (SELECT FROM leave_shift_corrections c WHERE c.request_id=i.leave_request_id
            AND c.original_shift_id=i.leave_original_shift_id AND c.revision>i.leave_revision
            AND c.before_shift_id=i.scheduled_shift_id AND c.actor_id=actor)
        OR EXISTS (SELECT FROM leave_approval_evidence e JOIN approval_decisions d ON d.id=e.decision_id
            JOIN workflow_requests w ON w.id=e.original_leave_request_id
            WHERE w.id=i.leave_request_id AND w.status='CANCELLED' AND d.actor_id=actor))
$$;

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
    or (i.code='LEAVE_ATTENDANCE_CONFLICT' and exists (
        select from attendance_leave_matches l where l.run_id=r.id and l.log_id=i.log_id
            and l.request_id=i.leave_request_id and l.original_shift_id=i.leave_original_shift_id
            and l.correction_revision=i.leave_revision))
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
-- V34 certifies each intersection. Only the union for the very same pair and
-- BASE run may cover the session. Do not bridge gaps or count overlaps twice.
CREATE VIEW attendance_overtime_coverage AS
SELECT i.id AS issue_id,
       CASE WHEN i.log_id=mi.log_id
            THEN (array_agg(mi.id ORDER BY lower(c.calculated_span)))[1]
            ELSE (array_agg(mo.id ORDER BY upper(c.calculated_span) DESC))[1] END AS match_id,
       string_agg(c.id::text,',' ORDER BY lower(c.calculated_span)) AS calculation_ids,
       string_agg(d.id::text,',' ORDER BY lower(c.calculated_span)) AS detail_ids
FROM attendance_issues i
JOIN current_attendance_calculations r ON r.id=i.calculation_run_id AND r.employee_id=i.employee_id
JOIN overtime_calculations c ON c.attendance_run_id=r.id AND c.employee_id=r.employee_id
JOIN overtime_request_details d ON d.id=c.detail_id AND d.employee_id=r.employee_id
    AND d.work_date=r.work_date AND d.schedule_id=r.schedule_id
    AND d.schedule_assignment_id=r.schedule_assignment_id AND d.settings_id=r.organization_settings_id
    AND d.business_timezone=r.business_timezone AND d.approved_span @> c.calculated_span
JOIN workflow_requests w ON w.id=d.request_id AND w.status IN ('APPROVED','COMPLETED')
JOIN attendance_log_matches mi ON mi.id=c.in_match_id AND mi.overtime_detail_id=d.id
JOIN attendance_log_matches mo ON mo.id=c.out_match_id AND mo.overtime_detail_id=d.id
WHERE i.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE') AND i.log_id IN (mi.log_id,mo.log_id)
  AND mi.match_status='MATCHED_TO_OVERTIME' AND mo.match_status='MATCHED_TO_OVERTIME'
  AND mi.overtime_covered_period=c.calculated_span AND mo.overtime_covered_period=c.calculated_span
GROUP BY i.id,mi.log_id,mo.log_id,mi.event_at,mo.event_at
HAVING range_agg(c.calculated_span)=tstzmultirange(tstzrange(mi.event_at,mo.event_at,'[)'))
   AND sum(upper(c.calculated_span)-lower(c.calculated_span))=mo.event_at-mi.event_at;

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
                OR (reviewed.resolution='MATCHED_TO_OVERTIME' AND v.source_type='BASE'
                    AND p.state IN ('OPEN','REVIEWING','REOPENED') AND EXISTS (
                        SELECT FROM attendance_overtime_coverage ot
                        WHERE ot.issue_id=prior.id AND ot.match_id=reviewed.overtime_match_id
                          AND a.after_data->'values'->>'overtimeMatchId'=ot.match_id::text
                          AND a.after_data->'values'->>'overtimeCalculationIds'=ot.calculation_ids
                          AND a.after_data->'values'->>'overtimeDetailIds'=ot.detail_ids))
                OR (reviewed.resolution='ATTENDANCE_CORRECTION' AND v.code='LEAVE_ATTENDANCE_CONFLICT'
                    AND p.state IN ('OPEN','REVIEWING','REOPENED'))
                OR (reviewed.resolution IN ('ACKNOWLEDGED_NO_ACTION','ATTENDANCE_CORRECTION') AND v.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE')
                    AND p.state IN ('OPEN','REVIEWING','REOPENED')))
        )
    FROM (SELECT ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at',
        'leave_source_type','overtime_match_status','overtime_match_id'] AS fields) f
$$;

CREATE OR REPLACE FUNCTION protect_calculation_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.calculation_run_id IS NOT NULL AND (TG_OP='DELETE' OR to_jsonb(NEW) IS DISTINCT FROM to_jsonb(OLD)) THEN
        IF TG_OP='UPDATE' AND NEW.resolution IN ('ACCEPT_AS_INCOMPLETE','ACKNOWLEDGED_NO_ACTION','ATTENDANCE_CORRECTION','MATCHED_TO_OVERTIME')
            AND valid_attendance_review(OLD, NEW) THEN RETURN NEW; END IF;
        IF TG_OP='DELETE' OR NEW.state<>'RESOLVED' OR NEW.resolution<>'SOURCE_RESOLVED'
            OR (to_jsonb(NEW)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
                IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
            OR NOT (leave_conflict_removed(OLD,NEW.resolved_by_id)
                OR EXISTS(SELECT 1 FROM attendance_calculation_resolutions l JOIN current_attendance_calculations r ON r.id=l.run_id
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
