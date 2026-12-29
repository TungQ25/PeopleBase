-- Owner approved 28/12/2026. Only explicit non-SELF grants; no default grants.
DO $$ BEGIN
    IF EXISTS (SELECT FROM permissions WHERE code IN ('kpi.verify','kpi.override_score','kpi.lock_review',
        'kpi.correct_review','kpi.reroute_review','kpi.cancel_review')) THEN
        RAISE EXCEPTION 'KPI Review permission catalog collision; reconcile before migration';
    END IF;
END $$;
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('kpi.verify','Verify KPI actual and evidence','kpi',TRUE,'FLYWAY_KPI'),
('kpi.override_score','Override KPI score before lock','kpi',TRUE,'FLYWAY_KPI'),
('kpi.lock_review','Lock approved KPI review','kpi',TRUE,'FLYWAY_KPI'),
('kpi.correct_review','Prepare KPI review correction version','kpi',TRUE,'FLYWAY_KPI'),
('kpi.reroute_review','Reroute KPI review with explicit authority','kpi',TRUE,'FLYWAY_KPI'),
('kpi.cancel_review','Cancel unlocked KPI review','kpi',TRUE,'FLYWAY_KPI');
UPDATE permissions SET name='Read protected KPI assignment, progress and review' WHERE code='kpi.view_protected';
UPDATE permissions SET name='Write protected KPI assignment, progress and review' WHERE code='kpi.update_protected';
