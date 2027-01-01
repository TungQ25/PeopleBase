package com.peoplebase.api;

import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Native one-employee Contract source capture; all FK/deferred/immutable guards enabled.
 * No Finance, payout or fake proof provider. Uses the native input writer reservation. */
final class ContractPayrollSnapshotFixture {
    private static final List<Long> SUBJECTS=List.of(108L);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    ContractPayrollSnapshotFixture(JdbcTemplate jdbc,PlatformTransactionManager manager){this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);this.tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_SERIALIZABLE);}
    long id(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    Runnable afterReserve=()->{};
    boolean omitContractRows;
    void prepare(){
        if(id("select count(*) from payroll_periods where code='INT04_ORIGIN'")>0)return;
        LocalDate date=LocalDate.now(ZoneOffset.UTC).minusDays(1).with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        long[] attendance=new long[1],snapshot=new long[1],period=new long[2];
        tx.executeWithoutResult(status->{
            long schedule=id("insert into work_schedules(code,revision_no,name,created_by_id) values('INT04_OFFDAY',1,'Finance native fixture',106) returning id");
            long settings=id("select id from organization_settings where effective_period @> ?::date",date);
            long cycle=id("insert into attendance_cycles(code,revision_no,start_day,end_month_offset,effective_from,effective_to,organization_settings_id,business_timezone,created_by_id) values('INT04_OFFDAY',1,1,0,?,?,?,'UTC',106) returning id",date,date.plusDays(1),settings);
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
            new com.peoplebase.api.payroll.repository.PayrollInputLockStore(jdbc).reserveWriter(true);
            afterReserve.run();
            period[0]=id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values('INT04_ORIGIN','CONTRACT_TEST',?,?,?,601) returning id",date,date,date.plusDays(1));
            period[1]=id("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values('INT04_TARGET','CONTRACT_TEST',?,?,?,601) returning id",date.plusMonths(1),date.plusMonths(1),date.plusMonths(1).plusDays(1));
            snapshot[0]=id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,601,601,601,106) returning id",period[0]);
            long next=id("insert into payroll_source_snapshots(period_id,version_no,policy_id,work_credit_policy_id,overtime_basis_policy_id,prepared_by_id) values(?,1,601,601,601,106) returning id",period[1]);
            for(long employee:SUBJECTS){
                manual(period[0],snapshot[0],employee,100);manual(period[1],next,employee,120);
                jdbc.update("insert into payroll_snapshot_attendance_days(snapshot_id,period_id,employee_id,work_date,period_version_id) values(?,?,?,?,?)",snapshot[0],period[0],employee,date,attendance[0]);
            }
            jdbc.update("insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,contract_id) values(?,?,108,'CONTRACT',901)",snapshot[0],period[0]);
            String work=jdbc.queryForObject("""
                select jsonb_build_object('format',2,'employees',jsonb_build_array(jsonb_build_object(
                  'employeeId',108,'date',?::date,'contract',jsonb_build_object('id',c.id,'version',c.version,'type',c.contract_type,
                    'status',c.status,'start',c.start_date,'originalEnd',c.end_date,'terminationDate',c.termination_date),
                  'placement',jsonb_build_object('id',(select id from employee_assignments where employee_id=108 and effective_period @> ?::date)),
                  'statusPeriodId',(select id from employee_status_periods where employee_id=108 and effective_period @> ?::date),
                  'rates','[]'::jsonb)),'work','[]'::jsonb)::text from contracts c where c.id=901
                """,String.class,date,date,date);
            if(omitContractRows) work="{\"work\":[]}";
            jdbc.update("insert into payroll_snapshot_manifests(snapshot_id,format_version,source_bytes,reference_count,day_count) values(?,2,convert_to(?,'UTF8'),2,1)",snapshot[0],work);
            jdbc.update("update payroll_source_snapshots set sealed_by_id=106,sealed_at=now() where id=?",snapshot[0]);
            jdbc.update("update payroll_periods set status='INPUT_LOCKED',input_snapshot_id=? where id=?",snapshot[0],period[0]);
        });
    }
    long snapshot(){return id("select input_snapshot_id from payroll_periods where code='INT04_ORIGIN'");}
    long period(){return id("select id from payroll_periods where code='INT04_ORIGIN'");}
    void manual(long period,long snapshot,long employee,int amount){
        long input=id("insert into payroll_manual_inputs(period_id,employee_id,component_code,amount,source_note,evidence_asset_id,entered_by_id,entered_at,confirmed_by_id,confirmed_at,idempotency_key) values(?,?,'OTHER_EARNINGS',?,'Native Finance fixture',601,106,now(),106,now(),?) returning id",period,employee,amount,UUID.randomUUID().toString());
        jdbc.update("insert into payroll_source_references(snapshot_id,period_id,employee_id,source_kind,manual_input_id,manual_component_code) values(?,?,?,'MANUAL',?,'OTHER_EARNINGS')",snapshot,period,employee,input);
    }
}
