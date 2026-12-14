-- Approved Employee assignment administration; existing catalog grants are unchanged.
INSERT INTO permissions (code, name, module, active) VALUES
    ('attendance.manage_assignment', 'Quản trị gán lịch nhân viên', 'attendance', TRUE),
    ('attendance.manage_assignment_protected', 'Quản trị gán lịch đối tượng được bảo vệ', 'attendance', TRUE);
