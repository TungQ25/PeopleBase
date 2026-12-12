-- S06 create/approve codes use V3's module.action format. No grants.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.create_missing_request', 'Gửi yêu cầu bổ sung chấm công', 'attendance', true),
    ('attendance.approve_missing_request', 'Duyệt yêu cầu bổ sung chấm công', 'attendance', true);
