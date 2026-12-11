-- S06 D06-03: normalize the schedule administration semantic to V3 module.action.
-- Approved for this catalog slice; grants remain an explicit access-administration action.
INSERT INTO permissions (code, name, module, active)
VALUES ('attendance.manage_schedule', 'Quản trị danh mục ca và lịch làm việc', 'attendance', TRUE);
