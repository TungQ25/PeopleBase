package com.peoplebase.api.leave.service;

import com.peoplebase.api.leave.dto.BalanceEntry;

import com.peoplebase.api.attendance.repository.AssignmentSourceRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.leave.dto.LeaveBalanceDtos.*;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.RequestBalance;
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
import org.springframework.security.access.AccessDeniedException;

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
    private record Initialization(AnnualPolicy policy, String blocker, LocalDate basis) {}
    private record AccrualBasis(LocalDate date, LocalDate join, LocalDate lastWorkingDate, Long departureId, String issue) {}

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Balance balance(Long employee, LocalDate start, String username) {
        var actor = guard.access(username, ADMIN);
        if (!auth.canEmployee(actor, ADMIN, PROTECTED, employee, start)) throw AuthorizationService.denied();
        return summarize(employee, start, actor, ADMIN, PROTECTED);
    }

    Balance personal(AuthorizationService.Access actor, LocalDate start) {
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor, "leave.view", employee)) throw AuthorizationService.denied();
        if (start != null) {
            validateYear(start);
            if (!auth.canEmployee(actor,"leave.view","leave.view_protected",employee,start)) throw AuthorizationService.denied();
            return summarize(employee,start,actor,"leave.view","leave.view_protected");
        }
        return years.findCoveringDate(employee, actor.date()).map(y ->
                summarize(employee, y.getYearStart(), actor, "leave.view", "leave.view_protected")).orElse(null);
    }

    List<RequestBalance> requestBalances(Access actor,long employee,long request,List<LocalDate> dates) {
        if (!actor.hasOrganization(ADMIN) || !auth.canEmployee(actor,ADMIN,PROTECTED,employee,actor.date())) return List.of();
        var starts = new TreeSet<LocalDate>();
        dates.forEach(date -> years.findCoveringDate(employee,date).ifPresent(year -> starts.add(year.getYearStart())));
        var result = new ArrayList<RequestBalance>();
        for (var start : starts) {
            if (!auth.canEmployee(actor,ADMIN,PROTECTED,employee,start)) continue;
            var account = load(employee,start,false);
            if (!account.rows().stream().allMatch(row -> auth.canEmployee(actor,ADMIN,PROTECTED,employee,row.getBusinessDate()))) continue;
            var balance = summarize(account,employee,actor,ADMIN,PROTECTED);
            var outcomes = journal.outcomes(account.id());
            var held = account.rows().stream().filter(row -> row.getTransactionKind()==RESERVE
                    && Objects.equals(row.getRelatedLeaveRequestId(),request) && !outcomes.containsKey(row.getId().getEntryNo()))
                    .map(row -> row.getDays().negate()).reduce(ZERO,BigDecimal::add);
            result.add(new RequestBalance(balance.yearStart(),balance.nextYearStart(),balance.entitled(),balance.used(),
                    balance.available(),balance.pending(),held,balance.closed()));
        }
        return List.copyOf(result);
    }

    private Balance summarize(Long employee, LocalDate start, AuthorizationService.Access actor,
                              String permission, String protectedPermission) {
        return summarize(load(employee, start, false), employee, actor, permission, protectedPermission);
    }

    private Balance summarize(Account account, Long employee, Access actor, String permission, String protectedPermission) {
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
        return new Balance(account.id(), account.year().getYearStart(), account.year().getNextYearStart(), earned, carried, adjusted,
                closed ? ZERO : pending, closed ? pending : ZERO, used, account.available(), closed, issues);
    }

    public Decision execute(Long employee, LocalDate start, @NotNull @Valid Command input, String username) {
        return execute(employee, start, input, username, false);
    }

    public Decision initialize(Long employee, LocalDate start, @NotNull @Valid Open input, String username) {
        return execute(employee, start, input, username, true);
    }

    private Decision execute(Long employee, LocalDate start, Command input, String username, boolean verifyInitialization) {
        validateYear(start);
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
            LocalDate basis = start;
            if (verifyInitialization) {
                var context = initialization(ctx.actor(), employee, start, ctx.time().date(), true);
                if (context.blocker() != null) throw new ConflictException(context.blocker());
                basis = context.basis();
                guard.checkTarget(ctx, ctx.actor(), basis);
            }
            var year = new LeaveEntitlement();
            year.setEmployeeId(employee);
            year.setLeaveTypeCode(ANNUAL);
            year.setYearStart(start);
            year.setNextYearStart(start.plusYears(1));
            year.setCreatedById(ctx.actor().accountId());
            years.saveAndFlush(year);
            var details = new LinkedHashMap<String,String>();
            details.put("nextYearStart", year.getNextYearStart().toString());
            if (verifyInitialization) details.put("policyCheckedOn", basis.toString());
            return finish(new Posting(ctx, new Account(year,List.of()), input, operation), start, "OPENED", null, details);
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

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AnnualWorkspace workspace(Long id, LocalDate start, String username) {
        validateYear(start);
        var actor = guard.access(username, ADMIN);
        guardHistoryDate(actor, id, start);
        var employee = em.find(Employee.class, id);
        if (employee == null) throw new ResourceNotFoundException("Không tìm thấy nhân viên.");
        boolean named = auth.canEmployee(actor, "employee.view", "employee.view_protected", id, actor.date());
        var person = new AnnualEmployee(id, named ? employee.getEmployeeCode() : null,
                named ? employee.getFirstName() + " " + employee.getLastName() : null);
        var time = guard.businessTime();
        var year = years.findByEmployeeIdAndYearStart(id, start).orElse(null);
        var type = em.find(LeaveType.class, ANNUAL);
        boolean active = type != null && type.getStatus() == LeaveType.Status.ACTIVE;
        var context = initialization(actor, id, start, time.date(), active);
        if (year == null) return new AnnualWorkspace(person, time.date(), time.timezone(), start, start.plusYears(1), context.policy(),
                context.blocker(), false, null, List.of(), null);

        var account = new Account(year, ledger.findByIdEntitlementIdOrderByIdEntryNoAsc(year.getId()));
        var balance = summarize(account, id, actor, ADMIN, PROTECTED);
        boolean canAdjust = !balance.closed() && !id.equals(actor.employeeId()) && actor.hasOrganization(ADJUST)
                && auth.canEmployee(actor, ADJUST, PROTECTED, id, start);
        var entries = account.rows().reversed().stream().map(row -> new AnnualEntry(row.getId().getEntryNo(),
                row.getTransactionKind().name(), row.getBusinessDate(), row.getPostedAt(), row.getDays(),
                row.getAvailableBefore(), row.getAvailableAfter(), row.getReversesEntryNo(), row.getCorrectionKey() != null,
                row.getActorId(), row.getReason())).toList();
        String reason = em.createQuery("""
                select a.reason from AuditLog a where a.entityType = 'LeaveEntitlement'
                and a.entityId = :id and a.action = 'LEAVE_BALANCE_OPEN' and a.reason is not null order by a.id
                """, String.class).setParameter("id", year.getId()).setMaxResults(1).getResultStream().findFirst().orElse(null);
        return new AnnualWorkspace(person, time.date(), time.timezone(), start, year.getNextYearStart(), context.policy(),
                "Kỳ phép đã tồn tại.", canAdjust, balance, entries,
                new AnnualOpening(year.getCreatedById(), year.getCreatedAt(), reason));
    }

    private Initialization initialization(Access actor, Long employee, LocalDate start, LocalDate today, boolean active) {
        var last = start.plusYears(1).minusDays(1);
        LocalDate basis = today.isBefore(start) ? start : today.isAfter(last) ? last : today;
        var departure = sources.approvedLastWorkingDates(employee);
        if (departure.size() > 1 || (!departure.isEmpty() && departure.getFirst().getLastWorkingDate() == null))
            return new Initialization(null, "Chưa xác minh được ngày làm việc cuối.", basis);
        if (!departure.isEmpty() && departure.getFirst().getLastWorkingDate().isBefore(basis))
            basis = departure.getFirst().getLastWorkingDate();
        if (!auth.canEmployee(actor, ADMIN, PROTECTED, employee, basis))
            return new Initialization(null, "Phạm vi hiện hành không bao phủ ngày đối chiếu chính sách.", basis);
        var join = em.find(Employee.class, employee).getActualJoinDate();
        if (basis.isBefore(start) || join == null || join.isAfter(basis) || sources.hasUnpublishedPlan(employee, basis))
            return new Initialization(null, "Chưa xác minh được quan hệ lao động trong kỳ phép.", basis);
        var assignment = source(employee, basis).orElse(null);
        var policy = assignment == null ? null : policies.findById(assignment.getPolicyId()).orElse(null);
        var reference = policy == null ? null : new AnnualPolicy(policy.getCode(), policy.getName(), policy.getRevisionNo(), basis);
        String blocker = employee.equals(actor.employeeId()) ? "Bạn cần người có quyền khác khởi tạo quỹ cho mình."
                : !active || isCeo(employee, start) || isCeo(employee, basis) ? "Đối tượng hoặc loại nghỉ chưa đủ điều kiện khởi tạo."
                : start.isAfter(today.plusYears(1)) ? "Ngày đầu kỳ vượt quá phạm vi khởi tạo năm kế tiếp."
                : reference == null ? "Chưa có chính sách phép năm đã xác minh tại ngày đối chiếu."
                : years.existsByEmployeeIdAndYearStartLessThanAndNextYearStartGreaterThan(employee, start.plusYears(1), start)
                    ? "Kỳ phép đã tồn tại hoặc giao với một kỳ đang có." : null;
        return new Initialization(reference, blocker, basis);
    }

    private void validateYear(LocalDate start) {
        if (start.getYear() < 1 || start.getYear() > 9998)
            throw new BusinessRuleException("Ngày đầu kỳ không hợp lệ.");
    }

    Optional<Balance> visibleBalance(LeaveEntitlement year, Access actor) {
        try {
            guardHistoryDate(actor, year.getEmployeeId(), year.getYearStart());
            return Optional.of(summarize(year.getEmployeeId(), year.getYearStart(), actor, ADMIN, PROTECTED));
        } catch (AccessDeniedException ex) {
            return Optional.empty();
        }
    }

    private void validateMonth(LocalDate month) {
        if (month.getDayOfMonth()!=1 || month.getYear()<1 || month.getYear()>9999)
            throw new BusinessRuleException("Tháng phải bắt đầu từ ngày 01.");
    }

    private AccrualBasis accrualBasis(Employee employee, LocalDate month) {
        var end = month.plusMonths(1).minusDays(1);
        var join = employee.getActualJoinDate();
        var dates = sources.approvedLastWorkingDates(employee.getId());
        if (join == null || dates.size()>1 || (!dates.isEmpty() && dates.getFirst().getLastWorkingDate()==null)
                || (dates.isEmpty() && employee.getStatus()==EmployeeStatus.RESIGNED)
                || sources.hasUnpublishedPlan(employee.getId(), end))
            return new AccrualBasis(end, join, null, null, "ISSUE_EMPLOYMENT");
        var last = dates.isEmpty() ? null : dates.getFirst().getLastWorkingDate();
        var basis = last != null && last.isBefore(end) ? last : end;
        String issue = basis.isBefore(month) || basis.isBefore(join) || isCeo(employee.getId(), basis)
                ? "OUTSIDE_EMPLOYMENT" : null;
        return new AccrualBasis(basis, join, last, dates.isEmpty() ? null : dates.getFirst().getRequestId(), issue);
    }

    private Decision accrue(Posting post, Accrue input) {
        var ctx = post.context();
        var month = input.month();
        validateMonth(month);
        var end = month.plusMonths(1).minusDays(1);
        if (!end.isBefore(ctx.time().date())) throw new BusinessRuleException("Chưa kết thúc tháng tích lũy.");
        if (post.account().rows().stream().anyMatch(row -> month.equals(row.getAccrualMonth())))
            throw new ConflictException("Tháng đã được ghi nhận.");
        var employee = em.find(Employee.class, ctx.employee());
        em.refresh(employee);
        var context = accrualBasis(employee, month);
        var basis = context.date();
        if ("OUTSIDE_EMPLOYMENT".equals(context.issue()))
            throw new BusinessRuleException("Tháng nằm ngoài thời gian được xét phép.");
        requireBasis(post, basis);
        if (context.issue() != null) return finish(post,basis,context.issue(),null,Map.of("month",month.toString()));
        var data = new LinkedHashMap<String,String>();
        data.put("month",month.toString());
        data.put("join",context.join().toString());
        data.put("lastWorkingDate",Objects.toString(context.lastWorkingDate(),"OPEN"));
        if (context.departureId() != null) data.put("resignationId",context.departureId().toString());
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
        var first = context.join().isAfter(month) ? context.join() : month;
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

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public MonthlyReview monthlyReview(Long id, LocalDate month, String username) {
        validateMonth(month);
        var actor = guard.access(username, ADMIN);
        guardHistoryDate(actor, id, month);
        var subject = reviewSubject(actor, id);
        if (!month.plusMonths(1).minusDays(1).isBefore(subject.businessDate()))
            return new MonthlyReview(subject, month, null, null, null, null, null, "MONTH_OPEN", false, List.of());
        var context = accrualBasis(em.find(Employee.class, id), month);
        guardHistoryDate(actor, id, context.date());
        var history = reviewHistory(actor, id, null, "ACCRUAL", month);
        var year = years.findCoveringDate(id, context.date()).orElse(null);
        LocalDate start = year == null ? null : year.getYearStart();
        if (start != null) guardHistoryDate(actor, id, start);
        var policy = context.issue() == null ? source(id, context.date()).map(a -> policies.findById(a.getPolicyId()).orElseThrow())
                .map(p -> new AccrualPolicy(p.getCode(), p.getRevisionNo(), p.getAnnualEntitlementDays(), p.getMonthlyAccrualDays()))
                .orElse(null) : null;
        String state;
        if (history.stream().anyMatch(d -> d.outcome().equals("POSTED"))) state = "POSTED";
        else if ("OUTSIDE_EMPLOYMENT".equals(context.issue())) state = context.issue();
        else if (year == null) state = "MISSING_BALANCE";
        else if (journal.closed(year.getId())) state = "YEAR_CLOSED";
        else if (context.issue() != null) state = context.issue();
        else state = policy == null ? "ISSUE_POLICY" : "READY";
        boolean canRecord = !id.equals(actor.employeeId()) && Set.of("READY", "ISSUE_POLICY", "ISSUE_EMPLOYMENT").contains(state);
        return new MonthlyReview(subject, month, start, context.date(), context.join(), context.lastWorkingDate(),
                policy, state, canRecord, history);
    }

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public CarryReview carryReview(Long id, LocalDate targetStart, String username) {
        validateYear(targetStart);
        var actor = guard.access(username, ADMIN);
        guardHistoryDate(actor, id, targetStart);
        var subject = reviewSubject(actor, id);
        var end = targetStart.minusDays(1);
        var target = years.findByEmployeeIdAndYearStart(id, targetStart).orElse(null);
        if (target == null) return new CarryReview(subject, targetStart, null, end, "MISSING_TARGET", false, null, null, List.of());
        if (!end.isBefore(subject.businessDate()))
            return new CarryReview(subject, targetStart, null, end, "SOURCE_NOT_ENDED", false, null, null, List.of());
        guardHistoryDate(actor, id, end);
        var previous = years.findCoveringDate(id, end).orElse(null);
        var history = reviewHistory(actor, id, target.getId(), "CARRY", null);
        if (previous == null)
            return new CarryReview(subject, targetStart, null, end, "MISSING_SOURCE", false, null, null, history);
        var start = previous.getYearStart();
        guardHistoryDate(actor, id, start);
        var summary = summarize(id, start, actor, ADMIN, PROTECTED);
        var frozen = journal.frozenCarry(previous.getId(), target.getId()).orElse(null);
        if (frozen != null) {
            // Audit and reserve outcomes refer to this closing, never the current policy or current year's quỹ.
            summarize(id, targetStart, actor, ADMIN, PROTECTED);
            return new CarryReview(subject, targetStart, start, end, "POSTED", false, frozen,
                    journal.reserveReview(previous.getId(), target.getId()), history);
        }
        if (summary.closed() || journal.closed(target.getId()) || !summary.issues().isEmpty()) {
            String state = summary.closed() || journal.closed(target.getId()) ? "YEAR_CLOSED" : "SOURCE_ISSUES";
            return new CarryReview(subject, targetStart, start, end, state, false, null, null, history);
        }
        var terms = source(id, end).map(a -> policies.findById(a.getPolicyId()).orElseThrow())
                .map(p -> new CarryTerms(p.getCode(), p.getRevisionNo(), summary.available(), p.getMaxCarryForwardDays(),
                        summary.available().min(p.getMaxCarryForwardDays()))).orElse(null);
        return new CarryReview(subject, targetStart, start, end, terms == null ? "ISSUE_POLICY" : "READY",
                !id.equals(actor.employeeId()), terms, journal.reserveReview(previous.getId(), null), history);
    }

    private ReviewSubject reviewSubject(Access actor, Long id) {
        var employee = em.find(Employee.class, id);
        if (employee == null) throw new ResourceNotFoundException("Không tìm thấy nhân viên.");
        var named = auth.canEmployee(actor, "employee.view", "employee.view_protected", id, actor.date());
        var person = new AnnualEmployee(id, named ? employee.getEmployeeCode() : null,
                named ? employee.getFirstName() + " " + employee.getLastName() : null);
        var time = guard.businessTime();
        return new ReviewSubject(person, time.date(), time.timezone());
    }

    private List<ReviewDecision> reviewHistory(Access actor, Long employee, Long year, String operation, LocalDate month) {
        var rows = journal.reviewHistory(employee, year, operation, month, actor.accountId());
        for (var row : rows) {
            guardHistoryDate(actor, employee, row.yearStart());
            guardHistoryDate(actor, employee, row.basisDate());
        }
        return rows;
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
