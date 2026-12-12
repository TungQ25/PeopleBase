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
