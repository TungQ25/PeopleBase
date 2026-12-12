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
