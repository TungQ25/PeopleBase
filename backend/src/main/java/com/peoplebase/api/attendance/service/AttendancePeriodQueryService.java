package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.entity.AttendanceCycle;
import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.entity.AttendancePeriodVersion;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class AttendancePeriodQueryService {
    private final AttendancePeriodRepository periods;
    private final AttendancePeriodCoverageRepository coverage;
    private final AttendancePeriodFoundation foundation;
    private final AuthorizationService auth;
    private final AttendanceCycleRepository cycles;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final AttendancePeriodService commands;
    private final JdbcTemplate jdbc;
    private final AttendancePublicationRepository publications;

    public PeriodWorkspace workspace(Long cycleId, AttendancePeriod.State state, LocalDate from, LocalDate to,
                                     int page, int size, String username) {
        if (page<0 || size<1 || size>100 || cycleId!=null && cycleId<1 || (from==null)!=(to==null)
                || from!=null && (from.getYear()<1 || to.getYear()>9999 || to.isBefore(from) || to.toEpochDay()-from.toEpochDay()>=366))
            throw new BusinessRuleException("Chọn khoảng từ 1 đến 366 ngày và bộ lọc hợp lệ.");
        var actor = manager(username);
        var time = calendar.businessDateContext(clock);
        var choices = new LinkedHashMap<Long,CycleOption>();
        var visible = new ArrayList<VisiblePeriod>();
        for (var period : periods.findAllByOrderByStartDateDescIdDesc()) {
            var scope = scope(period);
            if (!foundation.canAccess(actor,Action.VIEW,scope.targets())) continue;
            var cycle = choices.computeIfAbsent(period.getCycleId(),this::cycleOption);
            if (cycleId!=null && !cycleId.equals(period.getCycleId()) || state!=null && state!=period.getState()) continue;
            if (from!=null && (period.getEndDate().isBefore(from) || period.getStartDate().isAfter(to))) continue;
            visible.add(new VisiblePeriod(period,cycle,scope));
        }
        int offset = (int)Math.min((long)page*size,visible.size());
        int end = (int)Math.min((long)offset+size,visible.size());
        var items = visible.subList(offset,end).stream().map(p -> workspaceItem(actor,p.period(),p.cycle(),p.scope())).toList();
        return new PeriodWorkspace(time.date(),time.timezone(),List.copyOf(choices.values()),new Page<>(page,size,visible.size(),items));
    }

    public PeriodItem workspacePeriod(long id,String username) {
        var actor = manager(username);
        var period = requirePeriod(id);
        var scope = viewScope(actor,period);
        return workspaceItem(actor,period,cycleOption(period.getCycleId()),scope);
    }

    public PublishedResults publishedResults(long id,int sequence,int page,int size,String username) {
        publishedPage(page,size);
        var actor = manager(username);
        var period = requirePeriod(id);
        viewScope(actor,period);
        var version = sealedVersion(id,sequence);
        var summary = publications.summary(version.periodVersionId());
        var rows = publications.results(version.periodVersionId(),size,(long)page*size);
        return new PublishedResults(id,version,summary,new Page<>(page,size,summary.resultCount(),rows));
    }

    public PublicationComparison compare(long id,int fromVersion,int toVersion,int page,int size,String username) {
        publishedPage(page,size);
        if (fromVersion<=0 || fromVersion>=toVersion)
            throw new BusinessRuleException("Chọn hai phiên đã chốt theo thứ tự trước và sau.");
        var actor = manager(username);
        var period = requirePeriod(id);
        viewScope(actor,period);
        var before = sealedVersion(id,fromVersion);
        var after = sealedVersion(id,toVersion);
        long left=before.periodVersionId(), right=after.periodVersionId();
        var counts = publications.counts(left,right);
        return new PublicationComparison(id,before,after,publications.summary(left),publications.summary(right),
                counts.added(),counts.removed(),counts.resultChanged(),counts.sourceOnly(),counts.employees(),counts.sourceDays(),
                new Page<>(page,size,counts.total(),publications.changes(left,right,size,(long)page*size)));
    }

    private void publishedPage(int page,int size) {
        if (page<0 || size<1 || size>100) throw new BusinessRuleException("Cần page không âm và size từ 1 đến 100.");
    }

    private PeriodRevision sealedVersion(long id,int number) {
        if (number<=0) throw new BusinessRuleException("Số phiên đã chốt phải lớn hơn 0.");
        return periods.findVersion(id,number).filter(v -> v.getSealed()).map(this::revision)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phiên đã chốt của kỳ công."));
    }

    public ReconciliationPreview preview(long id,long expectedVersion,LocalDate from,LocalDate to,String username) {
        AttendancePeriodService.validateReconciliationDates(id,from,to);
        var actor = manager(username);
        var period = requirePeriod(id);
        var scope = viewScope(actor,period);
        if (!foundation.canAccess(actor,Action.RECONCILE,scope.targets())) throw AuthorizationService.denied();
        if (period.getVersion()!=expectedVersion) throw new ConflictException("Kỳ công đã thay đổi. Vui lòng tải lại.");
        var today = calendar.businessDateContext(clock).date();
        var days = commands.reconciliationDays(period,period.getState(),scope.days(),from,to,today);
        var ids = new TreeSet<Long>();
        days.forEach(day -> ids.add(day.scheduleId()));
        var schedules = coverage.schedules(ids);
        return new ReconciliationPreview(id,period.getVersion(),from,to,
                (int)days.stream().map(AttendancePeriodCoverageRepository.Day::employeeId).distinct().count(),days.size(),schedules);
    }

    public ReconciliationProgress progress(long id,UUID requestKey,String username) {
        var actor = manager(username);
        var period = requirePeriod(id);
        viewScope(actor,period);
        var keys = jdbc.queryForList("""
                select request_key from attendance_period_reconciliation_commands
                where period_id=? and (cast(? as uuid) is null or request_key=?)
                order by recorded_at desc,request_key desc limit 1
                """,UUID.class,id,requestKey,requestKey);
        if (keys.isEmpty()) return null;
        var key = keys.getFirst();
        var targets = jdbc.query("""
                select t.employee_id,t.work_date from attendance_period_reconciliation_commands c
                join attendance_automation_tasks t on t.id=any(c.task_ids) where c.request_key=?
                """,(rs,n)->new Target(rs.getLong(1),rs.getObject(2,LocalDate.class)),key);
        if (!foundation.canAccess(actor,Action.VIEW,targets)) throw AuthorizationService.denied();
        return jdbc.queryForObject("""
                select c.recorded_at,(c.result->>'from')::date range_from,(c.result->>'to')::date range_to,
                    (c.result->>'employeeCount')::integer employees,cardinality(c.task_ids) tasks,
                    count(*) filter (where t.state='READY') ready,
                    count(*) filter (where t.state='RUNNING') running,
                    count(*) filter (where t.state='WAITING') waiting,
                    count(*) filter (where t.state='DONE') done
                from attendance_period_reconciliation_commands c
                join attendance_automation_tasks t on t.id=any(c.task_ids)
                where c.request_key=? group by c.request_key
                """,(rs,n)->new ReconciliationProgress(key,rs.getTimestamp("recorded_at").toInstant(),
                rs.getObject("range_from",LocalDate.class),rs.getObject("range_to",LocalDate.class),rs.getInt("employees"),
                rs.getInt("tasks"),rs.getInt("ready"),rs.getInt("running"),rs.getInt("waiting"),rs.getInt("done")),key);
    }

    private record ViewScope(List<AttendancePeriodCoverageRepository.Day> days, List<Target> targets) {}
    private record VisiblePeriod(AttendancePeriod period,CycleOption cycle,ViewScope scope) {}

    private ViewScope scope(AttendancePeriod period) {
        var days = coverage.days(period.getCycleId(),period.getStartDate(),period.getEndDate());
        var employees = new TreeSet<>(coverage.linkedEmployees(period.getId()));
        days.forEach(day -> employees.add(day.employeeId()));
        coverage.overtimeBlockers(period.getId()).forEach(day -> employees.add(day.employeeId()));
        var dates = period.getStartDate().datesUntil(period.getEndDate().plusDays(1)).toList();
        return new ViewScope(days,employees.stream().flatMap(e -> dates.stream().map(d -> new Target(e,d))).toList());
    }

    private Access manager(String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (!actor.has(Action.VIEW.permission)) throw AuthorizationService.denied();
        return actor;
    }

    private ViewScope viewScope(Access actor,AttendancePeriod period) {
        var scope = scope(period);
        if (!foundation.canAccess(actor,Action.VIEW,scope.targets())) throw AuthorizationService.denied();
        return scope;
    }

    private CycleOption cycleOption(long id) {
        AttendanceCycle cycle = cycles.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chu kỳ công."));
        return new CycleOption(id,cycle.getCode(),cycle.getRevisionNo());
    }

    private AttendancePeriod requirePeriod(long id) {
        if (id<=0) throw new BusinessRuleException("ID kỳ công phải lớn hơn 0.");
        return periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ công."));
    }

    private PeriodItem workspaceItem(Access actor,AttendancePeriod period,CycleOption cycle,ViewScope scope) {
        var state = period.getState();
        boolean finalized = state==AttendancePeriod.State.FINALIZED;
        boolean canReview = (state==AttendancePeriod.State.OPEN || state==AttendancePeriod.State.REOPENED)
                && foundation.canAccess(actor,Action.MANAGE,scope.targets());
        boolean reopenAuthority = finalized && foundation.canAccess(actor,Action.REOPEN,scope.targets());
        String reopenBlocker = reopenAuthority ? reopenBlocker(period) : null;
        return new PeriodItem(toSummary(period),cycle,finalized ? 0 : coverage.blockingIssueIds(period.getId()).size(),
                canReview,!finalized && foundation.canAccess(actor,Action.RECONCILE,scope.targets()),
                state==AttendancePeriod.State.REVIEWING && foundation.canAccess(actor,Action.FINALIZE,scope.targets()),
                reopenAuthority && reopenBlocker==null,reopenBlocker);
    }

    private String reopenBlocker(AttendancePeriod period) {
        var number=period.getCurrentFinalizedVersionNo();
        if(number==null) return "Chưa xác minh được phiên đã chốt để mở lại.";
        var sealed=periods.findVersion(period.getId(),number)
                .filter(v->v.getSealed() && !v.getFinalizedAt().isAfter(clock.instant()));
        if (sealed.isEmpty()) return "Chưa xác minh được phiên đã chốt để mở lại.";
        return coverage.reopenBlocked(period.getId(),sealed.get().getId())
                ? "Cần đối soát nguồn đã chốt và dữ liệu phụ thuộc trước khi mở lại kỳ." : null;
    }

    public List<PeriodSummary> list(long cycleId, LocalDate from, LocalDate to, String username) {
        if (cycleId <= 0 || to.isBefore(from) || to.toEpochDay() - from.toEpochDay() >= 366)
            throw new BusinessRuleException("Cần Cycle hợp lệ và khoảng từ 1 đến 366 ngày.");
        long actor = viewer(username);
        var visible = new ArrayList<PeriodSummary>();
        for (var p : periods.findByCycleIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDesc(
                cycleId, to, from)) {
            summary(p, username, actor).ifPresent(visible::add);
        }
        return List.copyOf(visible);
    }

    public PeriodSummary detail(long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID kỳ công phải lớn hơn 0.");
        long actor = viewer(username);
        return summary(periods.findById(id).orElseThrow(
                () -> new ResourceNotFoundException("Không tìm thấy kỳ công.")), username, actor)
                .orElseThrow(AuthorizationService::denied);
    }

    public PeriodHistory history(long id, String username) {
        var header = detail(id, username);
        var versions = periods.findVersions(id).stream().map(this::revision).toList();
        var reopens = periods.findReopens(id).stream().map(r -> new ReopenEvent(r.getVersionNo(),
                r.getReopenedById(), r.getReopenedAt(), r.getReason())).toList();
        return new PeriodHistory(header, versions, reopens, coverage.events(id));
    }

    private PeriodRevision revision(AttendancePeriodVersion v) {
        return new PeriodRevision(v.getId(),v.getVersionNo(),v.getSealed(),v.getReviewedById(),v.getReviewedAt(),
                v.getFinalizedById(),v.getFinalizedAt());
    }

    private long viewer(String username) {
        var actor = auth.access(username);
        if (!actor.has(Action.VIEW.permission)) throw AuthorizationService.denied();
        return actor.accountId();
    }

    private Optional<PeriodSummary> summary(AttendancePeriod p, String username, long actor) {
        return foundation.canView(username,actor,scope(p).targets()) ? Optional.of(toSummary(p)) : Optional.empty();
    }

    private PeriodSummary toSummary(AttendancePeriod p) {
        return new PeriodSummary(p.getId(),p.getCycleId(),p.getStartDate(),p.getEndDate(),p.getState(),
                p.getVersion(),p.getCurrentFinalizedVersionNo(),p.getCreatedById(),p.getCreatedAt());
    }
}
