-- S06 exception review. Scope and protected-target grants remain explicit.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.resolve_exception', 'Xử lý ngoại lệ chấm công', 'attendance', true),
    ('attendance.resolve_exception_protected', 'Xử lý ngoại lệ chấm công cho đối tượng được bảo vệ', 'attendance', true);

-- A resolved issue still owns its evidence. Only a new run may detect it again.
CREATE UNIQUE INDEX uq_base_incomplete_issue ON attendance_issues(calculation_run_id, calculation_result_id)
    WHERE calculation_run_id IS NOT NULL AND code = 'INCOMPLETE';
CREATE UNIQUE INDEX uq_base_log_issue ON attendance_issues(calculation_run_id, log_id)
    WHERE calculation_run_id IS NOT NULL AND code IN ('UNMATCHED', 'UNSCHEDULED_ATTENDANCE');
CREATE UNIQUE INDEX uq_corrected_incomplete_issue ON attendance_issues(source_reconciliation_run_id, source_reconciliation_result_id)
    WHERE source_reconciliation_run_id IS NOT NULL AND code = 'INCOMPLETE';
CREATE UNIQUE INDEX uq_corrected_log_issue ON attendance_issues(source_reconciliation_run_id, log_id)
    WHERE source_reconciliation_run_id IS NOT NULL AND code IN ('UNMATCHED', 'UNSCHEDULED_ATTENDANCE');
