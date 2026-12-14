-- Effective rights may move; approved requests, ledger entries and rollover caps never change.
CREATE TABLE leave_compensatory_corrections (
    request_key UUID PRIMARY KEY REFERENCES leave_shift_corrections(request_key) DEFERRABLE INITIALLY DEFERRED,
    employee_id BIGINT NOT NULL REFERENCES compensatory_leave_accounts(employee_id),
    old_seconds NUMERIC NOT NULL CHECK(old_seconds>0),
    new_seconds NUMERIC NOT NULL CHECK(new_seconds>0),
    entry_no BIGINT,
    CHECK((old_seconds=new_seconds)=(entry_no IS NULL)),
    FOREIGN KEY(employee_id,entry_no) REFERENCES compensatory_leave_ledger(employee_id,entry_no)
);
CREATE TRIGGER comp_leave_correction_immutable BEFORE UPDATE OR DELETE ON leave_compensatory_corrections
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER comp_leave_correction_no_truncate BEFORE TRUNCATE ON leave_compensatory_corrections
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
CREATE FUNCTION check_comp_leave_correction() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE c leave_shift_corrections%ROWTYPE; f leave_compensatory_corrections%ROWTYPE;
BEGIN
    SELECT * INTO STRICT c FROM leave_shift_corrections WHERE request_key=NEW.request_key;
    IF NOT EXISTS(SELECT FROM leave_requests WHERE request_id=c.request_id AND leave_type_code='COMPENSATORY_LEAVE') THEN
        IF EXISTS(SELECT FROM leave_compensatory_corrections WHERE request_key=c.request_key) THEN
            RAISE EXCEPTION 'Unexpected compensatory correction' USING ERRCODE='23514';
        END IF;
        RETURN NULL;
    END IF;
    SELECT * INTO STRICT f FROM leave_compensatory_corrections WHERE request_key=c.request_key;
    IF NOT EXISTS(SELECT FROM scheduled_shifts b JOIN shift_revisions br ON br.id=b.shift_revision_id
        JOIN scheduled_shifts a ON a.id=c.after_shift_id JOIN shift_revisions ar ON ar.id=a.shift_revision_id
        WHERE b.id=c.before_shift_id AND b.employee_id=f.employee_id AND a.employee_id=f.employee_id
          AND f.old_seconds=extract(epoch FROM (br.end_time-br.start_time))
          AND f.new_seconds=extract(epoch FROM (ar.end_time-ar.start_time)))
      OR (f.entry_no IS NOT NULL AND NOT EXISTS(SELECT FROM compensatory_leave_ledger l WHERE l.employee_id=f.employee_id
        AND l.entry_no=f.entry_no AND l.entry_kind='ADJUSTMENT' AND l.adjustment_source_no IS NULL
        AND l.leave_request_id IS NULL AND l.delta_seconds=f.old_seconds-f.new_seconds AND l.actor_id=c.actor_id
        AND l.reason=c.reason AND l.evidence_asset_id=c.evidence_asset_id
        AND l.idempotency_key='leave:comp:correction:'||c.request_key::text)) THEN
        RAISE EXCEPTION 'Unfunded compensatory Leave correction' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER comp_leave_correction_valid AFTER INSERT ON leave_compensatory_corrections
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_comp_leave_correction();
CREATE CONSTRAINT TRIGGER leave_comp_correction_funded AFTER INSERT ON leave_shift_corrections
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_comp_leave_correction();
CREATE FUNCTION check_comp_correction_ledger() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT FROM leave_compensatory_corrections WHERE employee_id=NEW.employee_id AND entry_no=NEW.entry_no
        AND NEW.idempotency_key='leave:comp:correction:'||request_key::text) THEN
        RAISE EXCEPTION 'Unlinked compensatory correction entry' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER comp_correction_ledger_linked AFTER INSERT ON compensatory_leave_ledger
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN(NEW.idempotency_key LIKE 'leave:comp:correction:%')
    EXECUTE FUNCTION check_comp_correction_ledger();
CREATE FUNCTION guard_comp_correction_reversal() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT FROM leave_compensatory_corrections WHERE employee_id=NEW.employee_id AND entry_no=NEW.reverses_entry_no) THEN
        RAISE EXCEPTION 'Reverse the compensatory Leave correction, not its ledger entry' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER comp_correction_reversal_guard BEFORE INSERT ON compensatory_leave_ledger
    FOR EACH ROW WHEN(NEW.entry_kind='REVERSAL') EXECUTE FUNCTION guard_comp_correction_reversal();

ALTER TABLE leave_balance_transactions ADD COLUMN correction_key UUID
    REFERENCES leave_shift_corrections(request_key) DEFERRABLE INITIALLY DEFERRED;
CREATE TABLE leave_correction_funding (
    sequence_no BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    request_key UUID PRIMARY KEY REFERENCES leave_shift_corrections(request_key) DEFERRABLE INITIALLY DEFERRED,
    source_id BIGINT NOT NULL REFERENCES leave_entitlements(id),
    target_id BIGINT NOT NULL REFERENCES leave_entitlements(id),
    credit_id BIGINT NOT NULL REFERENCES leave_entitlements(id),
    credit_no BIGINT,
    debit_no BIGINT NOT NULL,
    credited NUMERIC NOT NULL CHECK(credited>=0 AND credited<=0.5),
    CHECK(source_id<>target_id), CHECK((credited=0)=(credit_no IS NULL)),
    FOREIGN KEY(credit_id,credit_no) REFERENCES leave_balance_transactions(entitlement_id,entry_no),
    FOREIGN KEY(target_id,debit_no) REFERENCES leave_balance_transactions(entitlement_id,entry_no)
);
CREATE TABLE leave_correction_carry_routes (
    request_key UUID NOT NULL REFERENCES leave_correction_funding(request_key) DEFERRABLE INITIALLY DEFERRED,
    source_id BIGINT NOT NULL REFERENCES leave_year_transfers(source_id),
    target_id BIGINT NOT NULL REFERENCES leave_entitlements(id),
    days NUMERIC NOT NULL CHECK(days>=0 AND days<=0.5),
    PRIMARY KEY(request_key,source_id)
);
CREATE TRIGGER correction_funding_immutable BEFORE UPDATE OR DELETE ON leave_correction_funding
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER correction_funding_no_truncate BEFORE TRUNCATE ON leave_correction_funding
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER correction_route_immutable BEFORE UPDATE OR DELETE ON leave_correction_carry_routes
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER correction_route_no_truncate BEFORE TRUNCATE ON leave_correction_carry_routes
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE FUNCTION check_leave_correction_funding() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE c leave_shift_corrections%ROWTYPE; f leave_correction_funding%ROWTYPE;
    source_year BIGINT; target_year BIGINT; destination BIGINT; amount NUMERIC:=0.5;
    t leave_year_transfers%ROWTYPE; route leave_correction_carry_routes%ROWTYPE; hops INT:=0;
BEGIN
    SELECT * INTO STRICT c FROM leave_shift_corrections WHERE request_key=NEW.request_key;
    IF NOT EXISTS(SELECT FROM leave_requests WHERE request_id=c.request_id AND leave_type_code='ANNUAL_LEAVE') THEN
        IF EXISTS(SELECT FROM leave_correction_funding WHERE request_key=c.request_key) THEN
            RAISE EXCEPTION 'Unexpected annual funding' USING ERRCODE='23514';
        END IF;
        RETURN NULL;
    END IF;
    SELECT e.id INTO STRICT source_year FROM leave_entitlements e JOIN scheduled_shifts s
      ON s.employee_id=e.employee_id AND e.leave_year @> s.work_date WHERE s.id=c.before_shift_id;
    SELECT e.id INTO STRICT target_year FROM leave_entitlements e JOIN scheduled_shifts s
      ON s.employee_id=e.employee_id AND e.leave_year @> s.work_date WHERE s.id=c.after_shift_id;
    IF source_year=target_year THEN
        IF EXISTS(SELECT FROM leave_correction_funding WHERE request_key=c.request_key) THEN
            RAISE EXCEPTION 'Unnecessary annual funding' USING ERRCODE='23514';
        END IF;
        RETURN NULL;
    END IF;
    SELECT * INTO STRICT f FROM leave_correction_funding WHERE request_key=c.request_key;
    destination:=source_year;
    LOOP
        SELECT * INTO t FROM leave_year_transfers WHERE source_id=destination FOR UPDATE;
        EXIT WHEN NOT FOUND;
        hops:=hops+1;
        amount:=least(amount,greatest(0,t.cap-t.transferred
          -coalesce((SELECT sum(credited) FROM leave_reservation_settlements WHERE source_id=t.source_id),0)
          -coalesce((SELECT sum(r.days) FROM leave_correction_carry_routes r
              JOIN leave_correction_funding prior ON prior.request_key=r.request_key
              WHERE r.source_id=t.source_id AND prior.sequence_no<f.sequence_no),0)));
        SELECT * INTO STRICT route FROM leave_correction_carry_routes WHERE request_key=c.request_key AND source_id=destination;
        IF route.target_id<>t.target_id OR route.days<>amount THEN
            RAISE EXCEPTION 'Invalid frozen carry cap' USING ERRCODE='23514';
        END IF;
        destination:=t.target_id;
    END LOOP;
    IF (SELECT count(*) FROM leave_correction_carry_routes WHERE request_key=c.request_key)<>hops
      OR f.source_id<>source_year OR f.target_id<>target_year OR f.credit_id<>destination OR f.credited<>amount
      OR EXISTS(SELECT FROM leave_year_transfers WHERE source_id=target_year)
      OR NOT EXISTS(SELECT FROM leave_balance_transactions l WHERE l.entitlement_id=target_year AND l.entry_no=f.debit_no
          AND l.days=-0.5 AND l.correction_key=c.request_key AND l.transaction_kind='ADJUSTMENT'
          AND l.related_leave_request_id=c.request_id AND l.actor_id=c.actor_id AND l.evidence_asset_id=c.evidence_asset_id)
      OR (amount>0 AND NOT EXISTS(SELECT FROM leave_balance_transactions l WHERE l.entitlement_id=destination AND l.entry_no=f.credit_no
          AND l.days=amount AND l.correction_key=c.request_key AND l.transaction_kind='ADJUSTMENT'
          AND l.related_leave_request_id=c.request_id AND l.actor_id=c.actor_id AND l.evidence_asset_id=c.evidence_asset_id))
    THEN RAISE EXCEPTION 'Incomplete cross-year Leave correction' USING ERRCODE='23514'; END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_correction_funded AFTER INSERT ON leave_shift_corrections
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_leave_correction_funding();
CREATE CONSTRAINT TRIGGER leave_correction_funding_valid AFTER INSERT ON leave_correction_funding
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_leave_correction_funding();
CREATE CONSTRAINT TRIGGER leave_correction_route_valid AFTER INSERT ON leave_correction_carry_routes
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_leave_correction_funding();

CREATE FUNCTION check_leave_correction_entry() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS(SELECT FROM leave_correction_funding f JOIN leave_shift_corrections c USING(request_key)
        WHERE f.request_key=NEW.correction_key AND c.actor_id=NEW.actor_id AND c.reason=NEW.reason
          AND c.evidence_asset_id=NEW.evidence_asset_id AND c.request_id=NEW.related_leave_request_id
          AND NEW.transaction_kind='ADJUSTMENT' AND ((f.credit_id=NEW.entitlement_id AND f.credit_no=NEW.entry_no AND NEW.days=f.credited)
            OR (f.target_id=NEW.entitlement_id AND f.debit_no=NEW.entry_no AND NEW.days=-0.5))) THEN
        RAISE EXCEPTION 'Unlinked correction ledger entry' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_correction_entry_valid AFTER INSERT ON leave_balance_transactions
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN(NEW.correction_key IS NOT NULL)
    EXECUTE FUNCTION check_leave_correction_entry();

CREATE FUNCTION guard_leave_correction_reversal() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS(SELECT FROM leave_balance_transactions WHERE entitlement_id=NEW.entitlement_id
        AND entry_no=NEW.reverses_entry_no AND correction_key IS NOT NULL) THEN
        RAISE EXCEPTION 'Reverse the Leave correction, not its funding entry' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER leave_correction_reversal_guard BEFORE INSERT ON leave_balance_transactions
    FOR EACH ROW WHEN(NEW.transaction_kind='REVERSAL') EXECUTE FUNCTION guard_leave_correction_reversal();

CREATE VIEW compensatory_reconciliation_sources AS
SELECT b.employee_id,b.detail_id,b.confirmation_id,b.work_date,
    CASE WHEN v.outcome_status='CONFIRMED_NO_OVERTIME' OR b.compensation_outcome='PAID' THEN 0
        ELSE b.credit_seconds END expected_seconds,
    overtime_credit_net(b.detail_id) net_seconds
FROM overtime_benefit_sources b JOIN overtime_confirmation_versions v ON v.id=b.confirmation_id
JOIN attendance_periods p ON p.id=b.period_id AND p.state<>'FINALIZED'
WHERE NOT b.blocked AND overtime_live_calculation(b.calculation_id)
  AND (v.outcome_status='CONFIRMED_NO_OVERTIME' OR b.compensation_outcome='PAID' OR b.credit_seconds IS NOT NULL)
  AND NOT EXISTS(SELECT FROM payroll_source_references WHERE ot_confirmation_id=b.confirmation_id)
  AND NOT EXISTS(SELECT FROM kpi_evidence WHERE overtime_confirmation_id=b.confirmation_id);

CREATE TABLE compensatory_reconciliations (
    request_key UUID PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES compensatory_leave_accounts(employee_id),
    confirmation_id BIGINT NOT NULL REFERENCES overtime_confirmation_versions(id),
    detail_id BIGINT NOT NULL REFERENCES overtime_request_details(id),
    actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
    net_before NUMERIC NOT NULL CHECK(net_before>=0),
    expected_seconds NUMERIC NOT NULL CHECK(expected_seconds>=0),
    delta_seconds NUMERIC NOT NULL,
    entry_no BIGINT,
    available_after NUMERIC NOT NULL CHECK(available_after>=0),
    evidence_asset_id BIGINT NOT NULL REFERENCES document_assets(id),
    reason VARCHAR(2000) NOT NULL CHECK(btrim(reason)<>''),
    recorded_at TIMESTAMPTZ NOT NULL CHECK(isfinite(recorded_at)),
    CHECK(delta_seconds=expected_seconds-net_before), CHECK((delta_seconds=0)=(entry_no IS NULL)),
    FOREIGN KEY(employee_id,entry_no) REFERENCES compensatory_leave_ledger(employee_id,entry_no)
);
CREATE TRIGGER comp_reconciliation_immutable BEFORE UPDATE OR DELETE ON compensatory_reconciliations
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER comp_reconciliation_no_truncate BEFORE TRUNCATE ON compensatory_reconciliations
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
CREATE FUNCTION check_comp_reconciliation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM employees WHERE id=NEW.employee_id FOR NO KEY UPDATE;
    IF NOT EXISTS(SELECT FROM compensatory_reconciliation_sources s
        JOIN overtime_confirmation_versions v ON v.id=s.confirmation_id
        WHERE s.confirmation_id=NEW.confirmation_id AND s.detail_id=NEW.detail_id AND s.employee_id=NEW.employee_id
          AND s.expected_seconds=NEW.expected_seconds AND s.net_seconds=NEW.expected_seconds AND v.confirmed_at<=NEW.recorded_at)
      OR (NEW.entry_no IS NOT NULL AND NOT EXISTS(SELECT FROM compensatory_leave_ledger l
          WHERE l.employee_id=NEW.employee_id AND l.entry_no=NEW.entry_no AND l.actor_id=NEW.actor_id
            AND l.entry_kind IN ('ADJUSTMENT','CREDIT') AND l.delta_seconds=NEW.delta_seconds
            AND l.reason=NEW.reason AND l.evidence_asset_id=NEW.evidence_asset_id
            AND ((l.entry_kind='CREDIT' AND l.confirmation_id=NEW.confirmation_id)
              OR (l.entry_kind='ADJUSTMENT' AND EXISTS(SELECT FROM compensatory_leave_ledger root
                  JOIN overtime_postings p ON p.id=root.posting_id AND p.detail_id=NEW.detail_id
                  WHERE root.employee_id=l.employee_id AND root.entry_no=l.adjustment_source_no AND root.entry_kind='CREDIT')))
            AND l.available_after::numeric*60+l.remainder_after=NEW.available_after
            AND l.idempotency_key='leave:comp:reconcile:'||NEW.request_key::text))
      OR (NEW.entry_no IS NULL AND NEW.available_after<>coalesce((SELECT available_after::numeric*60+remainder_after
          FROM compensatory_leave_ledger WHERE employee_id=NEW.employee_id ORDER BY entry_no DESC LIMIT 1),0))
    THEN RAISE EXCEPTION 'Invalid authoritative compensatory reconciliation' USING ERRCODE='23514'; END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER comp_reconciliation_valid AFTER INSERT ON compensatory_reconciliations
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_comp_reconciliation();

CREATE OR REPLACE FUNCTION guard_ot_benefit() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.posting_kind='GRANT' AND (NOT EXISTS (
        SELECT FROM overtime_benefit_sources b WHERE b.confirmation_id=NEW.confirmation_id
            AND NOT b.blocked AND overtime_live_calculation(b.calculation_id))
        OR (NEW.compensation_type='PAID' AND overtime_credit_net(NEW.detail_id)<>0)
        OR EXISTS(SELECT FROM overtime_postings prior WHERE prior.detail_id=NEW.detail_id
            AND prior.compensation_type='PAID' AND prior.posting_kind='GRANT'
            AND NOT EXISTS(SELECT FROM overtime_postings r WHERE r.reverses_posting_id=prior.id)))
    THEN RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Stale, blocked or unreconciled OT benefit'; END IF;
    IF NEW.posting_kind='REVERSAL' AND EXISTS (
        SELECT FROM payroll_source_references WHERE ot_posting_id=NEW.reverses_posting_id
    ) THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Reconcile payroll before reversal'; END IF;
    RETURN NEW;
END $$;
CREATE OR REPLACE VIEW overtime_payroll_sources AS
    SELECT b.*,'OVERTIME_PAY'::text AS component_code FROM overtime_benefit_sources b
    WHERE compensation_outcome='PAID' AND confirmed_seconds>0 AND posting_id IS NOT NULL
      AND reversal_id IS NULL AND NOT blocked AND overtime_live_calculation(calculation_id)
      AND overtime_credit_net(detail_id)=0;

CREATE OR REPLACE FUNCTION apply_leave_correction() RETURNS trigger LANGUAGE plpgsql AS $$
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
    ) THEN RAISE EXCEPTION 'Leave correction cannot change funded units' USING ERRCODE='23514'; END IF;
    UPDATE leave_current_days d SET scheduled_shift_id=s.id,work_date=s.work_date,slot=s.slot
    FROM scheduled_shifts s WHERE s.id=NEW.after_shift_id AND s.employee_id=target
        AND d.request_id=NEW.request_id AND d.original_shift_id=NEW.original_shift_id
        AND d.scheduled_shift_id=NEW.before_shift_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Stale Leave shift' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END $$;
CREATE OR REPLACE FUNCTION validate_leave_settlement() RETURNS TRIGGER LANGUAGE plpgsql AS $$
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
        due:=least(due,transfer.cap-transfer.transferred-coalesce((SELECT sum(days) FROM leave_correction_carry_routes WHERE source_id=NEW.source_id),0)-coalesce((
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

CREATE OR REPLACE FUNCTION protect_ot_unconfirmation_source() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    source_period BIGINT;
BEGIN
    SELECT c.period_id INTO source_period FROM overtime_request_details d
        JOIN overtime_confirmation_versions c ON c.detail_id = d.id AND c.version_no = d.current_confirmation_no
    WHERE d.id = NEW.detail_id AND d.current_confirmation_no = NEW.confirmation_no AND c.confirmed_at <= NEW.occurred_at
    FOR UPDATE OF d;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'UNCONFIRM must cite the current stable Overtime version';
    END IF;
    PERFORM FROM attendance_periods WHERE id = source_period AND state <> 'FINALIZED' FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Reopen the Attendance period before UNCONFIRM';
    END IF;
    IF EXISTS (
        SELECT FROM overtime_postings p JOIN overtime_confirmation_versions c ON c.id = p.confirmation_id
        WHERE c.detail_id = NEW.detail_id AND c.version_no = NEW.confirmation_no AND p.posting_kind = 'GRANT' AND p.compensation_type='PAID'
            AND NOT EXISTS (SELECT FROM overtime_postings r WHERE r.reverses_posting_id = p.id)
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Reverse or reconcile the original posting before UNCONFIRM';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION overtime_lifecycle_eligible(employee BIGINT, day DATE) RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
 SELECT EXISTS(SELECT FROM employees e WHERE e.id=employee AND e.actual_join_date<=day AND e.onboarding_closed_at IS NULL
   AND (e.termination_date IS NULL OR day<=e.termination_date)
   AND NOT EXISTS(SELECT FROM employee_status_periods p WHERE p.employee_id=e.id AND p.status IN ('TEMPORARILY_INACTIVE','RESIGNED')
      AND daterange(p.effective_from,p.effective_to,'[)') @> day)
   AND NOT EXISTS(SELECT FROM temporary_inactive_requests r JOIN workflow_requests w ON w.id=r.request_id
      WHERE r.target_employee_id=e.id AND w.status IN ('APPROVED','APPLIED','COMPLETED')
        AND day BETWEEN r.start_date AND coalesce(r.actual_end_date,r.end_date))
   AND NOT EXISTS(SELECT FROM resignation_requests r JOIN workflow_requests w ON w.id=r.request_id
      WHERE r.target_employee_id=e.id AND w.status IN ('APPROVED','COMPLETED') AND (r.approved_last_working_date IS NULL OR day>r.approved_last_working_date)))
$$;
CREATE OR REPLACE VIEW overtime_benefit_sources AS
SELECT d.request_id,d.id AS detail_id,d.employee_id,d.work_date,d.policy_id,d.day_context,
    v.id AS confirmation_id,v.version_no,v.calculation_id,v.confirmed_seconds,v.compensation_outcome,
    v.confirmed_period,v.window_id,v.period_id,v.adjustment_asset_id,v.effective_in_match_id,v.effective_out_match_id,
    w.paid_multiplier,w.compensatory_policy_id,p.credit_minutes_per_ot_minute,
    v.confirmed_seconds*p.credit_minutes_per_ot_minute AS credit_seconds,
    g.id AS posting_id,r.id AS reversal_id,
    EXISTS(SELECT FROM overtime_issues i WHERE i.detail_id=d.id AND i.blocking AND i.resolved_at IS NULL)
        OR EXISTS(SELECT FROM overtime_resignation_exceptions x WHERE x.detail_id=d.id)
        OR EXISTS(SELECT FROM workflow_issues i WHERE i.request_id=d.request_id AND i.blocking AND i.state='OPEN') OR (v.confirmed_seconds>0 AND NOT overtime_lifecycle_eligible(d.employee_id,d.work_date)) AS blocked
FROM overtime_request_details d JOIN workflow_requests h ON h.id=d.request_id AND h.status IN ('APPROVED','COMPLETED')
JOIN overtime_confirmation_versions v ON v.detail_id=d.id AND v.version_no=d.current_confirmation_no
JOIN overtime_windows w ON w.id=v.window_id
LEFT JOIN compensatory_policies p ON p.id=w.compensatory_policy_id AND p.effective_period @> d.work_date
LEFT JOIN overtime_postings g ON g.confirmation_id=v.id AND g.posting_kind='GRANT'
LEFT JOIN overtime_postings r ON r.reverses_posting_id=g.id;

CREATE OR REPLACE VIEW leave_effective_slots AS
SELECT l.*,a.decision_id,a.approved_at,'EXCUSED_LEAVE'::text AS presence,
       'APPROVED_LEAVE'::text AS covering_reason,l.leave_type_code AS reason_code,
       l.leave_type_code IN ('ANNUAL_LEAVE','COMPENSATORY_LEAVE') AS payable
FROM leave_workflow_slots l
JOIN leave_approval_evidence a USING (request_id,employee_id)
JOIN employees e ON e.id=l.employee_id
WHERE l.status='APPROVED' AND e.actual_join_date<=l.work_date AND e.onboarding_closed_at IS NULL AND (e.termination_date IS NULL OR l.work_date<=e.termination_date)
AND NOT EXISTS (SELECT FROM leave_resignation_exceptions x WHERE x.request_id=l.request_id
                AND x.scheduled_shift_id=l.scheduled_shift_id)
AND NOT EXISTS (SELECT FROM employee_status_periods p WHERE p.employee_id=l.employee_id
                AND p.status IN ('TEMPORARILY_INACTIVE','RESIGNED')
                AND daterange(p.effective_from,p.effective_to,'[)') @> l.work_date);
