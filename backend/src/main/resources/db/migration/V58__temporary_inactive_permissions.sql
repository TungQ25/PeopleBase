-- Manual Temporary Inactive workflow. Entitlements require separate authorization decisions.
INSERT INTO permissions(code,name,module,active,created_by)
VALUES ('temporary_inactive.create_self','Request own temporary inactivity','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.create_for_others','Request temporary inactivity for others','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.update_draft','Edit own temporary inactivity draft','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.submit','Submit temporary inactivity','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.cancel','Cancel temporary inactivity','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.decide_manager','Decide temporary inactivity as manager','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.decide_hr','Decide temporary inactivity as HR','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.reroute','Recheck temporary inactivity routing','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE'),
       ('temporary_inactive.return','Record return from temporary inactivity','LIFECYCLE',TRUE,'FLYWAY_TEMPORARY_INACTIVE');
