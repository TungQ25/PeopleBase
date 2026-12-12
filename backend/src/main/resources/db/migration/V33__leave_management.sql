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

-- Only the confirmed transfer is admitted. V8 request/reserve/refund gates stay closed.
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
    DROP CONSTRAINT ck_leave_ledger_operational_posting_hold,
    ADD COLUMN carry_source_id BIGINT UNIQUE REFERENCES leave_year_transfers(source_id),
    ADD CONSTRAINT ck_leave_ledger_operational_posting_hold CHECK (
        (transaction_kind IN ('ACCRUAL','ADJUSTMENT','REVERSAL') AND carry_source_id IS NULL)
        OR (transaction_kind='CARRY_FORWARD' AND carry_source_id IS NOT NULL AND days>0
            AND related_leave_request_id IS NULL)
    );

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
