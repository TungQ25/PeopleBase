-- Rolled back with each API test. All identities come from api-fixture.sql.
INSERT INTO roles(id, code, name, default_scope)
VALUES (201, 'READ_CONTRACTS', 'Read contracts', 'ORGANIZATION'),
       (202, 'SELF_CONTRACTS', 'Personal contracts', 'SELF'),
       (203, 'TEAM_CONTRACTS', 'Team contracts', 'TEAM'),
       (204, 'DEPT_CONTRACTS', 'Department contracts', 'DEPARTMENT');
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.id IN (201, 202, 203, 204) AND p.code = 'contract.view';
INSERT INTO account_roles(account_id, role_id, valid_from, valid_to, granted_by_id, reason)
SELECT member_id, role_id, now() + starts * interval '1 day', now() + ends * interval '1 day', a.id, 'API fixture'
FROM (VALUES (101,203,-1,1), (102,201,-1,1), (106,201,-1,1), (109,201,-2,-1), (110,201,1,2),
             (103,202,-1,1), (105,204,-1,1))
     AS grants(member_id,role_id,starts,ends)
CROSS JOIN user_accounts a WHERE a.username = 'apiowner';

INSERT INTO contracts(id, contract_code, employee_id, contract_type, start_date, end_date, signed_date, updated_by_id)
SELECT n, code, employee, kind, CURRENT_DATE + starts, CURRENT_DATE + ends, CURRENT_DATE - 6, a.id
FROM (VALUES (201,'DAY-0',101,'PROBATION',-5,0), (202,'DAY-30',103,'FIXED_TERM',-5,30),
             (203,'DAY-31',107,'FIXED_TERM',-5,31), (204,'CEO',104,'FIXED_TERM',-5,10),
             (205,'HR',105,'FIXED_TERM',-5,10), (206,'OWN',106,'FIXED_TERM',-5,10),
             (207,'OPEN',116,'INDEFINITE_TERM',-5,NULL), (208,'NEXT',101,'FIXED_TERM',1,10),
             (209,'DRAFT_%',101,'FIXED_TERM',1,10), (210,'CLOSED',109,'FIXED_TERM',-5,10),
             (211,'PAST',110,'FIXED_TERM',-5,-1), (212,'VOID',110,'FIXED_TERM',1,10))
     AS terms(n,code,employee,kind,starts,ends)
CROSS JOIN user_accounts a WHERE a.username = 'apiowner';
UPDATE contracts SET finalized_at = now(), finalized_by_id = updated_by_id,
    status = CASE WHEN id=208 THEN 'PENDING_EFFECTIVE' WHEN id=211 THEN 'EXPIRED' ELSE 'ACTIVE' END
WHERE id BETWEEN 201 AND 211 AND id <> 209;
UPDATE contracts SET status='TERMINATED', termination_date=CURRENT_DATE-1, terminated_at=now(),
    terminated_by_id=updated_by_id, termination_reason='restricted reason' WHERE id=210;
-- Historical finalized-expired fixture; not a new natural-expiry command without commencement proof.
UPDATE contracts SET status='CANCELLED', cancelled_by_id=updated_by_id, cancelled_at=now(),
    cancellation_reason='restricted reason' WHERE id=212;
