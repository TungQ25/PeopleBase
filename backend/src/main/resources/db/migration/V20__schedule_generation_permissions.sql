-- Catalog only. Existing grants and protected-target rules are unchanged.
INSERT INTO permissions (code, name, module, active) VALUES
    ('attendance.generate_schedule', 'Sinh ca theo lịch đã gán', 'attendance', TRUE),
    ('attendance.generate_schedule_protected', 'Sinh ca cho đối tượng được bảo vệ', 'attendance', TRUE);
