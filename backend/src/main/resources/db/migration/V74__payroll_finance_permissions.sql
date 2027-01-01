-- Owner approved: Finance action/scope matrix. Catalog only; no grants or Role activation.
DO $$ BEGIN
    IF EXISTS(SELECT FROM permissions WHERE code IN ('payroll.view_payment','payroll.reconcile_payment',
        'payroll.reverse_payment','payroll.view_adjustment','payroll.approve_adjustment',
        'payroll.create_close_exception','payroll.approve_close_exception','payroll.deliver_payslip','payroll.close_period')) THEN
        RAISE EXCEPTION 'Payroll Finance permission catalog collision; reconcile before migration';
    END IF;
END $$;
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('payroll.view_payment','Read payment instructions attempts reconciliation outstanding and close exceptions','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.reconcile_payment','Reconcile verified successful or reversed payments','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.reverse_payment','Record verified reversal of original successful payment','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.view_adjustment','Read adjustment proposal calculation decision and lineage','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.approve_adjustment','Independently approve or reject payroll adjustment','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.create_close_exception','Prepare versioned payroll close exception proposal','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.approve_close_exception','Independently approve or reject payroll close exception','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.deliver_payslip','Prepare verified secure payslip delivery and receipt','payroll',TRUE,'FLYWAY_FINANCE'),
('payroll.close_period','Request organization payroll period close subject to operational hold','payroll',TRUE,'FLYWAY_FINANCE');
