-- Approved, narrowly scoped configuration repair; no grants or baseline schema changes.
INSERT INTO permissions (code, name, module, active) VALUES
    ('attendance.repair_cycle_configuration', 'Khắc phục cấu hình chu kỳ chấm công', 'attendance', TRUE),
    ('attendance.repair_cycle_configuration_protected', 'Khắc phục chu kỳ cho đối tượng được bảo vệ', 'attendance', TRUE);
