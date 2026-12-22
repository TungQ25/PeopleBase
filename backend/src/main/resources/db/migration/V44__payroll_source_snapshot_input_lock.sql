-- S09 permissions follow V3. No role or management-level grants.
INSERT INTO permissions(code, name, module, active) VALUES
    ('payroll.lock_input', 'Khóa đầu vào kỳ lương', 'payroll', true),
    ('payroll.unlock_input', 'Mở khóa đầu vào kỳ lương', 'payroll', true);

-- V37 finalized days cover BASE, CORRECTED and days without a shift.
-- Do not put their result IDs into the legacy V11 attendance_results FK.
CREATE TABLE payroll_snapshot_attendance_days (
    snapshot_id bigint NOT NULL,
    period_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    work_date date NOT NULL,
    work_day daterange GENERATED ALWAYS AS (daterange(work_date,work_date,'[]')) STORED,
    period_version_id bigint NOT NULL,
    PRIMARY KEY(snapshot_id,employee_id,work_date),
    FOREIGN KEY(snapshot_id,period_id) REFERENCES payroll_source_snapshots(id,period_id),
    FOREIGN KEY(period_id, PERIOD work_day) REFERENCES payroll_periods(id, PERIOD period_span),
    FOREIGN KEY(period_version_id,employee_id,work_date)
        REFERENCES attendance_finalized_days(period_version_id,employee_id,work_date)
);
CREATE TRIGGER payroll_snapshot_day_membership BEFORE INSERT OR UPDATE OR DELETE
    ON payroll_snapshot_attendance_days FOR EACH ROW EXECUTE FUNCTION protect_payroll_snapshot_membership();

CREATE FUNCTION check_payroll_snapshot_day() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM attendance_period_versions v JOIN attendance_periods p ON p.id=v.period_id
        WHERE v.id=NEW.period_version_id AND p.state='FINALIZED'
            AND p.current_finalized_version_no=v.version_no FOR SHARE OF p;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Payroll capture requires current finalized attendance';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER payroll_snapshot_day_current BEFORE INSERT OR UPDATE ON payroll_snapshot_attendance_days
    FOR EACH ROW EXECUTE FUNCTION check_payroll_snapshot_day();

-- Keep the full payload out of V11's per-membership identity comparison.
-- Existing snapshots have no manifest. Never reconstruct their historical inputs from current rows.
CREATE TABLE payroll_snapshot_manifests (
    snapshot_id bigint PRIMARY KEY REFERENCES payroll_source_snapshots(id),
    format_version integer NOT NULL CHECK (format_version=1),
    source_bytes bytea NOT NULL CHECK (octet_length(source_bytes)>0),
    fingerprint bytea GENERATED ALWAYS AS (sha256(source_bytes)) STORED,
    reference_count integer NOT NULL CHECK (reference_count>0),
    day_count integer NOT NULL CHECK (day_count>0)
);

CREATE FUNCTION guard_payroll_manifest() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Payroll manifest is immutable';
    END IF;
    PERFORM 1 FROM payroll_source_snapshots
        WHERE id=NEW.snapshot_id AND NOT sealed FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Payroll manifest requires an unsealed snapshot';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER payroll_manifest_history BEFORE INSERT OR UPDATE OR DELETE ON payroll_snapshot_manifests
    FOR EACH ROW EXECUTE FUNCTION guard_payroll_manifest();

-- Never commit a standalone new manifest. V43 sets the first cutoff during the period transition.
CREATE FUNCTION check_payroll_manifest_lock() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM payroll_source_snapshots s JOIN payroll_periods p ON p.id=s.period_id
        WHERE s.id=NEW.snapshot_id AND s.sealed AND p.input_snapshot_id=s.id AND p.status='INPUT_LOCKED'
          AND p.first_input_locked_at IS NOT NULL AND NOT p.input_lock_history_unknown
          AND s.content_revision=NEW.reference_count+NEW.day_count
          AND NEW.reference_count=(SELECT count(*) FROM payroll_source_references WHERE snapshot_id=s.id)
          AND NEW.day_count=(SELECT count(*) FROM payroll_snapshot_attendance_days WHERE snapshot_id=s.id)
          AND NOT EXISTS (
              SELECT FROM payroll_source_references r JOIN kpi_bonus_proposals b ON b.id=r.bonus_proposal_id
              JOIN kpi_bonus_decisions d ON d.id=b.approval_decision_id
              WHERE r.snapshot_id=s.id AND d.decided_at>=p.first_input_locked_at)
    ) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Payroll snapshot requires complete membership and input lock';
    END IF;
    RETURN NULL;
END;
$$;
CREATE CONSTRAINT TRIGGER payroll_manifest_lock AFTER INSERT ON payroll_snapshot_manifests
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_payroll_manifest_lock();
