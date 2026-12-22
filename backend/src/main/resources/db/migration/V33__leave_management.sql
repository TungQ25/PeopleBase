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
    ('leave.approve_protected','Duyệt đơn nghỉ cho đối tượng được bảo vệ','leave',true),
    ('leave.cancel_request','Đề nghị hủy đơn nghỉ đã duyệt','leave',true),
    ('leave.cancel_approve','Quyết định đề nghị hủy đơn nghỉ','leave',true),
    ('leave.reroute','Điều phối lại bước duyệt nghỉ','leave',true);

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
        OR (transaction_kind IN ('RELEASE','PRIOR_YEAR_RELEASE','CANCELLATION_REFUND')
            AND carry_source_id IS NULL AND related_leave_request_id IS NOT NULL AND days>0)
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
            (leave_code IN ('ANNUAL_LEAVE','COMPENSATORY_LEAVE') AND ((OLD.status='DRAFT' AND NEW.status='PENDING')
              OR (OLD.status='PENDING' AND NEW.status='APPROVED'))) THEN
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

CREATE TABLE leave_workflow_commands (
    request_key UUID PRIMARY KEY,
    workflow_id BIGINT NOT NULL REFERENCES workflow_requests(id),
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    operation VARCHAR(30) NOT NULL CHECK (operation IN ('APPROVE','REJECT','WITHDRAW','REQUEST_CANCEL','REROUTE')),
    payload JSONB NOT NULL,
    result JSONB NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_leave_workflow_commands ON leave_workflow_commands(workflow_id);
CREATE TRIGGER leave_workflow_command_immutable BEFORE UPDATE OR DELETE ON leave_workflow_commands
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_workflow_command_no_truncate BEFORE TRUNCATE ON leave_workflow_commands
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

-- A conversion to Used is not a second debit. A capped release may have a zero credit.
CREATE TABLE leave_reservation_settlements (
    source_id BIGINT NOT NULL,
    reserve_no BIGINT NOT NULL,
    request_id BIGINT NOT NULL REFERENCES leave_requests(request_id),
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('CONSUME','RELEASE','REFUND')),
    request_key UUID NOT NULL REFERENCES leave_workflow_commands(request_key) DEFERRABLE INITIALLY DEFERRED,
    credit_id BIGINT,
    credit_no BIGINT,
    credited NUMERIC NOT NULL CHECK (credited>=0 AND credited<'Infinity'::numeric),
    PRIMARY KEY(source_id,reserve_no,kind),
    UNIQUE(credit_id,credit_no),
    FOREIGN KEY(source_id,reserve_no) REFERENCES leave_balance_transactions(entitlement_id,entry_no),
    FOREIGN KEY(credit_id,credit_no) REFERENCES leave_balance_transactions(entitlement_id,entry_no) MATCH FULL,
    CHECK ((credited=0)=(credit_id IS NULL))
);
CREATE UNIQUE INDEX uk_leave_reservation_outcome ON leave_reservation_settlements(source_id,reserve_no)
    WHERE kind<>'REFUND';
CREATE INDEX idx_leave_settlement_request ON leave_reservation_settlements(request_id);
CREATE TRIGGER leave_settlement_immutable BEFORE UPDATE OR DELETE ON leave_reservation_settlements
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_settlement_no_truncate BEFORE TRUNCATE ON leave_reservation_settlements
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION validate_leave_settlement() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    original leave_balance_transactions%ROWTYPE;
    transfer leave_year_transfers%ROWTYPE;
    due NUMERIC;
    destination BIGINT;
    expected_kind TEXT;
    final_state TEXT;
BEGIN
    SELECT * INTO STRICT original FROM leave_balance_transactions
        WHERE entitlement_id=NEW.source_id AND entry_no=NEW.reserve_no;
    SELECT status INTO final_state FROM workflow_requests WHERE id=NEW.request_id;
    IF original.transaction_kind<>'RESERVE' OR original.related_leave_request_id IS DISTINCT FROM NEW.request_id
        OR (NEW.kind='CONSUME' AND final_state<>'APPROVED')
        OR (NEW.kind='RELEASE' AND final_state NOT IN ('REJECTED','CANCELLED'))
        OR (NEW.kind='REFUND' AND (final_state<>'CANCELLED' OR NOT EXISTS (
            SELECT FROM leave_reservation_settlements WHERE source_id=NEW.source_id AND reserve_no=NEW.reserve_no AND kind='CONSUME')))
        OR NOT EXISTS (
            SELECT FROM leave_workflow_commands cmd WHERE cmd.request_key=NEW.request_key AND
            ((NEW.kind='CONSUME' AND cmd.workflow_id=NEW.request_id AND cmd.operation='APPROVE')
             OR (NEW.kind='RELEASE' AND cmd.workflow_id=NEW.request_id AND cmd.operation IN ('REJECT','WITHDRAW'))
             OR (NEW.kind='REFUND' AND cmd.operation='APPROVE' AND EXISTS (
                SELECT FROM leave_approval_evidence e WHERE e.request_id=cmd.workflow_id AND e.original_leave_request_id=NEW.request_id))))
    THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid leave settlement origin'; END IF;

    due:=CASE WHEN NEW.kind='CONSUME' THEN 0 ELSE -original.days END;
    destination:=NEW.source_id;
    expected_kind:=CASE WHEN NEW.kind='REFUND' THEN 'CANCELLATION_REFUND' ELSE 'RELEASE' END;
    SELECT * INTO transfer FROM leave_year_transfers WHERE source_id=NEW.source_id FOR UPDATE;
    IF FOUND AND NEW.kind<>'CONSUME' THEN
        destination:=transfer.target_id;
        expected_kind:='PRIOR_YEAR_RELEASE';
        due:=least(due,transfer.cap-transfer.transferred-coalesce((
            SELECT sum(credited) FROM leave_reservation_settlements
            WHERE source_id=NEW.source_id AND credit_id=destination AND request_key<>NEW.request_key),0));
    END IF;
    IF NEW.credited<>due OR (due>0 AND NOT EXISTS (
        SELECT FROM leave_balance_transactions l JOIN leave_workflow_commands c ON c.request_key=NEW.request_key
        WHERE l.entitlement_id=destination AND NEW.credit_id=destination AND l.entry_no=NEW.credit_no
          AND l.days=due AND l.related_leave_request_id=NEW.request_id AND l.transaction_kind=expected_kind
          AND l.actor_id=c.actor_id
    )) THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Incorrect leave settlement amount'; END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_settlement_integrity AFTER INSERT ON leave_reservation_settlements
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_leave_settlement();

CREATE FUNCTION require_leave_settlement() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE expected TEXT;
BEGIN
    IF TG_TABLE_NAME='leave_balance_transactions' THEN
        IF NOT EXISTS(SELECT FROM leave_reservation_settlements WHERE credit_id=NEW.entitlement_id AND credit_no=NEW.entry_no)
        THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Unlinked leave credit'; END IF;
    ELSE
        expected:=CASE WHEN OLD.status='APPROVED' THEN 'REFUND' WHEN NEW.status='APPROVED' THEN 'CONSUME' ELSE 'RELEASE' END;
        IF EXISTS(SELECT FROM leave_requests WHERE request_id=NEW.id AND leave_type_code='ANNUAL_LEAVE') AND
           (NOT EXISTS(SELECT FROM leave_balance_transactions WHERE related_leave_request_id=NEW.id AND transaction_kind='RESERVE')
            OR EXISTS(SELECT FROM leave_balance_transactions l WHERE l.related_leave_request_id=NEW.id AND l.transaction_kind='RESERVE'
                AND NOT EXISTS(SELECT FROM leave_reservation_settlements s WHERE s.source_id=l.entitlement_id
                    AND s.reserve_no=l.entry_no AND s.kind=expected)))
        THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Incomplete annual leave settlement'; END IF;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_credit_linked AFTER INSERT ON leave_balance_transactions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
    WHEN (NEW.transaction_kind IN ('RELEASE','PRIOR_YEAR_RELEASE','CANCELLATION_REFUND'))
    EXECUTE FUNCTION require_leave_settlement();
CREATE CONSTRAINT TRIGGER leave_outcome_settled AFTER UPDATE ON workflow_requests
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
    WHEN (NEW.request_type='LEAVE' AND OLD.status IN ('PENDING','APPROVED') AND NEW.status<>OLD.status)
    EXECUTE FUNCTION require_leave_settlement();

-- Whole-minute columns keep their V9 values. The remainder completes each nonnegative balance.
INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.view_compensatory','Tra cứu quỹ nghỉ bù','leave',true),
    ('leave.credit_compensatory','Xác nhận cộng nghỉ bù từ OT','leave',true);

ALTER TABLE compensatory_leave_ledger
    ADD COLUMN remainder_before NUMERIC NOT NULL DEFAULT 0 CHECK (remainder_before>=0 AND remainder_before<60),
    ADD COLUMN remainder_after NUMERIC NOT NULL DEFAULT 0 CHECK (remainder_after>=0 AND remainder_after<60),
    ADD COLUMN delta_seconds NUMERIC GENERATED ALWAYS AS
        (minutes::numeric*60 + remainder_after - remainder_before) STORED,
    ADD COLUMN reversal_seconds NUMERIC GENERATED ALWAYS AS
        (CASE WHEN entry_kind='REVERSAL' THEN -(minutes::numeric*60 + remainder_after - remainder_before) END) STORED,
    ADD COLUMN leave_request_id BIGINT,
    ADD COLUMN workflow_key UUID REFERENCES leave_workflow_commands(request_key) DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT fk_comp_leave_employee FOREIGN KEY(leave_request_id,employee_id)
        REFERENCES leave_requests(request_id,employee_id),
    DROP CONSTRAINT compensatory_leave_ledger_minutes_check,
    DROP CONSTRAINT fk_comp_ledger_reversal,
    DROP CONSTRAINT ck_comp_ledger_posting_columns,
    DROP CONSTRAINT ck_comp_ledger_operational_posting_hold;

ALTER TABLE compensatory_leave_ledger
    ADD CONSTRAINT uk_comp_remainder UNIQUE(employee_id,entry_no,remainder_after),
    ADD CONSTRAINT fk_comp_remainder FOREIGN KEY(employee_id,previous_entry_no,remainder_before)
        REFERENCES compensatory_leave_ledger(employee_id,entry_no,remainder_after),
    ADD CONSTRAINT uk_comp_exact_delta UNIQUE(employee_id,entry_no,entry_kind,delta_seconds),
    ADD CONSTRAINT fk_comp_exact_reversal FOREIGN KEY(employee_id,reverses_entry_no,reverses_entry_kind,reversal_seconds)
        REFERENCES compensatory_leave_ledger(employee_id,entry_no,entry_kind,delta_seconds),
    ADD CONSTRAINT ck_comp_exact_balance CHECK (
        (entry_no<>1 OR remainder_before=0) AND minutes>'-9223372036854775808'::bigint
        AND (entry_kind='CONSUME')=(delta_seconds=0)),
    ADD CONSTRAINT ck_comp_posting_exact CHECK (
        CASE WHEN entry_kind='CREDIT' OR reverses_entry_kind='CREDIT' THEN
            num_nonnulls(posting_id,confirmation_id,confirmed_seconds,window_id,comp_policy_id,
                credit_minutes_per_ot_minute,evidence_asset_id)=7
            AND ((entry_kind='CREDIT' AND delta_seconds>0) OR (entry_kind='REVERSAL' AND delta_seconds<0))
            AND abs(delta_seconds)=confirmed_seconds*credit_minutes_per_ot_minute
        ELSE num_nonnulls(posting_id,confirmation_id,confirmed_seconds,window_id,comp_policy_id,credit_minutes_per_ot_minute)=0 END),
    ADD CONSTRAINT ck_comp_leave_operation CHECK (
        (entry_kind IN ('CREDIT','ADJUSTMENT','REVERSAL') AND leave_request_id IS NULL AND workflow_key IS NULL)
        OR (leave_request_id IS NOT NULL AND
            ((entry_kind='RESERVE' AND delta_seconds<0 AND workflow_key IS NULL)
             OR (entry_kind IN ('CONSUME','RELEASE','REFUND') AND workflow_key IS NOT NULL
                 AND (entry_kind='CONSUME' OR delta_seconds>0)))));
CREATE UNIQUE INDEX uk_comp_request_operation ON compensatory_leave_ledger(leave_request_id,entry_kind)
    WHERE leave_request_id IS NOT NULL;
CREATE UNIQUE INDEX uk_comp_request_decision ON compensatory_leave_ledger(leave_request_id)
    WHERE entry_kind IN ('RELEASE','CONSUME');

CREATE FUNCTION guard_comp_leave_outcome() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    req BIGINT;
    amount NUMERIC;
    current_state TEXT;
    origin BIGINT;
    held BIGINT;
    consumed BIGINT;
    released BIGINT;
    refunded BIGINT;
BEGIN
    IF TG_TABLE_NAME='workflow_requests' THEN
        req:=NEW.id;
    ELSE
        req:=NEW.leave_request_id;
    END IF;
    SELECT w.status,w.requester_id INTO current_state,origin
    FROM workflow_requests w JOIN leave_requests r ON r.request_id=w.id
    WHERE w.id=req AND r.leave_type_code='COMPENSATORY_LEAVE' AND r.policy_assignment_id IS NULL;
    IF NOT FOUND THEN
        IF TG_TABLE_NAME='workflow_requests' THEN RETURN NULL; END IF;
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Incorrect compensatory leave source';
    END IF;
    SELECT sum(extract(epoch FROM (r.end_time-r.start_time))) INTO amount
    FROM leave_request_days d JOIN scheduled_shifts s ON s.id=d.scheduled_shift_id
    JOIN shift_revisions r ON r.id=s.shift_revision_id WHERE d.request_id=req;
    SELECT max(entry_no) FILTER (WHERE entry_kind='RESERVE' AND actor_id=origin AND delta_seconds=-amount),
           max(entry_no) FILTER (WHERE entry_kind='CONSUME'),
           max(entry_no) FILTER (WHERE entry_kind='RELEASE' AND delta_seconds=amount),
           max(entry_no) FILTER (WHERE entry_kind='REFUND' AND delta_seconds=amount)
    INTO held,consumed,released,refunded FROM compensatory_leave_ledger WHERE leave_request_id=req;
    IF held IS NULL OR NOT EXISTS (SELECT FROM leave_request_commands WHERE request_id=req
            AND operation='SUBMIT' AND actor_id=origin)
        OR EXISTS (SELECT FROM compensatory_leave_ledger l LEFT JOIN leave_workflow_commands c ON c.request_key=l.workflow_key
            WHERE l.leave_request_id=req AND l.entry_kind<>'RESERVE'
              AND (l.entry_no<=held OR c.actor_id IS DISTINCT FROM l.actor_id OR
                CASE l.entry_kind
                  WHEN 'CONSUME' THEN c.operation<>'APPROVE' OR c.workflow_id<>req OR current_state NOT IN ('APPROVED','CANCELLED')
                  WHEN 'RELEASE' THEN c.operation NOT IN ('WITHDRAW','REJECT') OR c.workflow_id<>req
                      OR l.delta_seconds<>amount OR current_state NOT IN ('REJECTED','CANCELLED')
                  WHEN 'REFUND' THEN c.operation<>'APPROVE' OR current_state<>'CANCELLED'
                      OR consumed IS NULL OR consumed>=l.entry_no OR l.delta_seconds<>amount
                      OR NOT EXISTS (SELECT FROM leave_approval_evidence e WHERE e.request_id=c.workflow_id
                          AND e.original_leave_request_id=req)
                  ELSE TRUE END))
        OR NOT (current_state='PENDING' OR (current_state='APPROVED' AND consumed IS NOT NULL)
            OR (current_state='REJECTED' AND released IS NOT NULL)
            OR (current_state='CANCELLED' AND (released IS NOT NULL OR refunded IS NOT NULL))) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Unfunded or inconsistent compensatory leave';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER comp_request_ledger_guard AFTER INSERT ON compensatory_leave_ledger
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.leave_request_id IS NOT NULL)
    EXECUTE FUNCTION guard_comp_leave_outcome();
CREATE CONSTRAINT TRIGGER comp_request_workflow_guard AFTER UPDATE ON workflow_requests
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.request_type='LEAVE' AND OLD.status<>NEW.status
        AND NOT (OLD.status='DRAFT' AND NEW.status='CANCELLED'))
    EXECUTE FUNCTION guard_comp_leave_outcome();

-- The approved snapshot remains immutable. Only the effective mapping moves.
CREATE TABLE leave_current_days (
    request_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    original_shift_id bigint NOT NULL,
    scheduled_shift_id bigint NOT NULL,
    work_date date NOT NULL,
    slot varchar(20) NOT NULL,
    blocks_overlap boolean NOT NULL,
    working boolean GENERATED ALWAYS AS (false) STORED,
    PRIMARY KEY(request_id,original_shift_id),
    UNIQUE(request_id,employee_id,scheduled_shift_id),
    UNIQUE(request_id,employee_id,work_date,slot,scheduled_shift_id),
    FOREIGN KEY(request_id,employee_id,original_shift_id)
        REFERENCES leave_request_days(request_id,employee_id,scheduled_shift_id) ON DELETE CASCADE,
    FOREIGN KEY(scheduled_shift_id,employee_id,work_date,slot,working)
        REFERENCES scheduled_shifts(id,employee_id,work_date,slot,is_holiday),
    FOREIGN KEY(request_id,blocks_overlap) REFERENCES workflow_requests(id,leave_blocks_overlap) ON UPDATE CASCADE
);
INSERT INTO leave_current_days
SELECT request_id,employee_id,scheduled_shift_id,scheduled_shift_id,work_date,slot,blocks_overlap FROM leave_request_days;
CREATE UNIQUE INDEX uk_leave_current_slot ON leave_current_days(employee_id,work_date,slot) WHERE blocks_overlap;
DROP INDEX uk_leave_day_occupied_slot;

CREATE FUNCTION register_leave_day() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO leave_current_days VALUES
        (NEW.request_id,NEW.employee_id,NEW.scheduled_shift_id,NEW.scheduled_shift_id,NEW.work_date,NEW.slot,NEW.blocks_overlap);
    RETURN NULL;
END $$;
CREATE TRIGGER register_leave_day AFTER INSERT ON leave_request_days FOR EACH ROW EXECUTE FUNCTION register_leave_day();
CREATE TRIGGER current_leave_identity BEFORE UPDATE OF request_id,employee_id,original_shift_id ON leave_current_days
    FOR EACH ROW WHEN (ROW(OLD.request_id,OLD.employee_id,OLD.original_shift_id)
        IS DISTINCT FROM ROW(NEW.request_id,NEW.employee_id,NEW.original_shift_id))
    EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER current_leave_no_truncate BEFORE TRUNCATE ON leave_current_days
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

ALTER TABLE attendance_results DROP CONSTRAINT fk_attendance_result_leave_day,
    ADD CONSTRAINT fk_attendance_result_leave_day FOREIGN KEY(approved_leave_request_id,employee_id,scheduled_shift_id)
        REFERENCES leave_current_days(request_id,employee_id,scheduled_shift_id) ON DELETE RESTRICT;
ALTER TABLE attendance_issues DROP CONSTRAINT fk_attendance_issue_leave_day,
    ADD CONSTRAINT fk_attendance_issue_leave_day FOREIGN KEY(leave_request_id,employee_id,scheduled_shift_id)
        REFERENCES leave_current_days(request_id,employee_id,scheduled_shift_id) ON DELETE RESTRICT;
ALTER TABLE overtime_issues DROP CONSTRAINT fk_ot_issue_leave_day,
    ADD CONSTRAINT fk_ot_issue_leave_day FOREIGN KEY(leave_request_id,employee_id,leave_shift_id)
        REFERENCES leave_current_days(request_id,employee_id,scheduled_shift_id) ON DELETE RESTRICT;
DO $$
DECLARE old_fk name;
BEGIN
    SELECT conname INTO STRICT old_fk FROM pg_constraint WHERE conrelid='payroll_source_references'::regclass
        AND confrelid='leave_request_days'::regclass;
    EXECUTE format('ALTER TABLE payroll_source_references DROP CONSTRAINT %I',old_fk);
END $$;
ALTER TABLE payroll_source_references ADD CONSTRAINT fk_payroll_current_leave
    FOREIGN KEY(leave_request_id,employee_id,work_date,slot,scheduled_shift_id)
    REFERENCES leave_current_days(request_id,employee_id,work_date,slot,scheduled_shift_id);

CREATE TABLE leave_shift_corrections (
    request_id bigint NOT NULL,
    revision bigint NOT NULL CHECK(revision>0),
    request_key uuid NOT NULL UNIQUE,
    original_shift_id bigint NOT NULL,
    before_shift_id bigint NOT NULL REFERENCES scheduled_shifts(id),
    after_shift_id bigint NOT NULL REFERENCES scheduled_shifts(id),
    actor_id bigint NOT NULL REFERENCES user_accounts(id),
    reason varchar(2000) NOT NULL CHECK(btrim(reason)<>''),
    evidence_asset_id bigint NOT NULL REFERENCES document_assets(id),
    recorded_at timestamptz NOT NULL,
    PRIMARY KEY(request_id,revision),
    FOREIGN KEY(request_id,original_shift_id) REFERENCES leave_current_days(request_id,original_shift_id),
    CHECK(before_shift_id<>after_shift_id)
);
CREATE TRIGGER leave_correction_history BEFORE UPDATE OR DELETE ON leave_shift_corrections
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER leave_correction_no_truncate BEFORE TRUNCATE ON leave_shift_corrections
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION apply_leave_correction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    target bigint;
BEGIN
    SELECT target_employee_id INTO STRICT target FROM workflow_requests
        WHERE id=NEW.request_id AND status='APPROVED' AND request_type='LEAVE' FOR UPDATE;
    IF NEW.revision<>(SELECT coalesce(max(revision),0)+1 FROM leave_shift_corrections WHERE request_id=NEW.request_id) THEN
        RAISE EXCEPTION 'Stale Leave revision' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS (
        SELECT FROM scheduled_shifts a JOIN shift_revisions ar ON ar.id=a.shift_revision_id
        JOIN scheduled_shifts b ON b.id=NEW.before_shift_id JOIN shift_revisions br ON br.id=b.shift_revision_id
        JOIN leave_requests l ON l.request_id=NEW.request_id
        WHERE a.id=NEW.after_shift_id AND a.employee_id=target AND b.employee_id=target
          AND (a.work_date+ar.start_time) AT TIME ZONE a.business_timezone<=NEW.recorded_at
          AND (b.work_date+br.start_time) AT TIME ZONE b.business_timezone<=NEW.recorded_at
          AND (l.leave_type_code<>'COMPENSATORY_LEAVE' OR ar.end_time-ar.start_time=br.end_time-br.start_time)
          AND (l.leave_type_code<>'ANNUAL_LEAVE' OR EXISTS (SELECT FROM leave_entitlements e
              WHERE e.employee_id=target AND e.leave_year @> a.work_date AND e.leave_year @> b.work_date))
    ) THEN RAISE EXCEPTION 'Leave correction cannot change funded units' USING ERRCODE='23514'; END IF;
    UPDATE leave_current_days d SET scheduled_shift_id=s.id,work_date=s.work_date,slot=s.slot
    FROM scheduled_shifts s WHERE s.id=NEW.after_shift_id AND s.employee_id=target
        AND d.request_id=NEW.request_id AND d.original_shift_id=NEW.original_shift_id
        AND d.scheduled_shift_id=NEW.before_shift_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Stale Leave shift' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER apply_leave_correction BEFORE INSERT ON leave_shift_corrections
    FOR EACH ROW EXECUTE FUNCTION apply_leave_correction();

CREATE FUNCTION protect_current_leave_day() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN
        IF EXISTS (SELECT FROM leave_request_days WHERE request_id=OLD.request_id AND scheduled_shift_id=OLD.original_shift_id)
           AND NOT EXISTS (SELECT FROM leave_current_days WHERE request_id=OLD.request_id AND original_shift_id=OLD.original_shift_id)
        THEN RAISE EXCEPTION 'Missing effective Leave shift' USING ERRCODE='23514'; END IF;
    ELSIF NEW.scheduled_shift_id IS DISTINCT FROM coalesce(
        (SELECT after_shift_id FROM leave_shift_corrections WHERE request_id=NEW.request_id
            AND original_shift_id=NEW.original_shift_id ORDER BY revision DESC LIMIT 1),NEW.original_shift_id)
        AND EXISTS(SELECT FROM leave_current_days WHERE request_id=NEW.request_id AND original_shift_id=NEW.original_shift_id
                   AND scheduled_shift_id=NEW.scheduled_shift_id)
    THEN RAISE EXCEPTION 'Effective Leave requires correction evidence' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER protect_current_leave_day AFTER INSERT OR UPDATE OR DELETE ON leave_current_days
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION protect_current_leave_day();

CREATE TRIGGER a00_schedule_supersession_guard BEFORE INSERT OR UPDATE ON leave_current_days
    FOR EACH ROW EXECUTE FUNCTION guard_superseded_schedule_consumer();
CREATE VIEW leave_schedule_dependencies AS
SELECT employee_id,work_date FROM leave_request_days
UNION ALL
SELECT s.employee_id,s.work_date FROM leave_shift_corrections c JOIN scheduled_shifts s ON s.id=c.after_shift_id;

-- Keep the exact effective revision alongside the pinned shift.
CREATE VIEW leave_workflow_slots AS
SELECT d.request_id,d.employee_id,d.work_date,d.slot,d.scheduled_shift_id,l.leave_type_code,w.status,
       tstzrange((d.work_date+r.start_time) AT TIME ZONE s.business_timezone,
                 (d.work_date+r.end_time) AT TIME ZONE s.business_timezone,'[)') AS leave_span,
       d.original_shift_id,coalesce((SELECT max(revision) FROM leave_shift_corrections c
           WHERE c.request_id=d.request_id AND c.original_shift_id=d.original_shift_id),0) AS correction_revision
FROM leave_current_days d
JOIN leave_requests l USING (request_id,employee_id)
JOIN workflow_requests w ON w.id=d.request_id
JOIN scheduled_shifts s ON s.id=d.scheduled_shift_id
JOIN shift_revisions r ON r.id=s.shift_revision_id
WHERE w.status IN ('DRAFT','PENDING','APPROVED');

CREATE VIEW leave_resignation_exceptions AS
SELECT r.request_id AS resignation_id,r.approved_last_working_date,l.*
FROM resignation_requests r
JOIN workflow_requests w ON w.id=r.request_id AND w.status IN ('APPROVED','COMPLETED')
JOIN leave_workflow_slots l ON l.employee_id=r.target_employee_id
WHERE l.status IN ('PENDING','APPROVED') AND l.work_date>r.approved_last_working_date;

-- Input to processing only. Attendance resolves conflicting logs and Payroll applies WorkCreditPolicy.
CREATE VIEW leave_effective_slots AS
SELECT l.*,a.decision_id,a.approved_at,'EXCUSED_LEAVE'::text AS presence,
       'APPROVED_LEAVE'::text AS covering_reason,l.leave_type_code AS reason_code,
       l.leave_type_code IN ('ANNUAL_LEAVE','COMPENSATORY_LEAVE') AS payable
FROM leave_workflow_slots l
JOIN leave_approval_evidence a USING (request_id,employee_id)
JOIN employees e ON e.id=l.employee_id
WHERE l.status='APPROVED' AND (e.termination_date IS NULL OR l.work_date<=e.termination_date)
AND NOT EXISTS (SELECT FROM leave_resignation_exceptions x WHERE x.request_id=l.request_id
                AND x.scheduled_shift_id=l.scheduled_shift_id)
AND NOT EXISTS (SELECT FROM employee_status_periods p WHERE p.employee_id=l.employee_id
                AND p.status IN ('TEMPORARILY_INACTIVE','RESIGNED')
                AND daterange(p.effective_from,p.effective_to,'[)') @> l.work_date);

CREATE VIEW leave_overtime_overlaps AS
SELECT o.request_id AS overtime_id,o.id AS detail_id,w.status AS overtime_status,
       l.request_id,l.employee_id,l.scheduled_shift_id,l.status AS leave_status
FROM overtime_request_details o JOIN workflow_requests w ON w.id=o.request_id
JOIN leave_workflow_slots l ON l.employee_id=o.employee_id
WHERE w.status IN ('DRAFT','PENDING','APPROVED','COMPLETED')
AND l.leave_span && CASE WHEN w.status IN ('APPROVED','COMPLETED') THEN o.approved_span ELSE o.requested_span END;

CREATE FUNCTION guard_leave_integration() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    employee bigint;
    kind text;
    source bigint;
BEGIN
    IF TG_TABLE_NAME='employee_status_periods' THEN
        employee:=NEW.employee_id;
        kind:='TEMPORARY_INACTIVE';
        source:=NEW.source_request_id;
    ELSE
        employee:=NEW.target_employee_id;
        kind:=NEW.request_type;
        source:=NEW.id;
    END IF;
    PERFORM 1 FROM employees WHERE id=employee FOR NO KEY UPDATE;
    IF kind='RESIGNATION' THEN
        IF EXISTS (SELECT FROM leave_resignation_exceptions WHERE resignation_id=source) THEN
            RAISE EXCEPTION 'Resolve Leave after the last working date before completing resignation' USING ERRCODE='23514';
        END IF;
    ELSIF kind='TEMPORARY_INACTIVE' THEN
        IF EXISTS (SELECT FROM employee_status_periods p JOIN leave_workflow_slots l ON l.employee_id=p.employee_id
                   WHERE p.source_request_id=source AND p.status='TEMPORARILY_INACTIVE' AND l.status='APPROVED'
                   AND daterange(p.effective_from,p.effective_to,'[)') @> l.work_date) THEN
            RAISE EXCEPTION 'Resolve approved Leave before applying temporary inactivity' USING ERRCODE='23514';
        END IF;
    ELSIF kind='LEAVE' THEN
        IF EXISTS (SELECT FROM leave_resignation_exceptions WHERE request_id=source)
           OR EXISTS (SELECT FROM leave_workflow_slots l JOIN employee_status_periods p ON p.employee_id=l.employee_id
                      WHERE l.request_id=source AND l.status IN ('PENDING','APPROVED')
                      AND p.status IN ('TEMPORARILY_INACTIVE','RESIGNED')
                      AND daterange(p.effective_from,p.effective_to,'[)') @> l.work_date) THEN
            RAISE EXCEPTION 'Leave outside eligible employment period' USING ERRCODE='23514';
        END IF;
        IF EXISTS (SELECT FROM leave_overtime_overlaps WHERE request_id=source
                   AND leave_status IN ('PENDING','APPROVED') AND overtime_status IN ('APPROVED','COMPLETED')) THEN
            RAISE EXCEPTION 'Leave overlaps approved overtime' USING ERRCODE='23514';
        END IF;
    ELSIF EXISTS (SELECT FROM leave_overtime_overlaps WHERE overtime_id=source
                  AND overtime_status IN ('PENDING','APPROVED') AND leave_status='APPROVED') THEN
        RAISE EXCEPTION 'Overtime overlaps approved Leave' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER leave_workflow_integration AFTER UPDATE ON workflow_requests
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (OLD.status<>NEW.status AND
        ((NEW.request_type IN ('LEAVE','OVERTIME') AND NEW.status IN ('PENDING','APPROVED'))
         OR (NEW.request_type='RESIGNATION' AND NEW.status='COMPLETED')))
    EXECUTE FUNCTION guard_leave_integration();
CREATE CONSTRAINT TRIGGER leave_inactive_integration AFTER INSERT OR UPDATE ON employee_status_periods
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.status='TEMPORARILY_INACTIVE')
    EXECUTE FUNCTION guard_leave_integration();

-- Validate new consumption only. Existing results and snapshots remain historical evidence.
CREATE FUNCTION check_effective_leave_source() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    source bigint;
BEGIN
    IF TG_TABLE_NAME='attendance_results' THEN
        source:=NEW.approved_leave_request_id;
    ELSE
        source:=NEW.leave_request_id;
    END IF;
    PERFORM 1 FROM employees WHERE id=NEW.employee_id FOR NO KEY UPDATE;
    IF NOT EXISTS (SELECT FROM leave_effective_slots WHERE request_id=source
                   AND employee_id=NEW.employee_id AND scheduled_shift_id=NEW.scheduled_shift_id) THEN
        RAISE EXCEPTION 'Leave is not effective for the consumed shift' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER attendance_effective_leave AFTER INSERT ON attendance_results
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.approved_leave_request_id IS NOT NULL)
    EXECUTE FUNCTION check_effective_leave_source();
CREATE CONSTRAINT TRIGGER payroll_effective_leave AFTER INSERT ON payroll_source_references
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.leave_request_id IS NOT NULL)
    EXECUTE FUNCTION check_effective_leave_source();
ALTER TABLE payroll_work_credit_results ADD CONSTRAINT ck_leave_unpaid_zero_credit
    CHECK (reason_code<>'UNPAID_LEAVE' OR payable_normal_minutes=0) NOT VALID;

INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.view_protected','Tra cứu đơn nghỉ của đối tượng được bảo vệ','leave',true);
CREATE INDEX idx_leave_employee_history ON leave_requests(employee_id,request_id DESC);

-- Manual corrections reference a credited source or reverse a prior adjustment.
ALTER TABLE compensatory_leave_ledger
    ADD COLUMN adjustment_source_no bigint,
    ADD CONSTRAINT fk_comp_adjustment_source FOREIGN KEY(employee_id,adjustment_source_no)
        REFERENCES compensatory_leave_ledger(employee_id,entry_no),
    ADD CONSTRAINT ck_comp_adjustment_source CHECK (adjustment_source_no IS NULL OR
        (adjustment_source_no<entry_no AND evidence_asset_id IS NOT NULL AND
         (entry_kind='ADJUSTMENT' OR (entry_kind='REVERSAL' AND reverses_entry_no=adjustment_source_no))));
INSERT INTO permissions(code,name,module,active) VALUES
    ('leave.adjust_compensatory','Điều chỉnh và đảo giao dịch quỹ nghỉ bù','leave',true),
    ('leave.correct_request','Hiệu chỉnh lịch sử đơn nghỉ đã duyệt','leave',true);
