-- V32 is reserved for Attendance Manual Processing. No role or management level grants.
INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.manage_policy','Quản lý loại nghỉ và chính sách phép năm','leave',true),
    ('leave.manage_assignment','Quản lý gán chính sách phép năm','leave',true),
    ('leave.manage_assignment_protected','Quản lý gán chính sách phép năm cho đối tượng được bảo vệ','leave',true);

-- A replacement remains pending until the effective-date check succeeds.
CREATE TABLE leave_assignment_checks (
    assignment_id BIGINT PRIMARY KEY REFERENCES leave_policy_assignments(id),
    previous_id BIGINT NOT NULL UNIQUE REFERENCES leave_policy_assignments(id),
    checked_at TIMESTAMPTZ,
    blocking_issue VARCHAR(80),
    CHECK (assignment_id <> previous_id),
    CHECK (blocking_issue IS NULL OR checked_at IS NOT NULL)
);
CREATE INDEX idx_leave_assignment_pending ON leave_assignment_checks(assignment_id) WHERE checked_at IS NULL;

INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.administer_balance','Khởi tạo, tích lũy và chuyển phép năm','leave',true),
    ('leave.adjust_balance','Điều chỉnh và đảo giao dịch phép năm','leave',true),
    ('leave.balance_protected','Xử lý quỹ phép của đối tượng được bảo vệ','leave',true);

-- Keep unsuccessful business decisions as evidence without inventing zero-day ledger rows.
CREATE TABLE leave_balance_decisions (
    request_key UUID PRIMARY KEY,
    decision_no BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    entitlement_id BIGINT NOT NULL REFERENCES leave_entitlements(id),
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    operation VARCHAR(20) NOT NULL CHECK (operation IN ('OPEN','ACCRUAL','ADJUSTMENT','REVERSAL','CARRY')),
    basis_date DATE NOT NULL,
    request_data JSONB NOT NULL,
    outcome VARCHAR(40) NOT NULL,
    entry_no BIGINT,
    available NUMERIC NOT NULL CHECK (available >= 0 AND available < 'Infinity'::numeric),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (entitlement_id,entry_no) REFERENCES leave_balance_transactions(entitlement_id,entry_no)
);
CREATE INDEX idx_leave_decision_basis ON leave_balance_decisions(entitlement_id,operation,basis_date);
CREATE TRIGGER leave_decision_immutable BEFORE UPDATE OR DELETE ON leave_balance_decisions
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_decision_no_truncate BEFORE TRUNCATE ON leave_balance_decisions
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- Transfer of confirmed available days. Pending days remain pinned to the source ledger.
CREATE TABLE leave_year_transfers (
    source_id BIGINT PRIMARY KEY REFERENCES leave_entitlements(id),
    target_id BIGINT NOT NULL UNIQUE REFERENCES leave_entitlements(id),
    assignment_id BIGINT NOT NULL REFERENCES leave_policy_assignments(id),
    policy_id BIGINT NOT NULL REFERENCES leave_policies(id),
    source_available NUMERIC NOT NULL CHECK (source_available >= 0),
    cap NUMERIC NOT NULL CHECK (cap >= 0),
    transferred NUMERIC GENERATED ALWAYS AS (least(source_available,cap)) STORED,
    request_key UUID NOT NULL UNIQUE REFERENCES leave_balance_decisions(request_key) DEFERRABLE INITIALLY DEFERRED,
    CHECK (source_id <> target_id)
);
CREATE TRIGGER leave_transfer_immutable BEFORE UPDATE OR DELETE ON leave_year_transfers
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_transfer_no_truncate BEFORE TRUNCATE ON leave_year_transfers
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

ALTER TABLE leave_balance_transactions
    ADD COLUMN carry_source_id BIGINT UNIQUE REFERENCES leave_year_transfers(source_id);

CREATE FUNCTION check_leave_transfer() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM leave_entitlements s JOIN leave_entitlements t
            ON t.employee_id=s.employee_id AND t.year_start=s.next_year_start
        JOIN leave_policy_assignments a ON a.employee_id=s.employee_id AND a.effective_period @> (t.year_start-1)
        JOIN leave_policies p ON p.id=a.policy_id
        LEFT JOIN leave_assignment_checks c ON c.assignment_id=a.id
        JOIN leave_balance_decisions d ON d.request_key=NEW.request_key
        LEFT JOIN leave_balance_transactions l ON l.carry_source_id=s.id
        WHERE s.id=NEW.source_id AND t.id=NEW.target_id AND a.id=NEW.assignment_id AND p.id=NEW.policy_id
            AND p.max_carry_forward_days=NEW.cap
            AND (c.assignment_id IS NULL OR (c.checked_at IS NOT NULL AND c.blocking_issue IS NULL))
            AND NEW.source_available=coalesce((SELECT available_after FROM leave_balance_transactions
                WHERE entitlement_id=s.id ORDER BY entry_no DESC LIMIT 1),0)
            AND d.operation='CARRY' AND d.entitlement_id=t.id AND d.outcome='POSTED'
            AND d.basis_date=t.year_start-1 AND d.entry_no IS NOT DISTINCT FROM l.entry_no
            AND ((NEW.transferred=0 AND l.entry_no IS NULL)
                OR (l.entitlement_id=t.id AND l.days=NEW.transferred AND l.business_date=t.year_start
                    AND l.actor_id=d.actor_id AND l.idempotency_key=NEW.request_key::text))
    ) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid annual leave transfer';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_transfer_integrity AFTER INSERT ON leave_year_transfers
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_leave_transfer();

CREATE FUNCTION lock_leave_ledger_year() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM leave_entitlements WHERE id=NEW.entitlement_id FOR UPDATE;
    IF EXISTS (SELECT FROM leave_year_transfers WHERE source_id=NEW.entitlement_id)
       OR (NEW.transaction_kind='CARRY_FORWARD' AND NOT EXISTS (
           SELECT FROM leave_year_transfers WHERE source_id=NEW.carry_source_id
             AND target_id=NEW.entitlement_id AND transferred=NEW.days AND request_key::text=NEW.idempotency_key)) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Closed leave year or invalid carry source';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER leave_ledger_year_guard BEFORE INSERT ON leave_balance_transactions
    FOR EACH ROW EXECUTE FUNCTION lock_leave_ledger_year();

-- Leave drafts and submission. V8 half-day rows remain the canonical schedule pins.
INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.create_for_others','Tạo đơn nghỉ hộ','leave',true),
    ('leave.request_protected','Tạo đơn nghỉ cho đối tượng được bảo vệ','leave',true),
    ('leave.approve_manager','Duyệt nghỉ bước quản lý','leave',true),
    ('leave.approve_hr','Duyệt nghỉ bước nhân sự','leave',true),
    ('leave.approve_protected','Duyệt đơn nghỉ cho đối tượng được bảo vệ','leave',true);

CREATE TABLE leave_request_commands (
    request_key UUID PRIMARY KEY,
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    request_id BIGINT NOT NULL REFERENCES leave_requests(request_id),
    operation VARCHAR(10) NOT NULL CHECK (operation IN ('CREATE','EDIT','SUBMIT')),
    payload JSONB NOT NULL,
    result JSONB NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_leave_commands_request ON leave_request_commands(request_id);
CREATE TRIGGER leave_command_immutable BEFORE UPDATE OR DELETE ON leave_request_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_command_no_truncate BEFORE TRUNCATE ON leave_request_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
CREATE UNIQUE INDEX uk_leave_submit_once ON leave_request_commands(request_id) WHERE operation='SUBMIT';

ALTER TABLE leave_balance_transactions DROP CONSTRAINT ck_leave_ledger_operational_posting_hold,
    ADD CONSTRAINT ck_leave_ledger_operational_posting_hold CHECK (
        (transaction_kind IN ('ACCRUAL','ADJUSTMENT','REVERSAL') AND carry_source_id IS NULL)
        OR (transaction_kind='CARRY_FORWARD' AND carry_source_id IS NOT NULL AND days>0 AND related_leave_request_id IS NULL)
        OR (transaction_kind='RESERVE' AND carry_source_id IS NULL AND related_leave_request_id IS NOT NULL AND days<0)
    );
CREATE UNIQUE INDEX uk_leave_reserve_year ON leave_balance_transactions(related_leave_request_id,entitlement_id)
    WHERE transaction_kind='RESERVE';

CREATE FUNCTION require_annual_reservation(req BIGINT) RETURNS VOID LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM leave_requests r JOIN workflow_requests w ON w.id=r.request_id
        JOIN leave_policy_assignments a ON a.id=r.policy_assignment_id
        LEFT JOIN leave_assignment_checks c ON c.assignment_id=a.id
        JOIN approval_tasks t ON t.request_id=w.id AND t.step_no=w.current_step_no
        WHERE r.request_id=req AND r.leave_type_code='ANNUAL_LEAVE' AND w.status='PENDING'
          AND t.status='PENDING' AND w.requester_id IS DISTINCT FROM t.assigned_to_id
          AND NOT EXISTS (SELECT FROM leave_balance_transactions l WHERE l.related_leave_request_id=req
              AND l.transaction_kind='RESERVE' AND l.actor_id<>w.requester_id)
          AND EXISTS (SELECT FROM leave_request_commands cmd WHERE cmd.request_id=req
              AND cmd.operation='SUBMIT' AND cmd.actor_id=w.requester_id)
          AND r.policy_basis_date=(w.submitted_at AT TIME ZONE r.registration_timezone)::date
          AND (c.assignment_id IS NULL OR (c.checked_at IS NOT NULL AND c.blocking_issue IS NULL))
    ) OR EXISTS (
        WITH expected AS (
            SELECT e.id, min(d.work_date) AS basis, count(*) * -0.5 AS days
            FROM leave_request_days d LEFT JOIN leave_entitlements e
              ON e.employee_id=d.employee_id AND e.leave_year @> d.work_date
            WHERE d.request_id=req GROUP BY e.id
        ), actual AS (
            SELECT entitlement_id,business_date,days FROM leave_balance_transactions
            WHERE related_leave_request_id=req AND transaction_kind='RESERVE'
        )
        SELECT FROM expected x FULL JOIN actual a ON x.id=a.entitlement_id
        WHERE x.id IS NULL OR a.entitlement_id IS NULL OR x.basis<>a.business_date OR x.days<>a.days
    ) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Annual leave must be fully funded per leave year';
    END IF;
END $$;

CREATE FUNCTION validate_leave_reservation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_TABLE_NAME='workflow_requests' THEN
        IF EXISTS (SELECT FROM leave_requests WHERE request_id=NEW.id AND leave_type_code='ANNUAL_LEAVE') THEN
            PERFORM require_annual_reservation(NEW.id);
        END IF;
    ELSE
        PERFORM require_annual_reservation(NEW.related_leave_request_id);
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_submission_funded AFTER UPDATE ON workflow_requests
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
    WHEN (NEW.request_type='LEAVE' AND NEW.status='PENDING' AND OLD.status='DRAFT')
    EXECUTE FUNCTION validate_leave_reservation();
CREATE CONSTRAINT TRIGGER leave_reserve_funded AFTER INSERT ON leave_balance_transactions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.transaction_kind='RESERVE')
    EXECUTE FUNCTION validate_leave_reservation();

-- Retain all V8 guards. Only annual DRAFT -> PENDING uses the funded protocol above.
CREATE OR REPLACE FUNCTION protect_leave_workflow_history() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    leave_code VARCHAR(30);
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'DRAFT' THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave Workflow must be assembled as a draft';
        END IF;
        RETURN NEW;
    END IF;
    IF TG_OP = 'DELETE' THEN
        IF OLD.status <> 'DRAFT' THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave Workflow history cannot be deleted';
        END IF;
        RETURN OLD;
    END IF;
    IF NEW.request_type <> OLD.request_type THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave Workflow cannot change request type';
    END IF;
    IF OLD.status <> 'DRAFT' AND (
        ROW(NEW.id, NEW.request_code, NEW.requester_id, NEW.target_employee_id, NEW.submitted_at, NEW.reason, NEW.evidence_asset_id)
        IS DISTINCT FROM
        ROW(OLD.id, OLD.request_code, OLD.requester_id, OLD.target_employee_id, OLD.submitted_at, OLD.reason, OLD.evidence_asset_id)
        OR NEW.status = 'DRAFT'
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Submitted Leave Workflow evidence cannot be rewritten';
    END IF;
    IF OLD.status IN ('APPROVED', 'REJECTED', 'CANCELLED') AND (
        NEW.routing_snapshot IS DISTINCT FROM OLD.routing_snapshot
        OR NEW.cancellation_reason IS DISTINCT FROM OLD.cancellation_reason AND NEW.status = OLD.status
        OR NEW.cancelled_at IS DISTINCT FROM OLD.cancelled_at AND NEW.status = OLD.status
        OR NEW.decided_at IS DISTINCT FROM OLD.decided_at AND NEW.status = OLD.status
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Final Leave Workflow evidence cannot be rewritten';
    END IF;
    IF NEW.status IS NOT DISTINCT FROM OLD.status THEN RETURN NEW; END IF;

    IF OLD.status IN ('APPROVED', 'REJECTED', 'CANCELLED') AND NOT (
        OLD.request_type = 'LEAVE' AND OLD.status = 'APPROVED' AND NEW.status = 'CANCELLED'
        AND EXISTS (SELECT FROM leave_approval_evidence WHERE original_leave_request_id = OLD.id)
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Approved Leave can only cancel with approved cancellation evidence';
    END IF;
    IF OLD.status='PENDING' AND OLD.request_type='LEAVE'
        AND EXISTS (SELECT FROM leave_requests WHERE request_id=OLD.id AND leave_type_code='ANNUAL_LEAVE') THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Annual decision requires its settlement protocol';
    END IF;
    IF NEW.status = 'APPROVED' AND OLD.status <> 'PENDING' THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave approval requires a submitted request';
    END IF;
    IF NEW.status = 'PENDING' AND NEW.reason IS NULL THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave submission requires a reason';
    END IF;
    IF NEW.request_type = 'LEAVE' AND NEW.status IN ('PENDING', 'APPROVED') THEN
        SELECT leave_type_code INTO leave_code FROM leave_requests WHERE request_id = NEW.id;
        IF NOT FOUND OR NOT EXISTS (SELECT FROM leave_request_days WHERE request_id = NEW.id) THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Submitted Leave requires at least one scheduled half-day';
        END IF;
        IF leave_code <> 'UNPAID_LEAVE' AND NOT
            (leave_code='ANNUAL_LEAVE' AND OLD.status='DRAFT' AND NEW.status='PENDING') THEN
            RAISE EXCEPTION USING ERRCODE = '0A000',
                MESSAGE = 'OPERATIONAL_POSTING_HOLD: balance-tracked Leave requires its funded submission and posting protocol';
        END IF;
        IF OLD.status = 'DRAFT' THEN
            PERFORM FROM leave_types WHERE code = leave_code AND status = 'ACTIVE' FOR SHARE;
            IF NOT FOUND THEN
                RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave submission requires an active Leave Type';
            END IF;
            PERFORM FROM leave_requests r JOIN organization_settings s ON s.id = r.registration_settings_id
            WHERE r.request_id = NEW.id AND s.approved_at <= NEW.submitted_at
                AND daterange(s.effective_from, s.effective_to, '[)') @> (NEW.submitted_at AT TIME ZONE s.business_timezone)::DATE
            FOR SHARE OF s;
            IF NOT FOUND THEN
                RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Leave submission requires its approved business timezone revision';
            END IF;
        END IF;
    END IF;
    IF NEW.request_type = 'LEAVE_CANCELLATION' AND NEW.status = 'PENDING' AND NOT EXISTS (
        SELECT FROM leave_cancellation_requests c JOIN workflow_requests w ON w.id = c.original_leave_request_id
        WHERE c.request_id = NEW.id AND w.status = 'APPROVED'
        FOR SHARE OF w
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Cancellation must target currently approved Leave';
    END IF;
    RETURN NEW;
END $$;
