package com.peoplebase.api.leave.service;

import com.peoplebase.api.leave.dto.BalanceEntry;

import com.peoplebase.api.attendance.repository.AssignmentSourceRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.repository.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import static com.peoplebase.api.leave.enums.LeaveBalanceTransactionType.*;
import static com.peoplebase.api.leave.service.LeavePolicyGuard.ANNUAL;
import static java.math.BigDecimal.*;

@Service
@Validated
@RequiredArgsConstructor
@Transactional
public class LeaveBalanceService {
    static final String ADMIN = "leave.administer_balance";
    static final String ADJUST = "leave.adjust_balance";
    static final String PROTECTED = "leave.balance_protected";
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final LeaveEntitlementRepository years;
    private final LeaveBalanceTransactionRepository ledger;
    private final LeaveBalanceJournal journal;
    private final LeavePolicyAssignmentRepository assignments;
    private final LeavePolicyRepository policies;
    private final LeaveAssignmentChecks checks;
    private final EmployeeAssignmentRepository placements;
    private final AssignmentSourceRepository sources;
    private final EntityManager em;

    private record Account(LeaveEntitlement year, List<LeaveBalanceTransaction> rows) {
        Long id() { return year.getId(); }
        BigDecimal available() { return rows.isEmpty() ? ZERO : rows.getLast().getAvailableAfter(); }
    }

    private record Posting(LeavePolicyGuard.Command context, Account account, Command input, String operation) {}

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Balance balance(Long employee, LocalDate start, String username) {
        var actor = guard.access(username, ADMIN);
        if (!auth.canEmployee(actor, ADMIN, PROTECTED, employee, start)) throw AuthorizationService.denied();
        return summarize(employee, start, actor, ADMIN, PROTECTED);
    }

    Balance personal(AuthorizationService.Access actor) {
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor, "leave.view", employee)) throw AuthorizationService.denied();
        return years.findCoveringDate(employee, actor.date()).map(y ->
                summarize(employee, y.getYearStart(), actor, "leave.view", "leave.view_protected")).orElse(null);
    }

    private Balance summarize(Long employee, LocalDate start, AuthorizationService.Access actor,
                              String permission, String protectedPermission) {
        var account = load(employee, start, false);
        BigDecimal earned = ZERO, carried = ZERO, adjusted = ZERO, pending = ZERO, used = ZERO;
        var outcomes = journal.outcomes(account.id());
        for (var row : account.rows()) {
            if (!auth.canEmployee(actor, permission, protectedPermission, employee, row.getBusinessDate())) throw AuthorizationService.denied();
            switch (row.getTransactionKind()) {
                case ACCRUAL -> earned = earned.add(row.getDays());
                case CARRY_FORWARD, PRIOR_YEAR_RELEASE -> carried = carried.add(row.getDays());
                case ADJUSTMENT -> {
                    if (row.getCorrectionKey()==null) adjusted = adjusted.add(row.getDays());
                }
                case RESERVE -> {
                    String outcome = outcomes.get(row.getId().getEntryNo());
                    if (outcome==null) pending = pending.subtract(row.getDays());
                    else if ("CONSUME".equals(outcome)) used = used.subtract(row.getDays());
                }
                case RELEASE, CANCELLATION_REFUND -> { /* Matched against the reserve above. */ }
                case REVERSAL -> {
                    if (row.getReversesKind() == ACCRUAL) earned = earned.add(row.getDays());
                    else adjusted = adjusted.add(row.getDays());
                }
                default -> throw new ConflictException("Chưa hỗ trợ nguồn giao dịch này.");
            }
        }
        used = used.add(journal.correctedUsage(account.id()));
        var issues = journal.unresolved(account.id());
        for (var issue : issues) {
            if (!auth.canEmployee(actor, permission, protectedPermission, employee, issue.basisDate())) throw AuthorizationService.denied();
        }
        boolean closed = journal.closed(account.id());
        return new Balance(account.id(), start, account.year().getNextYearStart(), earned, carried, adjusted,
                closed ? ZERO : pending, closed ? pending : ZERO, used, account.available(), closed, issues);
    }

    public Decision execute(Long employee, LocalDate start, @NotNull @Valid Command input, String username) {
        if (start.getYear() < 1 || start.getYear() > 9998)
            throw new BusinessRuleException("Ngày đầu kỳ không hợp lệ.");
        String operation = switch (input) {
            case Open o -> "OPEN";
            case Accrue a -> "ACCRUAL";
            case Adjust a -> "ADJUSTMENT";
            case Reverse r -> "REVERSAL";
            case Carry c -> "CARRY";
            default -> throw new BusinessRuleException("Lệnh không hợp lệ.");
        };
        String permission = input instanceof Adjust || input instanceof Reverse ? ADJUST : ADMIN;
        var ctx = guard.begin(username, ANNUAL, employee, start, permission, PROTECTED, true);
        if (employee.equals(ctx.actor().employeeId())) throw AuthorizationService.denied();
        var prior = journal.replay(input, ctx.actor().accountId(), employee, start, operation);
        if (prior.isPresent()) {
            guard.checkTarget(ctx,ctx.actor(),prior.get().basisDate());
            return prior.get();
        }
        if (input instanceof Open) {
            if (ctx.type().getStatus() != LeaveType.Status.ACTIVE || isCeo(employee, start))
                throw new ConflictException("Không thể mở quỹ phép năm cho đối tượng hoặc loại nghỉ này.");
            if (years.findByEmployeeIdAndYearStart(employee,start).isPresent())
                throw new ConflictException("Kỳ phép đã tồn tại.");
            var year = new LeaveEntitlement();
            year.setEmployeeId(employee);
            year.setLeaveTypeCode(ANNUAL);
            year.setYearStart(start);
            year.setNextYearStart(start.plusYears(1));
            year.setCreatedById(ctx.actor().accountId());
            years.saveAndFlush(year);
            return finish(new Posting(ctx, new Account(year,List.of()), input, operation), start, "OPENED", null,
                    Map.of("nextYearStart", year.getNextYearStart().toString()));
        }
        var account = load(employee, start, true);
        var post = new Posting(ctx, account, input, operation);
        return switch (input) {
            case Accrue a -> accrue(post, a);
            case Adjust a -> adjust(post, a);
            case Reverse r -> reverse(post, r);
            case Carry c -> carry(post);
            default -> throw new BusinessRuleException("Lệnh không hợp lệ.");
        };
    }

    private Account load(Long employee, LocalDate start, boolean lock) {
        var year = years.findByEmployeeIdAndYearStart(employee, start)
                .orElseThrow(() -> new ResourceNotFoundException("Chưa khởi tạo kỳ phép."));
        if (lock) {
            em.refresh(year, LockModeType.PESSIMISTIC_WRITE);
            if (journal.closed(year.getId())) throw new ConflictException("Kỳ nguồn đã chốt chuyển phép.");
        }
        return new Account(year, ledger.findByIdEntitlementIdOrderByIdEntryNoAsc(year.getId()));
    }

    private Decision accrue(Posting post, Accrue input) {
        var ctx = post.context();
        var month = input.month();
        if (month.getDayOfMonth()!=1 || month.getYear()<1 || month.getYear()>9999)
            throw new BusinessRuleException("Tháng phải bắt đầu từ ngày 01.");
        var end = month.plusMonths(1).minusDays(1);
        if (!end.isBefore(ctx.time().date())) throw new BusinessRuleException("Chưa kết thúc tháng tích lũy.");
        if (post.account().rows().stream().anyMatch(row -> month.equals(row.getAccrualMonth())))
            throw new ConflictException("Tháng đã được ghi nhận.");
        var employee = em.find(Employee.class, ctx.employee());
        em.refresh(employee);
        var join = employee.getActualJoinDate();
        var dates = sources.approvedLastWorkingDates(ctx.employee());
        if (join == null || dates.size()>1 || (!dates.isEmpty() && dates.getFirst().getLastWorkingDate()==null)
                || (dates.isEmpty() && employee.getStatus()==EmployeeStatus.RESIGNED)
                || sources.hasUnpublishedPlan(ctx.employee(), end)) {
            requireBasis(post,end);
            return finish(post, end, "ISSUE_EMPLOYMENT", null, Map.of("month",month.toString()));
        }
        var last = dates.isEmpty() ? null : dates.getFirst().getLastWorkingDate();
        var basis = last != null && last.isBefore(end) ? last : end;
        if (basis.isBefore(month) || basis.isBefore(join) || isCeo(ctx.employee(), basis))
            throw new BusinessRuleException("Tháng nằm ngoài thời gian được xét phép.");
        requireBasis(post, basis);
        var data = new LinkedHashMap<String,String>();
        data.put("month",month.toString());
        data.put("join",join.toString());
        data.put("lastWorkingDate",Objects.toString(last,"OPEN"));
        if (!dates.isEmpty()) data.put("resignationId",dates.getFirst().getRequestId().toString());
        var assignment = source(ctx.employee(), basis);
        if (assignment.isEmpty()) return finish(post,basis,"ISSUE_POLICY",null,data);
        var a = assignment.get();
        var policy = policies.findById(a.getPolicyId()).orElseThrow();
        data.put("assignmentId",a.getId().toString());
        data.put("policyId",policy.getId().toString());
        data.put("revision",policy.getRevisionNo().toString());
        var scheduled = input.scheduledDays();
        var qualifying = input.qualifyingDays();
        if (scheduled==null || qualifying==null || !journal.evidence(input.evidenceAssetId(), ctx.actor().accountId()))
            return finish(post,basis,"ISSUE_EVIDENCE",null,data);
        var first = join.isAfter(month) ? join : month;
        long possible = first.datesUntil(basis.plusDays(1)).filter(d -> d.getDayOfWeek().getValue()!=7).count();
        long normal = month.datesUntil(end.plusDays(1)).filter(d -> d.getDayOfWeek().getValue()!=7).count();
        if (!halfDay(scheduled) || !halfDay(qualifying) || scheduled.compareTo(valueOf(normal))>0
                || qualifying.compareTo(scheduled)>0 || qualifying.compareTo(valueOf(possible))>0)
            throw new BusinessRuleException("Số ngày xác minh không hợp lệ.");
        data.put("scheduledDays",scheduled.toString());
        data.put("qualifyingDays",qualifying.toString());
        data.put("evidenceAssetId",input.evidenceAssetId().toString());
        if (qualifying.multiply(TWO).compareTo(scheduled)<0)
            return finish(post,basis,"BELOW_THRESHOLD",null,data);
        var row = new LeaveBalanceTransaction();
        row.setTransactionKind(ACCRUAL);
        row.setDays(policy.getMonthlyAccrualDays());
        row.setAccrualMonth(month);
        row.setPolicyAssignmentId(a.getId());
        row.setPolicyId(policy.getId());
        row.setScheduledDays(scheduled);
        row.setQualifyingDays(qualifying);
        row.setEvidenceAssetId(input.evidenceAssetId());
        return finish(post,basis,"POSTED",row,data);
    }

    private Decision adjust(Posting post, Adjust input) {
        requireBasis(post,input.businessDate());
        if (input.days().signum()==0 || !halfDay(input.days()) || isCeo(post.context().employee(), input.businessDate()))
            throw new BusinessRuleException("Điều chỉnh cần đối tượng hợp lệ và số ngày khác 0 theo bước nửa ngày.");
        requireEvidence(post,input.evidenceAssetId());
        var row = new LeaveBalanceTransaction();
        row.setTransactionKind(ADJUSTMENT);
        row.setDays(input.days());
        row.setEvidenceAssetId(input.evidenceAssetId());
        return finish(post,input.businessDate(),"POSTED",row,Map.of());
    }

    private Decision reverse(Posting post, Reverse input) {
        var rows = post.account().rows();
        var original = rows.stream().filter(x -> x.getId().getEntryNo().equals(input.entryNo())).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giao dịch gốc."));
        if (original.getCorrectionKey()!=null)
            throw new ConflictException("Giao dịch hiệu chỉnh phải được đảo bằng phiên bản hiệu chỉnh đơn nghỉ.");
        requireBasis(post, original.getBusinessDate());
        if ((original.getTransactionKind()!=ACCRUAL && original.getTransactionKind()!=ADJUSTMENT)
                || rows.stream().anyMatch(x -> input.entryNo().equals(x.getReversesEntryNo())))
            throw new ConflictException("Giao dịch không thể đảo hoặc đã được đảo.");
        requireEvidence(post,input.evidenceAssetId());
        var row = new LeaveBalanceTransaction();
        row.setTransactionKind(REVERSAL);
        row.setDays(original.getDays().negate());
        row.setReversesKind(original.getTransactionKind());
        row.setReversesEntryNo(input.entryNo());
        row.setEvidenceAssetId(input.evidenceAssetId());
        return finish(post,original.getBusinessDate(),"POSTED",row,Map.of("reverses",input.entryNo().toString()));
    }

    private Decision carry(Posting post) {
        var ctx = post.context();
        var target = post.account();
        var date = target.year().getYearStart().minusDays(1);
        if (!date.isBefore(ctx.time().date())) throw new BusinessRuleException("Chưa kết thúc năm nguồn.");
        guard.checkTarget(ctx,ctx.actor(),date);
        var previous = years.findCoveringDate(ctx.employee(),date)
                .orElseThrow(() -> new ResourceNotFoundException("Thiếu kỳ nguồn liền trước."));
        var source = load(ctx.employee(),previous.getYearStart(),true);
        if (!journal.unresolved(source.id()).isEmpty()) throw new ConflictException("Còn thiếu căn cứ năm nguồn.");
        var assignment = source(ctx.employee(),date);
        if (assignment.isEmpty()) return finish(post,date,"ISSUE_POLICY",null,Map.of("sourceId",source.id().toString()));
        var a = assignment.get();
        var p = policies.findById(a.getPolicyId()).orElseThrow();
        var amount = source.available().min(p.getMaxCarryForwardDays());
        journal.transfer(source.id(),target.id(),a,p,source.available(),post.input().requestKey());
        LeaveBalanceTransaction row = null;
        if (amount.signum()>0) {
            row = new LeaveBalanceTransaction();
            row.setTransactionKind(CARRY_FORWARD);
            row.setCarrySourceId(source.id());
            row.setDays(amount);
        }
        return finish(post,date,"POSTED",row,Map.of("sourceId",source.id().toString(),
                "sourceAvailable",source.available().toString(),"assignmentId",a.getId().toString(),
                "policyId",p.getId().toString(),"cap",p.getMaxCarryForwardDays().toString()));
    }

    private Optional<LeavePolicyAssignment> source(Long employee, LocalDate date) {
        return assignments.findEffectiveAt(employee,date).filter(a -> {
            var check = checks.status(a.getId());
            return check.issue()==null && !"PENDING".equals(check.status());
        });
    }

    private void requireBasis(Posting post, LocalDate date) {
        var year = post.account().year();
        if (date.isBefore(year.getYearStart()) || !date.isBefore(year.getNextYearStart())
                || date.isAfter(post.context().time().date()))
            throw new BusinessRuleException("Ngày giao dịch ngoài kỳ phép hoặc ở tương lai.");
        guard.checkTarget(post.context(),post.context().actor(),date);
    }

    private boolean isCeo(Long employee, LocalDate date) {
        return placements.findEffective(employee,date).map(p -> p.getManagementLevel()==ManagementLevel.CEO).orElse(false);
    }

    private boolean halfDay(BigDecimal value) {
        return value.remainder(new BigDecimal("0.5")).signum()==0;
    }

    private void requireEvidence(Posting post, Long asset) {
        if (!journal.evidence(asset,post.context().actor().accountId()))
            throw new BusinessRuleException("Cần chứng từ hợp lệ của người thực hiện.");
    }

    private Decision finish(Posting post, LocalDate basis, String outcome, LeaveBalanceTransaction row,
                            Map<String,String> details) {
        var ctx = post.context();
        var input = post.input();
        var account = post.account();
        var before = account.available();
        var after = before;
        var data = new LinkedHashMap<>(details);
        Long number = null;
        if (row != null) {
            after = before.add(row.getDays());
            if (after.signum()<0) throw new ConflictException("Giao dịch làm âm quỹ phép.");
            number = (long)account.rows().size()+1;
            row.setId(new LeaveBalanceTransactionId(account.id(),number));
            row.setEmployeeId(ctx.employee());
            row.setLeaveTypeCode(ANNUAL);
            row.setAvailableBefore(before);
            row.setBusinessDate(row.getTransactionKind()==CARRY_FORWARD ? account.year().getYearStart() : basis);
            row.setActorId(ctx.actor().accountId());
            row.setReason(input.reason().trim());
            row.setIdempotencyKey(input.requestKey().toString());
            em.persist(row);
            em.flush();
            data.put("entryNo",number.toString());
            data.put("days",row.getDays().toString());
            if (row.getEvidenceAssetId()!=null) data.put("evidenceAssetId",row.getEvidenceAssetId().toString());
        }
        guard.checkTarget(ctx,guard.access(ctx.username(),ctx.permission()),basis);
        var result = new Decision(input.requestKey(),account.id(),basis,outcome,number,after);
        journal.record(input,ctx.actor().accountId(),post.operation(),basis,result);
        data.put("requestKey",input.requestKey().toString());
        data.put("basisDate",basis.toString());
        data.put("available",after.toString());
        data.put("outcome",outcome);
        guard.audit(ctx,"LEAVE_BALANCE_"+post.operation(),"LeaveEntitlement",account.id(),input.reason(),
                Map.of("available",before.toString()),data);
        return result;
    }

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<BalanceEntry> history(Long employee, LocalDate start, String username) {
        var actor = guard.access(username, ADMIN);
        guardHistoryDate(actor, employee, start);
        var rows = load(employee, start, false).rows();
        return rows.reversed().stream().map(row -> {
            guardHistoryDate(actor, employee, row.getBusinessDate());
            return new BalanceEntry(row.getId().getEntryNo(), row.getTransactionKind().name(),
                    row.getBusinessDate(), row.getPostedAt(), row.getDays(), row.getAvailableAfter(),
                    null, row.getReversesEntryNo(), row.getCorrectionKey() != null, row.getReason());
        }).toList();
    }

    private void guardHistoryDate(AuthorizationService.Access actor, Long employee, LocalDate day) {
        if (!auth.canEmployee(actor, ADMIN, PROTECTED, employee, day)) throw AuthorizationService.denied();
    }
}
