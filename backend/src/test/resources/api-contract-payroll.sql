-- Minimal policy and period fixtures following AttendanceCycleIntegrationTests.
INSERT INTO document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
VALUES (601,'CONTRACT-LAB',repeat('a',64),'application/pdf',1,'INTERNAL',106,now());
INSERT INTO work_credit_policies(id,version_no,effective_period,decision_asset_id,approved_by_id,approved_at)
VALUES (601,1,daterange(CURRENT_DATE-90,NULL,'[)'),601,106,now());
INSERT INTO overtime_basis_policies(id,version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at)
VALUES (601,1,daterange(CURRENT_DATE-90,NULL,'[)'),ARRAY['BASE_SALARY']::varchar(30)[],601,106,now());
INSERT INTO payroll_policies(id,plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,
                             decision_asset_id,approved_by_id,approved_at)
VALUES (601,'CONTRACT_TEST',1,daterange(CURRENT_DATE-90,NULL,'[)'),601,601,601,106,now());
INSERT INTO payroll_periods(id,code,plan_code,start_date,end_date,payout_target_date,policy_id)
VALUES (601,'LOCKED-TEST','CONTRACT_TEST',CURRENT_DATE-4,CURRENT_DATE-1,CURRENT_DATE,601),
       (602,'OPEN-TEST','CONTRACT_TEST',CURRENT_DATE,CURRENT_DATE+7,CURRENT_DATE+8,601);
INSERT INTO payroll_source_snapshots(id,period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id)
VALUES (601,601,1,601,601,601,106);
UPDATE payroll_source_snapshots SET sealed_by_id=106,sealed_at=now() WHERE id=601;
UPDATE payroll_periods SET status='INPUT_LOCKED',input_snapshot_id=601 WHERE id=601;
