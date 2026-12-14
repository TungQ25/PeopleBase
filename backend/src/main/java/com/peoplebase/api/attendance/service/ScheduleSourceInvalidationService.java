package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.entity.AttendanceIssue;
import com.peoplebase.api.attendance.repository.AssignmentIssueRepository;

import jakarta.persistence.EntityManager;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

import java.time.*;
import java.util.List;

/**
 * Source invalidation only. Matching/calculation must append new consumer versions and resolve
 * issues.
 */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ScheduleSourceInvalidationService {
    private final EntityManager em;
    private final AssignmentIssueRepository issues;

    public record Impact(
            List<Long> resultIds,
            List<Long> matchIds,
            List<Long> runIds,
            List<Long> calculationRunIds) {
        boolean empty() {
            return resultIds.isEmpty()
                    && matchIds.isEmpty()
                    && runIds.isEmpty()
                    && calculationRunIds.isEmpty();
        }
    }

    @SuppressWarnings("unchecked")
    public Impact capture(Long employee, LocalDate date, String timezone) {
        List<Long> results =
                em.createNativeQuery(
                                """
select r.id from attendance_results r where r.employee_id=:employee and r.work_date=:date
    and not exists(select 1 from attendance_results n where n.scheduled_shift_id=r.scheduled_shift_id and n.revision_no>r.revision_no)
order by r.id
""",
                                Long.class)
                        .setParameter("employee", employee)
                        .setParameter("date", date)
                        .getResultList();
        ZoneId zone = ZoneId.of(timezone);
        List<Long> matches =
                em.createNativeQuery(
                                """
select m.id from attendance_log_matches m where m.employee_id=:employee
    and not exists(select 1 from attendance_log_matches n where n.log_id=m.log_id and n.match_revision>m.match_revision)
    and ((m.event_at>=:start and m.event_at<:end)
        or exists(select 1 from scheduled_shifts s where s.id=m.scheduled_shift_id and s.work_date=:date))
order by m.id
""",
                                Long.class)
                        .setParameter("employee", employee)
                        .setParameter("date", date)
                        .setParameter("start", date.atStartOfDay(zone).toInstant())
                        .setParameter("end", date.plusDays(1).atStartOfDay(zone).toInstant())
                        .getResultList();
        List<Long> runs =
                em.createNativeQuery(
                                "select id from schedule_source_reconciliations where"
                                        + " employee_id=:employee and work_date=:date order by"
                                        + " correction_id desc,revision_no desc limit 1",
                                Long.class)
                        .setParameter("employee", employee)
                        .setParameter("date", date)
                        .getResultList();
        List<Long> calculations =
                em.createNativeQuery(
                                "select id from attendance_calculation_runs where"
                                    + " employee_id=:employee and work_date=:date order by"
                                    + " revision_no desc limit 1",
                                Long.class)
                        .setParameter("employee", employee)
                        .setParameter("date", date)
                        .getResultList();
        return new Impact(
                List.copyOf(results),
                List.copyOf(matches),
                List.copyOf(runs),
                List.copyOf(calculations));
    }

    public List<Long> record(
            Long correction,
            Long employee,
            LocalDate date,
            Long anchor,
            Long actor,
            Impact impact) {
        if (impact.empty()) return List.of();
        AttendanceIssue issue = new AttendanceIssue();
        issue.setEmployeeId(employee);
        issue.setScheduledShiftId(anchor);
        issue.setCode(AttendanceIssue.Code.PENDING_CORRECTION);
        issue.setState(AttendanceIssue.State.OPEN);
        issue.setBlocking(true);
        issue.setCreatedById(actor);
        issue.setDetails(
                "Nguồn lịch correction="
                        + correction
                        + " đã thay đổi tại "
                        + date
                        + "; cần matching/recalculation theo source version mới. Giữ nguyên kết"
                        + " quả/chứng cứ cũ. Result count="
                        + impact.resultIds().size()
                        + ", Match count="
                        + impact.matchIds().size()
                        + ", Reconciliation count="
                        + impact.runIds().size());
        issues.save(issue);
        for (Long result : impact.resultIds())
            insert(correction, employee, date, issue.getId(), result, null, null);
        for (Long match : impact.matchIds())
            insert(correction, employee, date, issue.getId(), null, match, null);
        for (Long run : impact.runIds())
            insert(correction, employee, date, issue.getId(), null, null, run);
        for (Long run : impact.calculationRunIds())
            em.createNativeQuery(
                            "insert into"
                                + " schedule_source_invalidations(correction_id,employee_id,work_date,issue_id,calculation_run_id)"
                                + " values (:correction,:employee,:date,:issue,:run)")
                    .setParameter("correction", correction)
                    .setParameter("employee", employee)
                    .setParameter("date", date)
                    .setParameter("issue", issue.getId())
                    .setParameter("run", run)
                    .executeUpdate();
        return List.of(issue.getId());
    }

    private void insert(
            Long correction,
            Long employee,
            LocalDate date,
            Long issue,
            Long result,
            Long match,
            Long run) {
        em.createNativeQuery(
                        """
insert into schedule_source_invalidations(correction_id,employee_id,work_date,issue_id,result_id,match_id,reconciliation_run_id)
values (:correction,:employee,:date,:issue,:result,:match,:run)
""")
                .setParameter("correction", correction)
                .setParameter("employee", employee)
                .setParameter("date", date)
                .setParameter("issue", issue)
                .setParameter("result", result)
                .setParameter("match", match)
                .setParameter("run", run)
                .executeUpdate();
    }
}
