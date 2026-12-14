-- S01 and S09 §16. Catalog only. Keep role, level and account grants unchanged.
INSERT INTO permissions(code, name, module, active) VALUES
    ('payroll.manage_pay_component', 'Quản trị danh mục thành phần lương', 'payroll', true),
    ('payroll.view_compensation', 'Xem mức lương và phụ cấp theo nhân viên', 'payroll', true),
    ('payroll.manage_compensation', 'Quản lý mức lương và phụ cấp theo nhân viên', 'payroll', true),
    ('payroll.update_protected', 'Cập nhật dữ liệu lương của đối tượng được bảo vệ', 'payroll', true);
