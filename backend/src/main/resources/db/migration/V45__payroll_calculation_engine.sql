-- M01 records calculation evidence. Period execution, review and approval belong to M02.
-- Existing V11 Work Credit and sealed V44 payloads are preserved without conversion.
CREATE TABLE payroll_calculation_receipts (
    run_id bigint PRIMARY KEY,
    period_id bigint NOT NULL,
    snapshot_id bigint NOT NULL REFERENCES payroll_snapshot_manifests(snapshot_id),
    engine_version varchar(100) NOT NULL CHECK (btrim(engine_version)<>''),
    fingerprint bytea NOT NULL CHECK (octet_length(fingerprint)=32),
    employee_count integer NOT NULL CHECK (employee_count>0),
    credit_count integer NOT NULL CHECK (credit_count>=0),
    item_count integer NOT NULL CHECK (item_count>0),
    FOREIGN KEY(run_id,period_id,snapshot_id) REFERENCES payroll_runs(id,period_id,snapshot_id)
);
CREATE TRIGGER payroll_calculation_receipt_history BEFORE UPDATE OR DELETE ON payroll_calculation_receipts
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER payroll_calculation_receipt_no_truncate BEFORE TRUNCATE ON payroll_calculation_receipts
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- V11 uses legacy attendance_results and belongs to pre-seal capture. V37 result
-- identities cannot be inserted into those FKs. Keep that history and use Run-owned
-- allocations for modern sealed manifests, including a positive HOLIDAY credit.
ALTER TABLE payroll_snapshot_attendance_days ADD CONSTRAINT uk_payroll_snapshot_day_version
    UNIQUE(snapshot_id,employee_id,work_date,period_version_id);
CREATE TABLE payroll_run_work_credits (
    run_id bigint NOT NULL,
    period_id bigint NOT NULL,
    snapshot_id bigint NOT NULL,
    employee_id bigint NOT NULL REFERENCES employees(id),
    work_date date NOT NULL CHECK (isfinite(work_date)),
    work_day daterange GENERATED ALWAYS AS (daterange(work_date,work_date,'[]')) STORED,
    slot varchar(20) NOT NULL CHECK (slot IN ('MORNING_SHIFT','AFTERNOON_SHIFT')),
    schedule_id bigint NOT NULL REFERENCES work_schedules(id),
    shift_id bigint NOT NULL,
    shift_revision_id bigint NOT NULL,
    calendar_day_id bigint,
    standard_minutes smallint NOT NULL CHECK (standard_minutes BETWEEN 1 AND 1440),
    payable_normal_minutes smallint NOT NULL CHECK (payable_normal_minutes BETWEEN 0 AND standard_minutes),
    reason_code varchar(30) NOT NULL CHECK (reason_code IN ('ATTENDED','ABSENT','ANNUAL_LEAVE',
        'COMPENSATORY_LEAVE','UNPAID_LEAVE','ACCEPTED_INCOMPLETE','HOLIDAY','NOT_REQUIRED')),
    period_version_id bigint,
    base_result_id bigint REFERENCES attendance_calculation_results(id),
    corrected_result_id bigint REFERENCES schedule_source_reconciliation_results(id),
    work_credit_decision_id bigint REFERENCES payroll_work_credit_decisions(id),
    leave_reference_id bigint REFERENCES payroll_source_references(id),
    active_status_period_id bigint,
    required_status varchar(30) GENERATED ALWAYS AS ('ACTIVE'::varchar(30)) STORED,
    PRIMARY KEY(run_id,employee_id,work_date,slot),
    FOREIGN KEY(run_id,period_id,snapshot_id) REFERENCES payroll_runs(id,period_id,snapshot_id),
    FOREIGN KEY(snapshot_id,employee_id,work_date,period_version_id)
        REFERENCES payroll_snapshot_attendance_days(snapshot_id,employee_id,work_date,period_version_id),
    FOREIGN KEY(period_id, PERIOD work_day) REFERENCES payroll_periods(id, PERIOD period_span),
    FOREIGN KEY(shift_revision_id,shift_id, PERIOD work_day)
        REFERENCES shift_revisions(id,shift_id, PERIOD effective_period),
    FOREIGN KEY(calendar_day_id,work_date) REFERENCES work_calendar_days(id,calendar_date),
    FOREIGN KEY(active_status_period_id,employee_id,required_status, PERIOD work_day)
        REFERENCES employee_status_periods(id,employee_id,status, PERIOD effective_period),
    CHECK (payable_normal_minutes=0 OR reason_code IN ('ATTENDED','ANNUAL_LEAVE',
        'COMPENSATORY_LEAVE','ACCEPTED_INCOMPLETE','HOLIDAY')),
    CHECK (reason_code<>'HOLIDAY' OR calendar_day_id IS NOT NULL),
    CHECK ((reason_code='NOT_REQUIRED' AND payable_normal_minutes=0 AND num_nonnulls(period_version_id,
        base_result_id,corrected_result_id,work_credit_decision_id,leave_reference_id,active_status_period_id)=0)
        OR (reason_code<>'NOT_REQUIRED' AND period_version_id IS NOT NULL AND active_status_period_id IS NOT NULL
            AND num_nonnulls(base_result_id,corrected_result_id)=1)),
    CHECK ((reason_code='ACCEPTED_INCOMPLETE')=(work_credit_decision_id IS NOT NULL)),
    CHECK ((reason_code IN ('ANNUAL_LEAVE','COMPENSATORY_LEAVE','UNPAID_LEAVE'))=(leave_reference_id IS NOT NULL))
);

CREATE FUNCTION check_payroll_run_credit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    payload jsonb;
BEGIN
    SELECT convert_from(m.source_bytes,'UTF8')::jsonb INTO payload
        FROM payroll_runs r JOIN payroll_periods p ON p.id=r.period_id
        JOIN payroll_snapshot_manifests m ON m.snapshot_id=r.snapshot_id
        WHERE r.id=NEW.run_id AND r.status='CALCULATED' AND p.status='INPUT_LOCKED'
            AND p.input_snapshot_id=r.snapshot_id
            AND NOT EXISTS(SELECT FROM payroll_calculation_receipts c WHERE c.run_id=r.id);
    IF NOT FOUND OR NOT EXISTS (
        SELECT FROM jsonb_array_elements(payload->'work') e,
            jsonb_array_elements(e->'days') d, jsonb_array_elements(d->'allocations') a
        LEFT JOIN payroll_source_references l ON l.id=NEW.leave_reference_id
        WHERE (e->>'employeeId')::bigint=NEW.employee_id
            AND (d->'schedule'->>'date')::date=NEW.work_date AND a->'slot'->>'slot'=NEW.slot
            AND (d->'schedule'->>'scheduleId')::bigint=NEW.schedule_id
            AND (d->'schedule'->>'calendarId')::bigint IS NOT DISTINCT FROM NEW.calendar_day_id
            AND (a->'slot'->>'shiftId')::bigint=NEW.shift_id
            AND (a->'slot'->>'revisionId')::bigint=NEW.shift_revision_id
            AND (a->>'standardMinutes')::integer=NEW.standard_minutes
            AND (a->>'payableMinutes')::integer=NEW.payable_normal_minutes AND a->>'reason'=NEW.reason_code
            AND (d->'finalized'->>'periodVersionId')::bigint IS NOT DISTINCT FROM NEW.period_version_id
            AND (a->'evidence'->'decision'->>'id')::bigint IS NOT DISTINCT FROM NEW.work_credit_decision_id
            AND (CASE WHEN d->>'origin'='BASE' THEN (a->'evidence'->'attendance'->>'resultId')::bigint END)
                IS NOT DISTINCT FROM NEW.base_result_id
            AND (CASE WHEN d->>'origin'='CORRECTED' THEN (a->'evidence'->'attendance'->>'resultId')::bigint END)
                IS NOT DISTINCT FROM NEW.corrected_result_id
            AND (NEW.leave_reference_id IS NULL OR (l.snapshot_id=NEW.snapshot_id AND l.employee_id=NEW.employee_id
                AND l.work_date=NEW.work_date AND l.slot=NEW.slot AND l.source_kind='LEAVE'
                AND l.leave_request_id=(a->'evidence'->'leave'->>'requestId')::bigint
                AND l.leave_type_code=NEW.reason_code))
            AND NEW.active_status_period_id IS NOT DISTINCT FROM
                (SELECT (x->>'statusPeriodId')::bigint FROM jsonb_array_elements(payload->'employees') x
                 WHERE (x->>'employeeId')::bigint=NEW.employee_id AND (x->>'date')::date=NEW.work_date)
    ) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Work Credit differs from the sealed V37 manifest';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER payroll_run_credit_source BEFORE INSERT ON payroll_run_work_credits
    FOR EACH ROW EXECUTE FUNCTION check_payroll_run_credit();
CREATE TRIGGER payroll_run_credit_membership BEFORE INSERT ON payroll_run_work_credits
    FOR EACH ROW EXECUTE FUNCTION protect_payroll_run_content();
CREATE TRIGGER payroll_run_credit_history BEFORE UPDATE OR DELETE ON payroll_run_work_credits
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER payroll_run_credit_no_truncate BEFORE TRUNCATE ON payroll_run_work_credits
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
