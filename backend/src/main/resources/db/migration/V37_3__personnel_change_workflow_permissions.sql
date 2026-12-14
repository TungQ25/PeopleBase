-- Personnel Change commands only. No default role or management level links.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('personnel_change.submit', 'Submit own personnel change draft', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE'),
       ('personnel_change.cancel', 'Cancel own personnel change request', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE'),
       ('personnel_change.decide_minor', 'Decide minor personnel change', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE'),
       ('personnel_change.decide_major_hr', 'Decide HR step of major personnel change', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE'),
       ('personnel_change.decide_major_ceo', 'Decide CEO step of personnel change', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE');
