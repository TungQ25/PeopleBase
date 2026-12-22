-- S09 input permissions only. No account, role or management level receives a grant.
INSERT INTO permissions(code, name, module, active) VALUES
    ('payroll.view_input', 'Xem dữ liệu đầu vào kỳ lương', 'payroll', true),
    ('payroll.manage_input', 'Nhập dữ liệu đầu vào kỳ lương', 'payroll', true),
    ('payroll.import_input', 'Nhập dữ liệu bảo hiểm và thuế từ Excel', 'payroll', true),
    ('payroll.confirm_input', 'Xác nhận dữ liệu đầu vào kỳ lương', 'payroll', true);
