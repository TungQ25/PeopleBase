package com.peoplebase.api;

import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Native constraint/transaction fixture, NOT a production canonical Payroll calculation.
 * Publishes an off-day before Payroll locking, then commits lock, then receipt/run/handover.
 * All native FK/deferred/immutable guards remain enabled. Six independent beneficiaries. */
final class FinanceAdjustmentFixture {
    private static final List<Long> SUBJECTS=List.of(102L,107L,109L,110L,111L,112L);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    FinanceAdjustmentFixture(JdbcTemplate jdbc,PlatformTransactionManager manager){this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);}
    long id(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    void prepare(){
        if(id("select count(*) from payroll_periods where code='FINANCE_ADJ_ORIGIN'")>0)return;
        LocalDate date=LocalDate.now(ZoneOffset.UTC).with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        long[] attendance=new long[1],snapshot=new long[1],period=new long[2];
        tx.executeWithoutResult(status->{
            long schedule=id("insert into work_schedules(code,revision_no,name,created_by_id) values('FINANCE_OFFDAY',1,'Finance native fixture',106) returning id");
            long settings=id("select id from organization_settings where effective_period @> ?::date",date);
            long cycle=id("insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,effective_to,organization_settings_id,business_timezone,created_by_id) values('FINANCE_OFFDAY',1,1,0,?,?,?,'UTC',106) returning id",date,date.plusDays(1),settings);
            long inclusion=id("insert into attendance_cycle_schedules(cycle_id,schedule_id,effective_from,effective_to) values(?,?,?,?) returning id",cycle,schedule,date,date.plusDays(1));
            long ap=id("insert into attendance_periods(cycle_id,start_date,end_date,created_by_id) values(?,?,?,106) returning id",cycle,date,date);
            attendance[0]=id("insert into attendance_period_versions(period_id,version_no,created_by_id) values(?,1,106) returning id",ap);
            for(long employee:SUBJECTS){
                long assignment=id("insert into employee_schedule_assignments(employee_id,schedule_id,effective_from,effective_to,created_by_id,reason) values(?,?,?,?,106,'Finance native fixture') returning id",employee,schedule,date,date.plusDays(1));
                jdbc.update("insert into attendance_finalized_days(period_version_id,period_id,cycle_id,employee_id,work_date,schedule_id,inclusion_id,assignment_id,settings_id) values(?,?,?,?,?,?,?,?,?)",attendance[0],ap,cycle,employee,date,schedule,inclusion,assignment,settings);
            }
            jdbc.update("update attendance_periods set state='REVIEWING' where id=?",ap);
            jdbc.update("update attendance_period_versions set reviewed_by_id=106,reviewed_at=now(),finalized_by_id=106,finalized_at=now() where id=?",attendance[0]);
            jdbc.update("update attendance_periods set state='FINALIZED',current_finalized_version_no=1 where id=?",ap);
            jdbc.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,reason,after_data,occurred_at) values('AttendancePeriod',?,'ATTENDANCE_PERIOD_FINALIZED',106,'member106','Native Finance fixture',jsonb_build_object('values',jsonb_build_object('periodVersionId',?::text,'employeeDayCount',?::text)),now() at time zone 'UTC')",ap,Long.toString(attendance[0]),Integer.toString(SUBJECTS.size()));
        });
        tx.executeWithoutResult(status->{
            period[0]=id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values('FINANCE_ADJ_ORIGIN','CONTRACT_TEST',?,?,?,601) returning id",date,date,date.plusDays(1));
            period[1]=id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values('FINANCE_ADJ_TARGET','CONTRACT_TEST',?,?,?,601) returning id",date.plusMonths(1),date.plusMonths(1),date.plusMonths(1).plusDays(1));
            snapshot[0]=id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,601,601,601,106) returning id",period[0]);
            long next=id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,601,601,601,106) returning id",period[1]);
            for(long employee:SUBJECTS){
                manual(period[0],snapshot[0],employee,100);manual(period[1],next,employee,120);
                jdbc.update("insert into payroll_snapshot_attendance_days(snapshot_id,period_id,employee_id,work_date,period_version_id) values(?,?,?,?,?)",snapshot[0],period[0],employee,date,attendance[0]);
            }
            String work="{\"work\":["+String.join(",",SUBJECTS.stream().map(e->"{\"employeeId\":"+e+",\"standardMinutes\":0,\"payableMinutes\":0,\"days\":[{\"allocations\":[]}]}").toList())+"]}";
            jdbc.update("insert into payroll_snapshot_manifests(snapshot_id,format_version,source_bytes,reference_count,day_count) values(?,1,convert_to(?,'UTF8'),?,?)",snapshot[0],work,SUBJECTS.size(),SUBJECTS.size());
            jdbc.update("update payroll_source_snapshots set sealed_by_id=106,sealed_at=now() where id=?",snapshot[0]);
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot[0],period[0]);
        });
        tx.executeWithoutResult(status->{
            long run=id("insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,calculation_version,gross_amount,deduction_amount,net_amount) values(?,?,1,101,clock_timestamp(),'TEST_ONLY_MANUAL',?,0,?) returning id",period[0],snapshot[0],SUBJECTS.size()*100,SUBJECTS.size()*100);
            for(long employee:SUBJECTS){
                long slip=id("insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date) values(?,?,?,?,100,0,100,?) returning id",run,period[0],snapshot[0],employee,date.plusDays(1));
                long source=id("select id from payroll_source_references where snapshot_id=? and employee_id=?",snapshot[0],employee);
                jdbc.update("insert into payroll_items(payslip_id,run_id,period_id,snapshot_id,employee_id,component_code,direction,amount,source_reference_id,source_kind) values(?,?,?,?,?,'OTHER_EARNINGS','EARNING',100,?,'MANUAL')",slip,run,period[0],snapshot[0],employee,source);
            }
            jdbc.update("insert into payroll_calculation_receipts(run_id,period_id,snapshot_id,engine_version,fingerprint,employee_count,credit_count,item_count) select ?,?,?, 'TEST_ONLY_MANUAL',fingerprint,?,0,? from payroll_snapshot_manifests where snapshot_id=?",run,period[0],snapshot[0],SUBJECTS.size(),SUBJECTS.size(),snapshot[0]);
            jdbc.update("update payroll_runs set status='IN_REVIEW',reviewed_by_id=101,reviewed_at=clock_timestamp() where id=?",run);
            jdbc.update("update payroll_runs set status='APPROVED',approved_by_id=103,approved_at=clock_timestamp(),approval_role_grant_id=(select id from account_roles where account_id=103 and role_id=102),approval_role_id=102,approval_permission_id=(select id from permissions where code='payroll.approve'),approval_scope='ORGANIZATION',approval_evidence_asset_id=601 where id=?",run);
            jdbc.update("update payroll_periods set status='APPROVED',selected_run_id=? where id=?",run,period[0]);
            for(long employee:SUBJECTS){
                String fingerprint=("%064d").formatted(employee);long item=id("select id from payroll_items where run_id=? and employee_id=?",run,employee);
                long slip=id("select id from payroll_payslips where run_id=? and employee_id=?",run,employee);
                long rec=id("insert into payroll_source_reconciliations(request_key,period_id,origin_run_id,origin_snapshot_id,employee_id,target_period_id,revision_no,actor_id,evidence_asset_id,payload,result,source_fingerprint,candidate_bytes,original_net,corrected_net,reason) values(?,?,?,?,?,?,1,106,601,'{}','{\"basis\":{\"evidenceAssetId\":601,\"rates\":[],\"sources\":[]}}',?,convert_to('TEST_ONLY','UTF8'),100,120,'Native Finance fixture') returning id",UUID.randomUUID(),period[0],run,snapshot[0],employee,period[1],fingerprint);
                jdbc.update("insert into payroll_source_reconciliation_items(reconciliation_id,line_no,component,direction,original_amount,corrected_amount) values(?,1,'OTHER_EARNINGS','EARNING',100,120)",rec);
                jdbc.update("insert into payroll_source_reconciliation_origins(reconciliation_id,line_no,item_id) values(?,1,?)",rec,item);
                long handover=id("select nextval(pg_get_serial_sequence('payroll_finance_handovers','id'))");
                jdbc.update("""
                    insert into payroll_finance_handovers(id,request_key,period_id,reconciliation_id,actor_id,payload,packet)
                    values(?,?,?,?,106,'{}',jsonb_build_object('id',?::bigint,'reconciliationId',?::bigint,'revision',1,'originPeriodId',?::bigint,'originRunId',?::bigint,'originSnapshotId',?::bigint,
                      'payslipId',?::bigint,'employeeId',?::bigint,'targetPeriodId',?::bigint,'currency','VND','sourceFingerprint',?::text,'originalNet',100,'correctedNet',120,'remainingNetDelta',20,
                      'items',jsonb_build_array(jsonb_build_object('number',1,'component','OTHER_EARNINGS','direction','EARNING','originalItemIds',jsonb_build_array(?::bigint),'cumulativeDelta',20,'recognizedDelta',0,'remainingDelta',20)),'basis','{"evidenceAssetId":601,"rates":[],"sources":[]}'::jsonb,'requiredReviews','[]'::jsonb))
                    """,handover,UUID.randomUUID(),period[0],rec,handover,rec,period[0],run,snapshot[0],slip,employee,period[1],fingerprint,item);
            }
        });
    }
    void manual(long period,long snapshot,long employee,int amount){
        long input=id("insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,evidence_asset_id,entered_by_id,entered_at,confirmed_by_id,confirmed_at,idempotency_key) values(?,?,'OTHER_EARNINGS',?,'Native Finance fixture',601,106,now(),106,now(),?) returning id",period,employee,amount,UUID.randomUUID().toString());
        jdbc.update("insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,manual_input_id,manual_component_code) values(?,?,?,'MANUAL',?,'OTHER_EARNINGS')",snapshot,period,employee,input);
    }
}
