-- Manual Resignation workflow. Entitlements require separate authorization decisions.
INSERT INTO permissions(code,name,module,active,created_by)
VALUES ('resignation.create_self','Request own resignation','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.create_for_others','Request resignation for others','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.update_draft','Edit own resignation draft','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.submit','Submit resignation','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.cancel','Cancel resignation','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.decide_manager','Decide resignation as manager','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.decide_hr','Decide resignation as HR','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.reroute','Recheck resignation routing','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION'),
       ('resignation.reconcile','Reconcile resignation sources','LIFECYCLE',TRUE,'FLYWAY_RESIGNATION');
