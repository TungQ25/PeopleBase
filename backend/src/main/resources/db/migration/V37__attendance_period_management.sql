-- S06 §23. V3 accepts module.action codes. Grants remain explicit.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.manage_period', 'Quản lý kỳ công', 'attendance', true),
    ('attendance.manage_period_protected', 'Quản lý kỳ công cho đối tượng được bảo vệ', 'attendance', true),
    ('attendance.finalize_period', 'Chốt kỳ công', 'attendance', true),
    ('attendance.finalize_period_protected', 'Chốt kỳ công cho đối tượng được bảo vệ', 'attendance', true),
    ('attendance.reopen_period', 'Mở lại kỳ công', 'attendance', true),
    ('attendance.reopen_period_protected', 'Mở lại kỳ công cho đối tượng được bảo vệ', 'attendance', true);

-- V7 protects publication and reopening. OPEN is initial only, even before first publication.
CREATE FUNCTION reject_attendance_period_reset() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'An attendance period cannot return to OPEN';
END $$;

CREATE TRIGGER attendance_period_no_reset
    BEFORE UPDATE ON attendance_periods
    FOR EACH ROW WHEN (OLD.state <> 'OPEN' AND NEW.state = 'OPEN')
    EXECUTE FUNCTION reject_attendance_period_reset();

-- V7 membership references legacy minute results. Pin complete immutable V32/V29 runs
-- instead, including days with no slots. Never reinterpret a run id as a V7 result id.
CREATE TABLE attendance_finalized_days (
    period_version_id bigint NOT NULL,
    period_id bigint NOT NULL,
    cycle_id bigint NOT NULL,
    employee_id bigint NOT NULL REFERENCES employees(id),
    work_date date NOT NULL,
    work_day daterange GENERATED ALWAYS AS (daterange(work_date,work_date+1,'[)')) STORED,
    schedule_id bigint NOT NULL,
    inclusion_id bigint NOT NULL,
    assignment_id bigint REFERENCES employee_schedule_assignments(id),
    correction_id bigint REFERENCES schedule_source_corrections(id),
    settings_id bigint NOT NULL REFERENCES organization_settings(id),
    base_run_id bigint,
    corrected_run_id bigint,
    must_be_sealed boolean GENERATED ALWAYS AS (true) STORED,
    PRIMARY KEY(period_version_id,employee_id,work_date),
    FOREIGN KEY(period_version_id,period_id) REFERENCES attendance_period_versions(id,period_id),
    FOREIGN KEY(period_version_id,must_be_sealed) REFERENCES attendance_period_versions(id,sealed)
        DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY(period_id,cycle_id) REFERENCES attendance_periods(id,cycle_id),
    FOREIGN KEY(inclusion_id,cycle_id,schedule_id,PERIOD work_day)
        REFERENCES attendance_cycle_schedules(id,cycle_id,schedule_id,PERIOD effective_period),
    FOREIGN KEY(base_run_id,employee_id,work_date) REFERENCES attendance_calculation_runs(id,employee_id,work_date),
    FOREIGN KEY(corrected_run_id,employee_id,work_date) REFERENCES schedule_source_reconciliations(id,employee_id,work_date),
    FOREIGN KEY(corrected_run_id,correction_id) REFERENCES schedule_source_reconciliations(id,correction_id),
    CHECK ((correction_id IS NULL AND corrected_run_id IS NULL AND assignment_id IS NOT NULL)
        OR (correction_id IS NOT NULL AND corrected_run_id IS NOT NULL AND base_run_id IS NULL))
);
CREATE INDEX attendance_finalized_day_period ON attendance_finalized_days(period_id,employee_id,work_date);
CREATE TRIGGER membership BEFORE INSERT OR UPDATE OR DELETE ON attendance_finalized_days
    FOR EACH ROW EXECUTE FUNCTION protect_attendance_version_membership();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON attendance_finalized_days
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION attendance_publication_sources(target bigint)
RETURNS TABLE(employee_id bigint, work_date date, schedule_id bigint, inclusion_id bigint,
              assignment_id bigint, correction_id bigint, settings_id bigint, base_run_id bigint, corrected_run_id bigint)
LANGUAGE sql STABLE AS $$
    WITH dates AS (
        SELECT p.start_date+n d, p.cycle_id FROM attendance_periods p
        CROSS JOIN LATERAL generate_series(0,p.end_date-p.start_date) n WHERE p.id=target
    ), sources AS (
        SELECT a.employee_id,d.d,d.cycle_id,a.schedule_id,a.id assignment_id,NULL::bigint correction_id
        FROM dates d JOIN employee_schedule_assignments a ON a.effective_period @> d.d
        WHERE NOT EXISTS(SELECT FROM current_schedule_source_corrections c
                         WHERE c.employee_id=a.employee_id AND c.work_date=d.d)
        UNION ALL
        SELECT c.employee_id,d.d,d.cycle_id,c.schedule_id,a.id,c.id
        FROM dates d JOIN current_schedule_source_corrections c ON c.work_date=d.d
        LEFT JOIN employee_schedule_assignments a ON a.employee_id=c.employee_id AND a.effective_period @> d.d
    )
    SELECT s.employee_id,s.d,s.schedule_id,i.id,s.assignment_id,s.correction_id,o.id,b.id,r.id
    FROM sources s JOIN attendance_cycle_schedules i ON i.cycle_id=s.cycle_id
        AND i.schedule_id=s.schedule_id AND i.effective_period @> s.d
    JOIN organization_settings o ON o.effective_period @> s.d
    LEFT JOIN current_attendance_calculations b ON b.employee_id=s.employee_id AND b.work_date=s.d
        AND b.schedule_id=s.schedule_id AND b.schedule_assignment_id=s.assignment_id AND b.organization_settings_id=o.id
    LEFT JOIN current_schedule_source_reconciliations r ON r.correction_id=s.correction_id
$$;

-- Recheck at COMMIT, after publication, including late source changes in the same transaction.
CREATE FUNCTION verify_attendance_publication() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT FROM attendance_finalized_days WHERE period_version_id=NEW.id)
       AND NOT EXISTS (SELECT FROM audit_logs WHERE entity_type='AttendancePeriod' AND entity_id=NEW.period_id
           AND action='ATTENDANCE_PERIOD_REVIEW_STARTED' AND after_data->'values'->>'periodVersionId'=NEW.id::text)
    THEN RETURN NEW; END IF; -- pre-existing V7-only publications
    IF NOT EXISTS (
        SELECT FROM attendance_periods p JOIN audit_logs a ON a.entity_id=p.id AND a.entity_type='AttendancePeriod'
        WHERE p.id=NEW.period_id AND p.state='FINALIZED' AND p.current_finalized_version_no=NEW.version_no
          AND a.action='ATTENDANCE_PERIOD_FINALIZED' AND a.actor_id=NEW.finalized_by_id
          AND a.after_data->'values'->>'periodVersionId'=NEW.id::text
          AND a.after_data->'values'->>'employeeDayCount'=(SELECT count(*)::text FROM attendance_finalized_days
              WHERE period_version_id=NEW.id) AND btrim(a.reason)<>'')
       OR NOT EXISTS (SELECT FROM attendance_finalized_days WHERE period_version_id=NEW.id)
       OR EXISTS (SELECT FROM attendance_version_results WHERE period_version_id=NEW.id)
       OR EXISTS (SELECT FROM attendance_issues WHERE period_id=NEW.period_id AND state='OPEN' AND blocking)
       OR EXISTS (SELECT FROM overtime_period_blockers WHERE period_id=NEW.period_id)
       OR EXISTS (SELECT FROM payroll_periods w JOIN attendance_periods p ON w.period_span && p.period_span
                  WHERE p.id=NEW.period_id AND (w.status<>'OPEN' OR EXISTS(
                      SELECT FROM payroll_source_snapshots x WHERE x.period_id=w.id AND x.sealed)))
    THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Attendance publication requires current evidence and audit'; END IF;
    IF EXISTS (
        WITH stored AS (SELECT employee_id,work_date,schedule_id,inclusion_id,assignment_id,correction_id,
                        settings_id,base_run_id,corrected_run_id FROM attendance_finalized_days WHERE period_version_id=NEW.id),
        live AS (SELECT * FROM attendance_publication_sources(NEW.period_id))
        (SELECT * FROM stored EXCEPT ALL SELECT * FROM live)
        UNION ALL
        (SELECT * FROM live EXCEPT ALL SELECT * FROM stored)
    ) OR EXISTS (
        SELECT FROM attendance_finalized_days d JOIN organization_settings o ON o.id=d.settings_id
        WHERE d.period_version_id=NEW.id AND d.base_run_id IS NULL AND d.corrected_run_id IS NULL
          AND (EXISTS(SELECT FROM work_schedule_days w WHERE w.schedule_id=d.schedule_id
                      AND w.weekday=extract(isodow FROM d.work_date))
            OR EXISTS(SELECT FROM scheduled_shifts s WHERE s.employee_id=d.employee_id AND s.work_date=d.work_date)
            OR EXISTS(SELECT FROM attendance_day_inputs(d.employee_id,d.work_date,o.business_timezone)))
    ) THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Incomplete or stale attendance publication'; END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER attendance_publication_complete AFTER UPDATE ON attendance_period_versions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.sealed AND NOT OLD.sealed)
    EXECUTE FUNCTION verify_attendance_publication();
