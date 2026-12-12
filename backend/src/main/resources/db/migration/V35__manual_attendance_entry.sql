INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.manual_entry','Tạo Authorized Manual Attendance Log','attendance',true),
    ('attendance.manual_entry_protected','Tạo MANUAL log cho đối tượng được bảo vệ','attendance',true);

ALTER TABLE attendance_issues DROP CONSTRAINT attendance_issues_code_check;
ALTER TABLE attendance_issues ADD CONSTRAINT attendance_issues_code_check CHECK(code IN (
    'INCOMPLETE','PENDING_MISSING_ATTENDANCE','LEAVE_ATTENDANCE_CONFLICT','UNMATCHED','UNSCHEDULED_ATTENDANCE',
    'ATTENDANCE_CYCLE_CONFIGURATION_ISSUE','PENDING_CORRECTION','ATTENDANCE_CALCULATION_PENDING'));
ALTER TABLE attendance_issues ADD CONSTRAINT ck_manual_pending_log CHECK(code<>'ATTENDANCE_CALCULATION_PENDING' OR log_id IS NOT NULL);

-- Immutable creation outcome, not an effective log or mutable retry status.
CREATE TABLE attendance_manual_log_receipts (
    log_id BIGINT PRIMARY KEY,
    employee_id BIGINT NOT NULL,
    work_date DATE NOT NULL CHECK(isfinite(work_date)),
    work_day DATERANGE GENERATED ALWAYS AS (daterange(work_date,work_date+1,'[)')) STORED,
    organization_settings_id BIGINT NOT NULL, business_timezone VARCHAR(80) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK(status IN ('CALCULATED','PENDING_SHIFT_END','PENDING_SOURCE')),
    source_type VARCHAR(10) NOT NULL CHECK(source_type IN ('BASE','CORRECTED')),
    base_run_id BIGINT, reconciliation_run_id BIGINT, correction_id BIGINT,
    pending_code VARCHAR(80), pending_issue_id BIGINT UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY(log_id,employee_id) REFERENCES attendance_logs(id,employee_id),
    FOREIGN KEY(organization_settings_id,business_timezone,PERIOD work_day) REFERENCES organization_settings(id,business_timezone,PERIOD effective_period),
    FOREIGN KEY(base_run_id,employee_id,work_date) REFERENCES attendance_calculation_runs(id,employee_id,work_date),
    FOREIGN KEY(reconciliation_run_id,employee_id,work_date) REFERENCES schedule_source_reconciliations(id,employee_id,work_date),
    FOREIGN KEY(reconciliation_run_id,correction_id) REFERENCES schedule_source_reconciliations(id,correction_id),
    FOREIGN KEY(correction_id,employee_id,work_date) REFERENCES schedule_source_corrections(id,employee_id,work_date),
    FOREIGN KEY(pending_issue_id,employee_id) REFERENCES attendance_issues(id,employee_id),
    CHECK((source_type='BASE' AND correction_id IS NULL AND reconciliation_run_id IS NULL)
        OR (source_type='CORRECTED' AND correction_id IS NOT NULL AND base_run_id IS NULL)),
    CHECK((status='CALCULATED' AND num_nonnulls(base_run_id,reconciliation_run_id)=1)
        OR (status<>'CALCULATED' AND base_run_id IS NULL AND reconciliation_run_id IS NULL)),
    CHECK((status='PENDING_SOURCE' AND pending_issue_id IS NOT NULL AND pending_code IS NOT NULL AND btrim(pending_code)<>'')
        OR (status<>'PENDING_SOURCE' AND pending_issue_id IS NULL AND pending_code IS NULL))
);
CREATE INDEX idx_manual_receipt_day ON attendance_manual_log_receipts(employee_id,work_date);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON attendance_manual_log_receipts FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON attendance_manual_log_receipts FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION assert_manual_log_receipt() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE l attendance_logs;
BEGIN
    SELECT * INTO STRICT l FROM attendance_logs WHERE id=NEW.log_id;
    IF l.source<>'MANUAL' OR l.missing_request_id IS NOT NULL
        OR l.event_at<NEW.work_date::TIMESTAMP AT TIME ZONE NEW.business_timezone
        OR l.event_at>=(NEW.work_date+1)::TIMESTAMP AT TIME ZONE NEW.business_timezone
        OR NOT EXISTS(SELECT 1 FROM audit_logs a WHERE a.action='ATTENDANCE_MANUAL_LOG_CREATED' AND a.entity_type='AttendanceLog'
            AND a.entity_id=l.id AND a.actor_id=l.actor_id AND a.reason=l.reason
            AND a.after_data->'values'->>'workDate'=to_char(NEW.work_date,'YYYY-MM-DD'))
        OR (NEW.status='CALCULATED' AND NEW.source_type='BASE' AND NOT EXISTS(
            SELECT 1 FROM current_attendance_calculations c WHERE c.id=NEW.base_run_id AND c.actor_id=l.actor_id))
        OR (NEW.status='CALCULATED' AND NEW.source_type='CORRECTED' AND NOT EXISTS(
            SELECT 1 FROM current_schedule_source_reconciliations c WHERE c.id=NEW.reconciliation_run_id AND c.actor_id=l.actor_id))
        OR (NEW.status='PENDING_SOURCE' AND NOT EXISTS(SELECT 1 FROM attendance_issues i WHERE i.id=NEW.pending_issue_id
            AND i.employee_id=l.employee_id AND i.log_id=l.id AND i.code='ATTENDANCE_CALCULATION_PENDING'
            AND i.state='OPEN' AND i.blocking AND i.created_by_id=l.actor_id))
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_ATTENDANCE_RECEIPT_INVALID';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER manual_log_receipt_complete AFTER INSERT ON attendance_manual_log_receipts
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_manual_log_receipt();

CREATE FUNCTION manual_pending_issue_for_day(issue BIGINT,target BIGINT,day DATE) RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
    SELECT EXISTS(SELECT 1 FROM attendance_manual_log_receipts r WHERE r.pending_issue_id=issue AND r.employee_id=target AND r.work_date=day)
$$;
CREATE FUNCTION assert_manual_pending_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.code='ATTENDANCE_CALCULATION_PENDING' AND NOT EXISTS(SELECT 1 FROM attendance_manual_log_receipts r
        WHERE r.pending_issue_id=NEW.id AND r.log_id=NEW.log_id AND r.employee_id=NEW.employee_id AND r.status='PENDING_SOURCE')
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_PENDING_ISSUE_REQUIRES_RECEIPT';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER manual_pending_issue_complete AFTER INSERT ON attendance_issues
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_manual_pending_issue();

CREATE FUNCTION protect_manual_pending_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.code='ATTENDANCE_CALCULATION_PENDING' AND (TG_OP='DELETE' OR to_jsonb(NEW) IS DISTINCT FROM to_jsonb(OLD)) THEN
        IF TG_OP='DELETE' OR NEW.state<>'RESOLVED' OR NEW.resolution<>'SOURCE_RESOLVED'
            OR (to_jsonb(NEW)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
                IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['state','resolution','resolution_reason','resolved_by_id','resolved_at','leave_source_type','overtime_match_status'])
            OR NOT (EXISTS(SELECT 1 FROM attendance_calculation_resolutions v JOIN current_attendance_calculations r ON r.id=v.run_id
                    WHERE v.issue_id=OLD.id AND manual_pending_issue_for_day(OLD.id,r.employee_id,r.work_date) AND r.actor_id=NEW.resolved_by_id)
                OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_resolutions v JOIN current_schedule_source_reconciliations r ON r.id=v.run_id
                    WHERE v.issue_id=OLD.id AND manual_pending_issue_for_day(OLD.id,r.employee_id,r.work_date) AND r.actor_id=NEW.resolved_by_id))
            THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_PENDING_ISSUE_REQUIRES_REAL_CALCULATION';
        END IF;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF; RETURN NEW;
END $$;
CREATE TRIGGER manual_pending_issue_guard BEFORE UPDATE OR DELETE ON attendance_issues FOR EACH ROW EXECUTE FUNCTION protect_manual_pending_issue();

CREATE OR REPLACE FUNCTION attendance_day_inputs(target BIGINT,day DATE,zone TEXT)
RETURNS TABLE(log_id BIGINT,log_revision_id BIGINT,event_type VARCHAR,event_at TIMESTAMPTZ,voided BOOLEAN,excluded BOOLEAN)
LANGUAGE sql STABLE AS $$
    SELECT l.id,r.id,l.event_type,coalesce(r.event_at,l.event_at),coalesce(r.is_voided,false),
        EXISTS(SELECT 1 FROM attendance_issues i WHERE i.log_id=l.id AND i.state='RESOLVED' AND i.resolution='ATTENDANCE_CORRECTION')
    FROM attendance_logs l LEFT JOIN LATERAL(SELECT * FROM attendance_log_revisions v WHERE v.log_id=l.id ORDER BY revision_no DESC LIMIT 1) r ON true
    WHERE l.employee_id=target AND (
        (coalesce(r.event_at,l.event_at)>=day::TIMESTAMP AT TIME ZONE zone AND coalesce(r.event_at,l.event_at)<(day+1)::TIMESTAMP AT TIME ZONE zone)
        OR EXISTS(SELECT 1 FROM attendance_manual_log_receipts receipt WHERE receipt.log_id=l.id AND receipt.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_log_matches m JOIN scheduled_shifts s ON s.id=m.scheduled_shift_id WHERE m.log_id=l.id AND s.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_calculation_matches m JOIN attendance_calculation_runs old_run ON old_run.id=m.run_id WHERE m.log_id=l.id AND old_run.work_date=day)
        OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_matches m JOIN schedule_source_reconciliations old_run ON old_run.id=m.run_id WHERE m.log_id=l.id AND old_run.work_date=day))
    ORDER BY l.id
$$;

CREATE OR REPLACE FUNCTION assert_calculation_issue_resolution() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM attendance_issues i JOIN current_attendance_calculations r ON r.id=NEW.run_id
        WHERE i.id=NEW.issue_id AND i.employee_id=r.employee_id AND i.state='RESOLVED' AND i.resolution='SOURCE_RESOLVED' AND i.resolved_by_id=r.actor_id
            AND (EXISTS(SELECT 1 FROM attendance_calculation_runs prior_source WHERE prior_source.id=i.calculation_run_id AND prior_source.work_date=r.work_date AND prior_source.id<>r.id)
                OR EXISTS(SELECT 1 FROM attendance_results prior_source JOIN attendance_calculation_results n ON n.scheduled_shift_id=prior_source.scheduled_shift_id WHERE prior_source.id=i.result_id AND n.run_id=r.id)
                OR (manual_pending_issue_for_day(i.id,r.employee_id,r.work_date) AND EXISTS(SELECT 1 FROM attendance_calculation_matches m WHERE m.run_id=r.id AND m.log_id=i.log_id))
                OR (i.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE') AND EXISTS(SELECT 1 FROM attendance_calculation_matches m WHERE m.run_id=r.id AND m.log_id=i.log_id))))
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='ATTENDANCE_CALCULATION_RESOLUTION_INCOMPLETE';
    END IF;
    RETURN NEW;
END $$;


CREATE OR REPLACE FUNCTION assert_schedule_reconciliation_resolution() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM attendance_issues i JOIN schedule_source_reconciliations r ON r.id=NEW.run_id
        WHERE i.id=NEW.issue_id AND i.employee_id=r.employee_id AND i.state='RESOLVED'
        AND i.resolution='SOURCE_RESOLVED' AND i.resolved_by_id=r.actor_id
        AND (EXISTS(SELECT 1 FROM schedule_source_reconciliations old_run WHERE old_run.id=i.source_reconciliation_run_id
                AND old_run.employee_id=r.employee_id AND old_run.work_date=r.work_date AND old_run.id<>r.id)
            OR EXISTS(SELECT 1 FROM attendance_calculation_runs old_run JOIN schedule_source_invalidations v ON v.calculation_run_id=old_run.id
                WHERE old_run.id=i.calculation_run_id AND old_run.employee_id=r.employee_id AND old_run.work_date=r.work_date)
            OR EXISTS(SELECT 1 FROM schedule_source_invalidations v WHERE v.issue_id=i.id AND v.work_date=r.work_date)
            OR (i.code='INCOMPLETE' AND EXISTS(SELECT 1 FROM schedule_source_invalidations v
                WHERE v.result_id=i.result_id AND v.employee_id=r.employee_id AND v.work_date=r.work_date))
            OR (manual_pending_issue_for_day(i.id,r.employee_id,r.work_date) AND EXISTS(SELECT 1 FROM schedule_source_reconciliation_matches m WHERE m.run_id=r.id AND m.log_id=i.log_id))
            OR (i.code IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE') AND EXISTS(SELECT 1 FROM schedule_source_reconciliation_matches m
                WHERE m.run_id=r.id AND m.log_id=i.log_id)))) THEN
        RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='SCHEDULE_RECONCILIATION_RESOLUTION_INCOMPLETE';
    END IF;
    RETURN NEW;
END $$;
