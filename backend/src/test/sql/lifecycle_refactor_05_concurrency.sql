\set ON_ERROR_STOP on
-- Run after the V5 integrity fixtures. Start the editor with -v editor=true.
-- Start the approver with -v editor=false while the editor transaction is open.
\if :editor
BEGIN;
UPDATE personnel_change_requests
SET proposed_effective_date = proposed_effective_date + 1
WHERE request_id = 505;
\echo LIFECYCLE_EDIT_STAGED
\else
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT version FROM workflow_requests WHERE id = 505;
UPDATE workflow_requests
SET status = 'APPROVED',
    submitted_at = '2025-02-01 09:00+00',
    decided_at = '2025-02-02 09:00+00',
    routing_snapshot = '{}',
    effective_date = '2025-03-01'
WHERE id = 505;
COMMIT;
\endif
