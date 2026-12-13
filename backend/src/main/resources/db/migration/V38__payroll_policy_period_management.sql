-- S09 §16. V3 uses module.action. Reuse payroll.view and leave all grants unchanged.
INSERT INTO permissions(code, name, module, active) VALUES
    ('payroll.manage_work_credit_policy', 'Quản lý chính sách quy đổi công', 'payroll', true),
    ('payroll.manage_overtime_basis_policy', 'Quản lý căn cứ tính tiền làm thêm giờ', 'payroll', true),
    ('payroll.manage_policy', 'Quản lý chính sách lương', 'payroll', true),
    ('payroll.create_period', 'Tạo kỳ lương', 'payroll', true),
    ('payroll.manage_period', 'Quản lý kỳ lương', 'payroll', true),
    ('payroll.view_protected', 'Xem dữ liệu lương của đối tượng được bảo vệ', 'payroll', true);
