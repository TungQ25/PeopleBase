-- Catalog only. Each leadership command also checks the SYSTEM_OWNER account type.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('ceo.initialize', 'Initialize CEO', 'ORGANIZATION', TRUE, 'FLYWAY_LEADERSHIP'),
       ('department.designate_hr', 'Designate HR department', 'ORGANIZATION', TRUE, 'FLYWAY_LEADERSHIP'),
       ('manager_assignment.appoint', 'Appoint manager', 'ORGANIZATION', TRUE, 'FLYWAY_LEADERSHIP'),
       ('manager_assignment.terminate', 'End manager appointment', 'ORGANIZATION', TRUE, 'FLYWAY_LEADERSHIP');