INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.edit_manual_log','Sửa MANUAL Attendance Log','attendance',true),
    ('attendance.edit_manual_log_protected','Sửa MANUAL log cho đối tượng được bảo vệ','attendance',true),
    ('attendance.void_manual_log','VOID MANUAL Attendance Log','attendance',true),
    ('attendance.void_manual_log_protected','VOID MANUAL log cho đối tượng được bảo vệ','attendance',true);

ALTER TABLE attendance_log_revisions ADD CONSTRAINT uk_manual_command_revision UNIQUE(id,log_id,revision_no);
CREATE TABLE attendance_manual_revision_commands (
    revision_id BIGINT PRIMARY KEY,
    log_id BIGINT NOT NULL, employee_id BIGINT NOT NULL,
    revision_no INTEGER NOT NULL, expected_revision_no INTEGER NOT NULL CHECK(expected_revision_no>=0),
    idempotency_key VARCHAR(150) NOT NULL UNIQUE CHECK(btrim(idempotency_key)<>''),
    action VARCHAR(4) NOT NULL CHECK(action IN ('EDIT','VOID')),
    previous_event_at TIMESTAMPTZ NOT NULL CHECK(isfinite(previous_event_at)),
    from_work_date DATE NOT NULL CHECK(isfinite(from_work_date)),
    work_date DATE NOT NULL CHECK(isfinite(work_date)),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(revision_id,employee_id),
    CHECK(revision_no=expected_revision_no+1),
    FOREIGN KEY(revision_id,log_id,revision_no) REFERENCES attendance_log_revisions(id,log_id,revision_no),
    FOREIGN KEY(log_id,employee_id) REFERENCES attendance_logs(id,employee_id)
);
CREATE INDEX idx_manual_revision_log ON attendance_manual_revision_commands(log_id);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON attendance_manual_revision_commands FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON attendance_manual_revision_commands FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE TABLE attendance_manual_revision_days (
    revision_id BIGINT NOT NULL, employee_id BIGINT NOT NULL,
    work_date DATE NOT NULL CHECK(isfinite(work_date)),
    work_day DATERANGE GENERATED ALWAYS AS (daterange(work_date,work_date+1,'[)')) STORED,
    organization_settings_id BIGINT NOT NULL, business_timezone VARCHAR(80) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK(status IN ('CALCULATED','PENDING_SHIFT_END','PENDING_SOURCE')),
    source_type VARCHAR(10) NOT NULL CHECK(source_type IN ('BASE','CORRECTED')),
    base_run_id BIGINT, reconciliation_run_id BIGINT, correction_id BIGINT,
    pending_code VARCHAR(80), pending_issue_id BIGINT UNIQUE,
    PRIMARY KEY(revision_id,work_date),
    FOREIGN KEY(revision_id,employee_id) REFERENCES attendance_manual_revision_commands(revision_id,employee_id),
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
CREATE INDEX idx_manual_revision_day ON attendance_manual_revision_days(employee_id,work_date);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON attendance_manual_revision_days FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON attendance_manual_revision_days FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- Include every historical calculation membership: a later revision must invalidate and
-- recalculate earlier OUT_OF_DAY/VOIDED lineage as well as its immediately previous day.
CREATE FUNCTION attendance_manual_revision_required_days(target_log BIGINT,old_day DATE,new_day DATE)
RETURNS TABLE(work_date DATE) LANGUAGE sql STABLE AS $$
    SELECT old_day UNION SELECT new_day
    UNION SELECT r.work_date FROM attendance_manual_log_receipts r WHERE r.log_id=target_log
    UNION SELECT s.work_date FROM attendance_log_matches m JOIN scheduled_shifts s ON s.id=m.scheduled_shift_id WHERE m.log_id=target_log
    UNION SELECT r.work_date FROM attendance_calculation_matches m JOIN attendance_calculation_runs r ON r.id=m.run_id WHERE m.log_id=target_log
    UNION SELECT r.work_date FROM schedule_source_reconciliation_matches m JOIN schedule_source_reconciliations r ON r.id=m.run_id WHERE m.log_id=target_log
    UNION SELECT d.work_date FROM attendance_manual_revision_days d JOIN attendance_manual_revision_commands c ON c.revision_id=d.revision_id WHERE c.log_id=target_log
$$;

CREATE OR REPLACE FUNCTION manual_pending_issue_for_day(issue BIGINT,target BIGINT,day DATE) RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
    SELECT EXISTS(SELECT 1 FROM attendance_manual_log_receipts r WHERE r.pending_issue_id=issue AND r.employee_id=target AND r.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_manual_revision_days d WHERE d.pending_issue_id=issue AND d.employee_id=target AND d.work_date=day)
$$;
CREATE OR REPLACE FUNCTION assert_manual_pending_issue() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.code='ATTENDANCE_CALCULATION_PENDING'
        AND NOT EXISTS(SELECT 1 FROM attendance_manual_log_receipts r WHERE r.pending_issue_id=NEW.id AND r.log_id=NEW.log_id AND r.employee_id=NEW.employee_id AND r.status='PENDING_SOURCE')
        AND NOT EXISTS(SELECT 1 FROM attendance_manual_revision_days d JOIN attendance_manual_revision_commands c ON c.revision_id=d.revision_id
            WHERE d.pending_issue_id=NEW.id AND c.log_id=NEW.log_id AND d.employee_id=NEW.employee_id AND d.status='PENDING_SOURCE')
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_PENDING_ISSUE_REQUIRES_RECEIPT';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION assert_manual_revision_command() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE v attendance_log_revisions; l attendance_logs; prior_at TIMESTAMPTZ; prior_void BOOLEAN;
BEGIN
    SELECT * INTO STRICT v FROM attendance_log_revisions WHERE id=NEW.revision_id;
    SELECT * INTO STRICT l FROM attendance_logs WHERE id=NEW.log_id;
    IF NEW.expected_revision_no=0 THEN prior_at:=l.event_at; prior_void:=false;
    ELSE SELECT event_at,is_voided INTO STRICT prior_at,prior_void FROM attendance_log_revisions WHERE log_id=NEW.log_id AND revision_no=NEW.expected_revision_no; END IF;
    IF l.source<>'MANUAL' OR l.missing_request_id IS NOT NULL OR prior_void
        OR prior_at<>NEW.previous_event_at OR v.is_voided<>(NEW.action='VOID')
        OR (NEW.action='VOID' AND (v.event_at<>prior_at OR NEW.work_date<>NEW.from_work_date))
        OR NOT EXISTS(SELECT 1 FROM attendance_manual_revision_days d WHERE d.revision_id=v.id AND d.work_date=NEW.from_work_date
            AND prior_at>=d.work_date::TIMESTAMP AT TIME ZONE d.business_timezone AND prior_at<(d.work_date+1)::TIMESTAMP AT TIME ZONE d.business_timezone)
        OR NOT EXISTS(SELECT 1 FROM attendance_manual_revision_days d WHERE d.revision_id=v.id AND d.work_date=NEW.work_date
            AND v.event_at>=d.work_date::TIMESTAMP AT TIME ZONE d.business_timezone AND v.event_at<(d.work_date+1)::TIMESTAMP AT TIME ZONE d.business_timezone)
        OR EXISTS(SELECT work_date FROM attendance_manual_revision_required_days(NEW.log_id,NEW.from_work_date,NEW.work_date)
            EXCEPT SELECT work_date FROM attendance_manual_revision_days WHERE revision_id=v.id)
        OR NOT EXISTS(SELECT 1 FROM audit_logs a WHERE a.entity_type='AttendanceLogRevision' AND a.entity_id=v.id AND a.actor_id=v.actor_id AND a.reason=v.reason
            AND a.action=CASE WHEN NEW.action='VOID' THEN 'ATTENDANCE_MANUAL_LOG_VOIDED' ELSE 'ATTENDANCE_MANUAL_LOG_REVISED' END
            AND (a.before_data->'values'->>'eventAt')::TIMESTAMPTZ=prior_at AND (a.after_data->'values'->>'eventAt')::TIMESTAMPTZ=v.event_at
            AND a.before_data->'values'->>'revisionNo'=NEW.expected_revision_no::TEXT AND a.after_data->'values'->>'revisionNo'=v.revision_no::TEXT
            AND a.before_data->'values'->>'voided'='false' AND a.after_data->'values'->>'voided'=v.is_voided::TEXT)
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_REVISION_COMMAND_INCOMPLETE';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER manual_revision_command_complete AFTER INSERT ON attendance_manual_revision_commands
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_manual_revision_command();

CREATE FUNCTION assert_manual_revision_day() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE v attendance_log_revisions;
BEGIN
    SELECT r.* INTO STRICT v FROM attendance_log_revisions r WHERE r.id=NEW.revision_id;
    IF (NEW.status='CALCULATED' AND NEW.source_type='BASE' AND NOT EXISTS(SELECT 1 FROM current_attendance_calculations r
            JOIN attendance_calculation_matches m ON m.run_id=r.id WHERE r.id=NEW.base_run_id AND r.actor_id=v.actor_id AND m.log_id=v.log_id AND m.log_revision_id=v.id))
        OR (NEW.status='CALCULATED' AND NEW.source_type='CORRECTED' AND NOT EXISTS(SELECT 1 FROM current_schedule_source_reconciliations r
            JOIN schedule_source_reconciliation_matches m ON m.run_id=r.id WHERE r.id=NEW.reconciliation_run_id AND r.actor_id=v.actor_id AND m.log_id=v.log_id AND m.log_revision_id=v.id))
        OR (NEW.status='PENDING_SOURCE' AND NOT EXISTS(SELECT 1 FROM attendance_issues i WHERE i.id=NEW.pending_issue_id
            AND i.employee_id=NEW.employee_id AND i.log_id=v.log_id AND i.code='ATTENDANCE_CALCULATION_PENDING' AND i.state='OPEN' AND i.blocking AND i.created_by_id=v.actor_id))
        THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='MANUAL_REVISION_DAY_INVALID';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER manual_revision_day_complete AFTER INSERT ON attendance_manual_revision_days
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_manual_revision_day();

CREATE OR REPLACE FUNCTION attendance_day_inputs(target BIGINT,day DATE,zone TEXT)
RETURNS TABLE(log_id BIGINT,log_revision_id BIGINT,event_type VARCHAR,event_at TIMESTAMPTZ,voided BOOLEAN,excluded BOOLEAN)
LANGUAGE sql STABLE AS $$
    SELECT l.id,r.id,l.event_type,coalesce(r.event_at,l.event_at),coalesce(r.is_voided,false),
        EXISTS(SELECT 1 FROM attendance_issues i WHERE i.log_id=l.id AND i.state='RESOLVED' AND i.resolution='ATTENDANCE_CORRECTION')
    FROM attendance_logs l LEFT JOIN LATERAL(SELECT * FROM attendance_log_revisions v WHERE v.log_id=l.id ORDER BY revision_no DESC LIMIT 1) r ON true
    WHERE l.employee_id=target AND (
        (coalesce(r.event_at,l.event_at)>=day::TIMESTAMP AT TIME ZONE zone AND coalesce(r.event_at,l.event_at)<(day+1)::TIMESTAMP AT TIME ZONE zone)
        OR EXISTS(SELECT 1 FROM attendance_manual_log_receipts receipt WHERE receipt.log_id=l.id AND receipt.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_manual_revision_commands c WHERE c.log_id=l.id AND day IN (c.from_work_date,c.work_date))
        OR EXISTS(SELECT 1 FROM attendance_manual_revision_commands c JOIN attendance_manual_revision_days d ON d.revision_id=c.revision_id WHERE c.log_id=l.id AND d.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_log_matches m JOIN scheduled_shifts s ON s.id=m.scheduled_shift_id WHERE m.log_id=l.id AND s.work_date=day)
        OR EXISTS(SELECT 1 FROM attendance_calculation_matches m JOIN attendance_calculation_runs old_run ON old_run.id=m.run_id WHERE m.log_id=l.id AND old_run.work_date=day)
        OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_matches m JOIN schedule_source_reconciliations old_run ON old_run.id=m.run_id WHERE m.log_id=l.id AND old_run.work_date=day))
    ORDER BY l.id
$$;
