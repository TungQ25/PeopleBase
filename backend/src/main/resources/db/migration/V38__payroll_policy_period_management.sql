-- S09 §16. V3 uses module.action. Reuse payroll.view and leave all grants unchanged.
INSERT INTO permissions(code, name, module, active) VALUES
    ('payroll.manage_work_credit_policy', 'Quản lý chính sách quy đổi công', 'payroll', true),
    ('payroll.manage_overtime_basis_policy', 'Quản lý căn cứ tính tiền làm thêm giờ', 'payroll', true),
    ('payroll.manage_policy', 'Quản lý chính sách lương', 'payroll', true),
    ('payroll.create_period', 'Tạo kỳ lương', 'payroll', true),
    ('payroll.manage_period', 'Quản lý kỳ lương', 'payroll', true),
    ('payroll.view_protected', 'Xem dữ liệu lương của đối tượng được bảo vệ', 'payroll', true);

-- S09 §16. Preserve V11 identity and settlement dates, including on OPEN periods.
CREATE TABLE payroll_period_metadata (
    period_id bigint NOT NULL REFERENCES payroll_periods(id),
    revision bigint NOT NULL CHECK (revision > 0),
    display_name varchar(150) NOT NULL CHECK (display_name = btrim(display_name) AND display_name <> ''),
    note varchar(1000) CHECK (note = btrim(note) AND note <> ''),
    changed_by_id bigint NOT NULL REFERENCES user_accounts(id),
    changed_at timestamptz NOT NULL CHECK (isfinite(changed_at)),
    PRIMARY KEY (period_id, revision)
);

CREATE FUNCTION guard_payroll_period_metadata() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM payroll_periods WHERE id=NEW.period_id AND status='OPEN' FOR UPDATE;
    IF NOT FOUND OR EXISTS (SELECT FROM payroll_source_snapshots WHERE period_id=NEW.period_id AND sealed)
       OR NEW.revision <> (SELECT coalesce(max(revision),0)+1 FROM payroll_period_metadata WHERE period_id=NEW.period_id)
    THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Expected next metadata revision on an open payroll period';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER payroll_metadata_open BEFORE INSERT ON payroll_period_metadata
    FOR EACH ROW EXECUTE FUNCTION guard_payroll_period_metadata();
CREATE TRIGGER payroll_metadata_history BEFORE UPDATE OR DELETE ON payroll_period_metadata
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER payroll_metadata_no_truncate BEFORE TRUNCATE ON payroll_period_metadata
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
