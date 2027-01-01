-- Synthetic grants for UI-08 on top of api-contracts.sql, rolled back after each API test.
INSERT INTO account_roles(account_id, role_id, valid_from, valid_to, granted_by_id, reason)
SELECT member_id, 202, now() + starts * interval '1 day', now() + ends * interval '1 day', a.id, 'SELF fixture'
FROM (VALUES (101,-1,1), (104,-1,1), (105,-1,1), (106,-1,1), (107,-1,1),
             (109,-2,-1), (110,1,2), (112,-1,1), (116,-1,1)) AS grants(member_id,starts,ends)
CROSS JOIN user_accounts a WHERE a.username = 'apiowner';

INSERT INTO contracts(id, contract_code, employee_id, contract_type, start_date, end_date, signed_date, updated_by_id)
SELECT n, code, 101, 'FIXED_TERM', CURRENT_DATE + starts, CURRENT_DATE + ends, CURRENT_DATE - 10, a.id
FROM (VALUES (213,'OLD_%',-10,-9), (214,'HĐ/214',-8,-6), (215,'HIDDEN',1,10))
     AS terms(n,code,starts,ends)
CROSS JOIN user_accounts a WHERE a.username = 'apiowner';
UPDATE contracts SET finalized_at=now(), finalized_by_id=updated_by_id, status=CASE WHEN id=213 THEN 'EXPIRED' ELSE 'ACTIVE' END WHERE id IN (213,214);
-- Already expired at finalization; this read fixture does not invent a natural-expiry event.
UPDATE contracts SET status='TERMINATED', termination_date=CURRENT_DATE-7, terminated_at=now(),
    terminated_by_id=updated_by_id, termination_reason='restricted reason' WHERE id=214;
UPDATE contracts SET status='CANCELLED', cancelled_by_id=updated_by_id, cancelled_at=now(),
    cancellation_reason='restricted reason' WHERE id=215;
