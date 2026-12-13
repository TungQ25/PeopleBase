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
