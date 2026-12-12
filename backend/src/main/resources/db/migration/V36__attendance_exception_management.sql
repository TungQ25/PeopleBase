-- S06 exception review. Scope and protected-target grants remain explicit.
INSERT INTO permissions(code, name, module, active) VALUES
    ('attendance.resolve_exception', 'Xử lý ngoại lệ chấm công', 'attendance', true),
    ('attendance.resolve_exception_protected', 'Xử lý ngoại lệ chấm công cho đối tượng được bảo vệ', 'attendance', true);
