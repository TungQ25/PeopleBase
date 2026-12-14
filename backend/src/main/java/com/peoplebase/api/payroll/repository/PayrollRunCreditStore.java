package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.service.PayrollOfficialWorkCreditService.Employee;
import com.peoplebase.api.payroll.service.PayrollWorkCreditSnapshotService.Origin;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollRunCreditStore {
    private final JdbcTemplate jdbc;

    /** Internal M02 transaction step; the caller supplies its locked Run. No independent command. */
    public void append(long run, List<Employee> employees) {
        var rows = new ArrayList<Object[]>();
        for (var employee : employees) for (var credit : employee.credits()) {
            var day = credit.day();
            var allocation = credit.allocation();
            var evidence = allocation.evidence();
            Long result = evidence == null ? null : evidence.attendance().resultId();
            Long leave = evidence == null || evidence.leave() == null ? null : evidence.leave().requestId();
            rows.add(new Object[]{run, credit.employeeId(), credit.date(), allocation.slot().slot(),
                    day.schedule().scheduleId(), allocation.slot().shiftId(), allocation.slot().revisionId(),
                    day.schedule().calendarId(), allocation.standardMinutes(), allocation.payableMinutes(),
                    allocation.reason(), day.finalized() == null ? null : day.finalized().periodVersionId(),
                    day.origin() == Origin.BASE ? result : null, day.origin() == Origin.CORRECTED ? result : null,
                    evidence == null || evidence.decision() == null ? null : evidence.decision().id(),
                    credit.activeStatusPeriodId(), leave});
        }
        var inserted = jdbc.batchUpdate("""
                insert into payroll_run_work_credits(run_id,period_id,snapshot_id,employee_id,work_date,slot,
                    schedule_id,shift_id,shift_revision_id,calendar_day_id,standard_minutes,payable_normal_minutes,
                    reason_code,period_version_id,base_result_id,corrected_result_id,work_credit_decision_id,
                    active_status_period_id,leave_reference_id)
                select r.id,r.period_id,r.snapshot_id,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,
                    (select l.id from payroll_source_references l where l.snapshot_id=r.snapshot_id
                        and l.employee_id=?::bigint and l.work_date=?::date and l.slot=? and l.source_kind='LEAVE'
                        and l.leave_request_id=?::bigint)
                from payroll_runs r where r.id=?
                """, rows.stream().map(a -> new Object[]{a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10],
                        a[11],a[12],a[13],a[14],a[15],a[1],a[2],a[3],a[16],a[0]}).toList());
        if (java.util.Arrays.stream(inserted).anyMatch(n -> n != 1))
            throw new com.peoplebase.api.common.exception.ConflictException("Không ghi đủ công cho Run đã khóa.");
    }
}
