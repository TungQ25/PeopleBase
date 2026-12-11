-- Approved read-only preview permissions; no grants and no authority to materialize shifts.
INSERT INTO permissions (code, name, module, active) VALUES
    ('attendance.preview_schedule', 'Xem trước lịch làm việc theo ngày', 'attendance', TRUE),
    ('attendance.preview_schedule_protected', 'Xem trước lịch đối tượng được bảo vệ', 'attendance', TRUE);
