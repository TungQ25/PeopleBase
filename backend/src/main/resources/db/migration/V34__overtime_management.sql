-- S07: no automatic grants. V9 owns the approved policy inputs and temporal FKs.
INSERT INTO permissions(code,name,module,active) VALUES
    ('overtime.manage_policy','Quản lý chính sách làm thêm giờ','overtime',true);

CREATE TABLE overtime_policy_commands (
    request_key uuid PRIMARY KEY,
    actor_id bigint NOT NULL REFERENCES user_accounts(id),
    policy_id bigint NOT NULL REFERENCES overtime_policies(id),
    operation varchar(10) NOT NULL CHECK (operation IN ('PUBLISH','CLOSE')),
    payload jsonb NOT NULL,
    result jsonb NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(policy_id,operation)
);
CREATE TRIGGER ot_policy_command_history BEFORE UPDATE OR DELETE ON overtime_policy_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER ot_policy_command_no_truncate BEFORE TRUNCATE ON overtime_policy_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- A single policy can offer several disjoint windows and both compensation choices.
-- Different policies must never compete for the same schedule/context/date.
CREATE INDEX idx_ot_window_scope ON overtime_windows(schedule_id,day_context,policy_id);
CREATE FUNCTION guard_ot_window_scope() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    policy overtime_policies%ROWTYPE;
    available date;
BEGIN
    SELECT * INTO STRICT policy FROM overtime_policies WHERE id=NEW.policy_id FOR SHARE;
    SELECT available_from INTO STRICT available FROM work_schedules WHERE id=NEW.schedule_id FOR UPDATE;
    IF available>policy.effective_from OR EXISTS (
        SELECT FROM overtime_policy_commands WHERE policy_id=policy.id
    ) OR EXISTS (
        SELECT FROM overtime_windows w JOIN overtime_policies p ON p.id=w.policy_id
        WHERE w.schedule_id=NEW.schedule_id AND w.day_context=NEW.day_context
          AND w.policy_id<>NEW.policy_id AND p.effective_period && policy.effective_period
    ) THEN
        RAISE EXCEPTION 'Unavailable schedule, sealed or conflicting overtime policy' USING ERRCODE='23514';
    END IF;
    IF NEW.compensatory_policy_id IS NOT NULL AND NOT EXISTS (
        SELECT FROM compensatory_policies c WHERE c.id=NEW.compensatory_policy_id
          AND c.day_context=NEW.day_context AND c.effective_period @> policy.effective_period FOR SHARE
    ) THEN RAISE EXCEPTION 'Incomplete compensatory policy coverage' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER ot_window_scope BEFORE INSERT ON overtime_windows
    FOR EACH ROW EXECUTE FUNCTION guard_ot_window_scope();

CREATE FUNCTION guard_ot_conversion_closure() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT FROM overtime_windows w JOIN overtime_policies p ON p.id=w.policy_id
        WHERE w.compensatory_policy_id=NEW.id AND NOT (NEW.effective_period @> p.effective_period))
    THEN RAISE EXCEPTION 'Overtime window requires conversion coverage' USING ERRCODE='23514'; END IF;
    RETURN NULL;
END $$;
CREATE TRIGGER ot_conversion_closure AFTER UPDATE ON compensatory_policies
    FOR EACH ROW EXECUTE FUNCTION guard_ot_conversion_closure();

INSERT INTO permissions(code,name,module,active) VALUES
    ('overtime.create_for_others','Tạo đơn làm thêm giờ thay nhân viên','overtime',true),
    ('overtime.request_protected','Lập đơn làm thêm giờ cho đối tượng được bảo vệ','overtime',true);

CREATE TABLE overtime_request_commands (
    request_key uuid PRIMARY KEY,
    actor_id bigint NOT NULL REFERENCES user_accounts(id),
    request_id bigint NOT NULL REFERENCES overtime_requests(request_id),
    operation varchar(10) NOT NULL CHECK (operation IN ('CREATE','EDIT','SUBMIT')),
    payload jsonb NOT NULL,
    result jsonb NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_ot_command_request ON overtime_request_commands(request_id);
CREATE TRIGGER ot_request_command_history BEFORE UPDATE OR DELETE ON overtime_request_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER ot_request_command_no_truncate BEFORE TRUNCATE ON overtime_request_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- V33 maps historical corrections to effective shifts. V8 alone has only original shifts.
DO $$
BEGIN
    IF to_regclass('leave_workflow_slots') IS NOT NULL THEN
        EXECUTE 'CREATE VIEW overtime_leave_intervals AS
                 SELECT employee_id,status,leave_span FROM leave_workflow_slots';
    ELSE
        CREATE VIEW overtime_leave_intervals AS
        SELECT d.employee_id,w.status,tstzrange((d.work_date+r.start_time) AT TIME ZONE s.business_timezone,
               (d.work_date+r.end_time) AT TIME ZONE s.business_timezone,'[)') AS leave_span
        FROM leave_request_days d JOIN workflow_requests w ON w.id=d.request_id
        JOIN scheduled_shifts s ON s.id=d.scheduled_shift_id JOIN shift_revisions r ON r.id=s.shift_revision_id
        WHERE w.status IN ('DRAFT','PENDING','APPROVED');
    END IF;
END $$;

INSERT INTO permissions(code,name,module,active) VALUES
    ('overtime.approve_protected','Duyệt đơn OT cho đối tượng được bảo vệ','overtime',true),
    ('overtime.cancel','Hủy đơn làm thêm giờ','overtime',true),
    ('overtime.cancel_protected','Hủy đơn OT cho đối tượng được bảo vệ','overtime',true);

CREATE TABLE overtime_workflow_commands (
    request_key uuid PRIMARY KEY,
    request_id bigint NOT NULL REFERENCES overtime_requests(request_id),
    actor_id bigint NOT NULL REFERENCES user_accounts(id),
    operation varchar(12) NOT NULL CHECK (operation IN ('APPROVE','REJECT','WITHDRAW','CANCEL')),
    from_version bigint NOT NULL,
    payload jsonb NOT NULL,
    prior_state jsonb NOT NULL,
    result jsonb NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uk_ot_return_revision ON overtime_workflow_commands(request_id,from_version)
    WHERE operation='WITHDRAW';
CREATE TRIGGER ot_workflow_command_history BEFORE UPDATE OR DELETE ON overtime_workflow_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER ot_workflow_command_no_truncate BEFORE TRUNCATE ON overtime_workflow_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- Preserve V9 guards for all transitions except a proven, undecided return to draft (S07 A.1).
CREATE OR REPLACE FUNCTION protect_ot_workflow_history() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.request_type = 'OVERTIME' AND NEW.status <> 'DRAFT' THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Overtime Workflow must be assembled as a draft';
        END IF;
        RETURN NEW;
    END IF;
    IF TG_OP = 'DELETE' THEN
        IF OLD.request_type = 'OVERTIME' AND OLD.status <> 'DRAFT' THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Submitted Overtime workflow history cannot be deleted';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.request_type <> 'OVERTIME' AND NEW.request_type <> 'OVERTIME' THEN RETURN NEW; END IF;
    IF OLD.request_type='OVERTIME' AND OLD.status='PENDING' AND NEW.status='DRAFT' THEN
        IF ROW(NEW.id,NEW.request_code,NEW.request_type,NEW.requester_id,NEW.target_employee_id,NEW.reason,
               NEW.evidence_asset_id,NEW.effective_date,NEW.created_at)
           IS DISTINCT FROM ROW(OLD.id,OLD.request_code,OLD.request_type,OLD.requester_id,OLD.target_employee_id,OLD.reason,
               OLD.evidence_asset_id,OLD.effective_date,OLD.created_at)
           OR NEW.version<>OLD.version+1 OR EXISTS (SELECT FROM approval_decisions WHERE request_id=OLD.id)
           OR EXISTS (SELECT FROM overtime_request_details WHERE request_id=OLD.id AND approved_span IS NOT NULL)
           OR NOT EXISTS (SELECT FROM approval_tasks WHERE request_id=OLD.id AND step_no=1 AND status='CANCELLED')
           OR NOT EXISTS (SELECT FROM overtime_workflow_commands c WHERE c.request_id=OLD.id
              AND c.actor_id=NEW.updated_by_id AND c.operation='WITHDRAW' AND c.from_version=OLD.version
              AND c.prior_state->'workflow'=to_jsonb(OLD) AND c.prior_state->'task'->>'status'='PENDING'
              AND c.result->>'status'='DRAFT')
        THEN RAISE EXCEPTION 'Unproven overtime withdrawal' USING ERRCODE='23514'; END IF;
        RETURN NEW;
    END IF;
    IF OLD.request_type <> NEW.request_type OR (OLD.status <> 'DRAFT' AND (
        ROW(NEW.id, NEW.request_code, NEW.requester_id, NEW.target_employee_id, NEW.submitted_at, NEW.reason, NEW.evidence_asset_id)
        IS DISTINCT FROM
        ROW(OLD.id, OLD.request_code, OLD.requester_id, OLD.target_employee_id, OLD.submitted_at, OLD.reason, OLD.evidence_asset_id)
        OR NEW.status = 'DRAFT'
    )) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Submitted Overtime workflow evidence cannot be rewritten';
    END IF;
    IF OLD.status IN ('APPROVED', 'COMPLETED', 'REJECTED', 'CANCELLED') AND (
        NEW.routing_snapshot IS DISTINCT FROM OLD.routing_snapshot
        OR (NEW.status <> 'CANCELLED' AND NEW.decided_at IS DISTINCT FROM OLD.decided_at)
        OR (OLD.status = 'CANCELLED' AND ROW(NEW.cancelled_at, NEW.cancellation_reason)
            IS DISTINCT FROM ROW(OLD.cancelled_at, OLD.cancellation_reason))
        OR (OLD.status IN ('REJECTED', 'CANCELLED') AND NEW.status <> OLD.status)
        OR (OLD.status IN ('APPROVED', 'COMPLETED') AND NEW.status NOT IN ('APPROVED', 'COMPLETED', 'CANCELLED'))
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Final Overtime workflow evidence cannot be rewritten';
    END IF;
    IF NEW.status = OLD.status THEN RETURN NEW; END IF;
    IF NEW.status = 'PENDING' AND (NEW.reason IS NULL OR NOT EXISTS (
        SELECT FROM overtime_request_details WHERE request_id = NEW.id AND detail_no = 1
    )) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Overtime submission requires a reason and at least one detail';
    END IF;
    IF NEW.status = 'APPROVED' AND OLD.status <> 'COMPLETED' AND (
        OLD.status <> 'PENDING' OR EXISTS (
            SELECT FROM overtime_request_details WHERE request_id = NEW.id AND approved_span IS NULL
        )
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Overtime approval requires submitted details with approved bounds';
    END IF;
    IF NEW.status = 'COMPLETED' AND (OLD.status <> 'APPROVED' OR EXISTS (
        SELECT FROM overtime_request_details WHERE request_id = NEW.id AND current_confirmation_no IS NULL
    )) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Only an approved request with stable detail outcomes can be completed';
    END IF;
    IF NEW.status = 'CANCELLED' AND OLD.status IN ('APPROVED', 'COMPLETED') AND EXISTS (
        SELECT FROM overtime_request_details d WHERE d.request_id = OLD.id AND (
            NEW.cancelled_at >= lower(d.approved_span) OR d.last_confirmation_no > 0
            OR EXISTS (SELECT FROM attendance_log_matches m WHERE m.overtime_detail_id = d.id)
        )
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Started or evidenced Overtime requires correction, not direct cancellation';
    END IF;
    RETURN NEW;
END $$;

-- One immutable calculation per approved detail and live Attendance BASE source.
INSERT INTO permissions(code,name,module,active) VALUES
    ('overtime.calculate','Tính giờ OT từ chấm công','overtime',true),
    ('overtime.calculate_protected','Tính giờ OT cho đối tượng được bảo vệ','overtime',true);

CREATE TABLE overtime_calculations (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    detail_id BIGINT NOT NULL,
    employee_id BIGINT NOT NULL,
    attendance_run_id BIGINT NOT NULL,
    in_match_id BIGINT,
    out_match_id BIGINT,
    calculated_span TSTZRANGE,
    exception_code VARCHAR(24) CHECK(exception_code IN ('PARTIAL_COVERAGE','MISSING_OR_OUTSIDE','AMBIGUOUS')),
    issue_id BIGINT,
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(detail_id,attendance_run_id),
    FOREIGN KEY(detail_id,employee_id) REFERENCES overtime_request_details(id,employee_id),
    FOREIGN KEY(issue_id,detail_id,employee_id) REFERENCES overtime_issues(id,detail_id,employee_id),
    FOREIGN KEY(in_match_id) REFERENCES attendance_log_matches(id),
    FOREIGN KEY(out_match_id) REFERENCES attendance_log_matches(id),
    CHECK ((exception_code IS NULL)=(issue_id IS NULL)),
    CHECK (CASE WHEN exception_code IS NULL OR exception_code='PARTIAL_COVERAGE'
        THEN num_nonnulls(in_match_id,out_match_id,calculated_span)=3 AND NOT isempty(calculated_span)
        ELSE num_nonnulls(in_match_id,out_match_id,calculated_span)=0 END)
);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON overtime_calculations
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON overtime_calculations
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

DO $$ BEGIN
    IF to_regclass('attendance_calculation_runs') IS NOT NULL THEN
        ALTER TABLE overtime_calculations ADD FOREIGN KEY(attendance_run_id,employee_id)
            REFERENCES attendance_calculation_runs(id,employee_id);
    ELSE
        ALTER TABLE overtime_calculations ADD CONSTRAINT ot_requires_base_attendance CHECK(false);
    END IF;
END $$;

CREATE FUNCTION validate_overtime_calculation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    approved TSTZRANGE;
    actual TSTZRANGE;
BEGIN
    SELECT d.approved_span INTO approved FROM overtime_request_details d
        JOIN workflow_requests w ON w.id=d.request_id
        JOIN current_attendance_calculations r ON r.employee_id=d.employee_id AND r.work_date=d.work_date
            AND r.schedule_assignment_id=d.schedule_assignment_id AND r.schedule_id=d.schedule_id
            AND r.organization_settings_id=d.settings_id AND r.business_timezone=d.business_timezone
        WHERE d.id=NEW.detail_id AND w.status='APPROVED' AND r.id=NEW.attendance_run_id
            AND d.current_confirmation_no IS NULL AND upper(d.approved_span)<=clock_timestamp()
        FOR SHARE OF d,w;
    IF NOT FOUND OR (NEW.issue_id IS NOT NULL AND NOT EXISTS(
        SELECT 1 FROM overtime_issues WHERE id=NEW.issue_id AND code='CONFIRMATION_EXCEPTION'
            AND blocking AND resolved_at IS NULL AND details=NEW.exception_code
    )) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid OT calculation source';
    END IF;
    IF NEW.calculated_span IS NOT NULL THEN
        SELECT tstzrange(min(m.event_at),max(m.event_at),'[)') INTO actual
        FROM attendance_log_matches m JOIN attendance_calculation_matches a ON a.run_id=NEW.attendance_run_id
            AND a.log_id=m.log_id AND a.log_revision_id IS NOT DISTINCT FROM m.log_revision_id
            AND a.event_at=m.event_at AND a.event_type=m.event_type
        WHERE m.overtime_detail_id=NEW.detail_id AND m.overtime_covered_period=NEW.calculated_span
            AND a.status IN ('UNMATCHED','UNSCHEDULED_ATTENDANCE') AND NOT a.excluded AND NOT a.voided
            AND ((m.id=NEW.in_match_id AND m.event_type='CHECK_IN')
                OR (m.id=NEW.out_match_id AND m.event_type='CHECK_OUT'))
        HAVING count(*)=2;
        IF NOT FOUND OR (actual * approved) IS DISTINCT FROM NEW.calculated_span
            OR (actual=NEW.calculated_span)<>(NEW.exception_code IS NULL) THEN
            RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid OT evidence intersection';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER validate_overtime_calculation BEFORE INSERT ON overtime_calculations
    FOR EACH ROW EXECUTE FUNCTION validate_overtime_calculation();

INSERT INTO permissions(code,name,module,active) VALUES
    ('overtime.confirm','Xác nhận giờ OT','overtime',true),
    ('overtime.unconfirm','Mở lại xác nhận OT','overtime',true),
    ('overtime.confirm_protected','Xác nhận OT cho đối tượng được bảo vệ','overtime',true),
    ('overtime.unconfirm_protected','Mở lại OT cho đối tượng được bảo vệ','overtime',true);

-- Derive soft deadlines even on days without any writes.
CREATE VIEW overtime_confirmation_deadlines AS
    SELECT d.id AS detail_id, upper(d.approved_span)+make_interval(mins=>p.confirmation_deadline_minutes) AS deadline,
        CASE WHEN d.current_confirmation_no IS NULL AND
            statement_timestamp()>=upper(d.approved_span)+make_interval(mins=>p.confirmation_deadline_minutes)
            THEN 'OVERDUE_CONFIRMATION' ELSE d.confirmation_status END AS effective_status
    FROM overtime_request_details d JOIN overtime_policies p ON p.id=d.policy_id
    JOIN workflow_requests w ON w.id=d.request_id WHERE w.status='APPROVED' AND d.approved_span IS NOT NULL;

ALTER TABLE overtime_calculations ADD UNIQUE(id,detail_id);
ALTER TABLE overtime_confirmation_versions ADD COLUMN calculation_id BIGINT,
    ADD FOREIGN KEY(calculation_id,detail_id) REFERENCES overtime_calculations(id,detail_id);
CREATE TABLE overtime_confirmation_commands (
    request_key UUID PRIMARY KEY,
    detail_id BIGINT NOT NULL,
    version_no INTEGER NOT NULL,
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    operation VARCHAR(24) NOT NULL CHECK(operation IN ('CONFIRM','CONFIRM_NO_OVERTIME','UNCONFIRM')),
    payload JSONB NOT NULL,
    result JSONB NOT NULL,
    FOREIGN KEY(detail_id,version_no) REFERENCES overtime_confirmation_versions(detail_id,version_no),
    UNIQUE(detail_id,version_no,operation)
);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON overtime_confirmation_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON overtime_confirmation_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION check_overtime_confirmation_evidence() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM overtime_calculations c JOIN current_attendance_calculations r ON r.id=c.attendance_run_id
        JOIN overtime_request_details d ON d.id=c.detail_id JOIN workflow_requests w ON w.id=d.request_id
        JOIN user_accounts a ON a.id=NEW.confirmed_by_id
        WHERE c.id=NEW.calculation_id AND c.detail_id=NEW.detail_id
            AND a.employee_id IS DISTINCT FROM d.employee_id AND a.id<>w.requester_id
            AND c.in_match_id IS NOT DISTINCT FROM NEW.effective_in_match_id
            AND c.out_match_id IS NOT DISTINCT FROM NEW.effective_out_match_id
            AND c.calculated_span IS NOT DISTINCT FROM NEW.calculated_period
    ) THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid confirmation evidence or actor';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER check_overtime_confirmation_evidence BEFORE INSERT ON overtime_confirmation_versions
    FOR EACH ROW EXECUTE FUNCTION check_overtime_confirmation_evidence();

-- V9 compares the entire source image, including the stored generated leave_request_type.
-- PostgreSQL populates generated values after BEFORE triggers, so compare updates AFTER the write.
DROP TRIGGER overtime_issue_source_history ON overtime_issues;
CREATE TRIGGER overtime_issue_source_history BEFORE INSERT OR DELETE ON overtime_issues
    FOR EACH ROW EXECUTE FUNCTION protect_ot_issue_sources();
CREATE TRIGGER overtime_issue_resolution_history AFTER UPDATE ON overtime_issues
    FOR EACH ROW EXECUTE FUNCTION protect_ot_issue_sources();
