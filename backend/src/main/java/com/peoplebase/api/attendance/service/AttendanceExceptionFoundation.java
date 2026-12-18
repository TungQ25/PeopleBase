package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.SourceType;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.repository.AttendanceExceptionRepository;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Shared preconditions for commands on calculation issues. Never resolves an issue itself. */
@Component
@RequiredArgsConstructor
public class AttendanceExceptionFoundation {
    public static final String RESOLVE = "attendance.resolve_exception";
    public static final String PROTECTED = "attendance.resolve_exception_protected";

    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final UserAccountRepository accounts;
    private final ScheduleAssignmentEmployeeLock employees;
    private final ScheduleSourceCorrectionService corrections;
    private final AttendanceExceptionRepository issues;

    public record Context(long issueId, long employeeId, LocalDate workDate, Code code,
                          SourceType sourceType, long runId, Long resultId, Long logId,
                          long actorId, Proof grant, Proof protectedGrant, List<LocalDate> affectedDays) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Context lockCalculationIssue(long employee, long issue, String username) {
        return lockCalculationIssue(employee, issue, username, false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Context lockCalculationIssue(long employee, long issue, String username, boolean correction) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        if (!auth.canEmployee(initial, RESOLVE, PROTECTED, employee, initial.date()))
            throw AuthorizationService.denied();
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        employees.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        issues.lockIssue(employee, issue).orElseThrow(() ->
                new ResourceNotFoundException("Không tìm thấy ngoại lệ của nhân viên."));
        var source = issues.currentCalculationIssue(employee, issue).orElseThrow(() ->
                new ConflictException("Ngoại lệ không còn mở hoặc không thuộc lần tính công hiện hành."));
        var actor = auth.access(username);
        if (!actor.accountId().equals(initial.accountId())) throw AuthorizationService.denied();
        return context(actor,employee,issue,source,correction);
    }

    Context preview(AuthorizationService.Access actor, long employee, long issue, boolean correction) {
        if (!auth.canEmployee(actor,RESOLVE,PROTECTED,employee,actor.date())) throw AuthorizationService.denied();
        var source = issues.currentCalculationIssue(employee,issue).orElseThrow(() ->
                new ConflictException("Ngoại lệ không còn mở hoặc không thuộc lần tính công hiện hành."));
        return context(actor,employee,issue,source,correction);
    }

    private Context context(AuthorizationService.Access actor, long employee, long issue,
                            AttendanceExceptionRepository.Source source, boolean correction) {
        // Exclusion follows the log across all historical day memberships.
        var days = correction && source.getLogId() != null
                ? List.copyOf(issues.affectedDays(source.getLogId(), source.getWorkDate()))
                : List.of(source.getWorkDate());
        var checks = Stream.concat(days.stream(), Stream.of(actor.date())).distinct()
                .map(date -> auth.employeeAccess(actor, employee, date)).toList();
        var grant = grants.proof(actor, RESOLVE, checks);
        var protectedDates = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        var extra = protectedDates.isEmpty() ? null : grants.proof(actor, PROTECTED, protectedDates);
        return new Context(issue, employee, source.getWorkDate(), Code.valueOf(source.getCode()),
                SourceType.valueOf(source.getSourceType()), source.getRunId(), source.getResultId(),
                source.getLogId(), actor.accountId(), grant, extra, days);
    }
}
