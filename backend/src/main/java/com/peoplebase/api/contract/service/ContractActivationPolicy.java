package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.dto.ContractPage.Activation;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.employee.service.ContractEmploymentEvidence;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
class ContractActivationPolicy {
    static final String ACTIVATE = "contract.activate";
    private final ContractHistory history;
    private final ContractRenewalPolicy renewals;
    private final ContractEmploymentEvidence employment;
    private final JdbcTemplate sql;
    private final Clock clock;

    static boolean authorized(Access actor) {
        return actor.hasOrganization("contract.view") && actor.hasOrganization(ACTIVATE);
    }

    // The caller applies H03 anti-self/protected checks at start and today first.
    Activation preview(Contract row, Access actor) {
        var day = actor.date();
        var start = row.getStartDate();
        String blocker = null;
        if (!authorized(actor) || row.getStatus()!=ContractStatus.PENDING_EFFECTIVE) return null;
        if (day.isBefore(start)) blocker="Chưa đến ngày bắt đầu hợp đồng.";
        else if (row.getEndDate()!=null && day.isAfter(row.getEndDate()))
            blocker="Đã qua toàn bộ thời hạn. Không thể dựng lại hiệu lực hợp đồng.";
        else if (row.getSignedDate()==null || row.getSignedDate().isAfter(day)
                || row.getFinalizedAt()==null || row.getFinalizedAt().isAfter(clock.instant())
                || history.inspect(row.getId())!=ContractHistory.State.PENDING)
            blocker="Không đủ chứng cứ về lịch sử hợp đồng chờ hiệu lực.";
        else if (!employment.proven(row.getEmployee().getId(),start,day,clock.instant())
                || !withinLastDay(row)) blocker="Không chứng minh được điều kiện nhân sự liên tục từ ngày bắt đầu.";
        else if (!lineage(row,actor)) blocker="Không xác minh được hợp đồng nguồn hoặc khoảng hiệu lực nối tiếp.";
        else if (frozenPayroll(row)) blocker="Nguồn lương đã sử dụng hoặc kỳ từng khóa. Cần đối soát trước khi kích hoạt.";
        return new Activation(blocker==null?row.getVersion():null,day,start,
                Math.max(0,ChronoUnit.DAYS.between(start,day)),blocker);
    }

    private boolean withinLastDay(Contract row) {
        return !Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from resignation_requests r join workflow_requests w on w.id=r.request_id
                  where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                    and (?::date is null or r.approved_last_working_date<?))
                """,Boolean.class,row.getEmployee().getId(),row.getEndDate(),row.getEndDate()));
    }

    private boolean lineage(Contract row,Access actor) {
        if (Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from contracts c where c.employee_id=? and c.id<>?
                    and c.effective_period && daterange(?,?,'[]'))
                """,Boolean.class,row.getEmployee().getId(),row.getId(),row.getStartDate(),row.getEndDate()))) return false;
        var source=row.getPreviousContract();
        if (source==null) return true;
        // A predecessor whose last day has passed may still await the separate Expire command.
        // Evaluate its already reserved range at its last day, without changing that row.
        var end=source.getTerminationDate()==null?source.getEndDate():source.getTerminationDate();
        if (end==null || !end.isBefore(row.getStartDate())) return false;
        var sourceDay=source.getStatus()==ContractStatus.ACTIVE && end.isBefore(actor.date())?end:actor.date();
        return renewals.consistent(source.getId(),row.getId(),sourceDay)
                && (source.getStatus()!=ContractStatus.ACTIVE || history.active(source.getId()));
    }

    private boolean frozenPayroll(Contract row) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from payroll_source_references where contract_id=?)
                  or exists(select from payroll_periods p where p.period_span && daterange(?,?,'[]')
                    and (p.status<>'OPEN' or p.first_input_locked_at is not null or p.input_lock_history_unknown
                      or exists(select from payroll_source_snapshots s where s.period_id=p.id)
                      or exists(select from payroll_runs r where r.period_id=p.id)
                      or exists(select from payroll_correction_openings o where o.period_id=p.id)))
                """,Boolean.class,row.getId(),row.getStartDate(),row.getEndDate()));
    }
}
