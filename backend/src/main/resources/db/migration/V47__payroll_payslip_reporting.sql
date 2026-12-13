-- M03 adds capabilities only. Role/level/account grants remain operator-owned.
INSERT INTO permissions(code,name,module,active) VALUES
    ('payroll.view_payslip','Xem chi tiết phiếu lương theo phạm vi','payroll',true),
    ('payroll.view_report','Xem báo cáo lương theo phạm vi','payroll',true);
