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
