-- S06 §23. V3 accepts module.action codes. Grants remain explicit.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.manage_period', 'Quản lý kỳ công', 'attendance', true),
    ('attendance.manage_period_protected', 'Quản lý kỳ công cho đối tượng được bảo vệ', 'attendance', true),
    ('attendance.finalize_period', 'Chốt kỳ công', 'attendance', true),
    ('attendance.finalize_period_protected', 'Chốt kỳ công cho đối tượng được bảo vệ', 'attendance', true),
    ('attendance.reopen_period', 'Mở lại kỳ công', 'attendance', true),
    ('attendance.reopen_period_protected', 'Mở lại kỳ công cho đối tượng được bảo vệ', 'attendance', true);

-- V7 protects publication and reopening. OPEN is initial only, even before first publication.
CREATE FUNCTION reject_attendance_period_reset() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'An attendance period cannot return to OPEN';
END $$;

CREATE TRIGGER attendance_period_no_reset
    BEFORE UPDATE ON attendance_periods
    FOR EACH ROW WHEN (OLD.state <> 'OPEN' AND NEW.state = 'OPEN')
    EXECUTE FUNCTION reject_attendance_period_reset();
