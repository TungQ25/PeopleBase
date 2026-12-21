package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.repository.CompensationQueryStore;
import com.peoplebase.api.payroll.repository.CompensationStore;
import com.peoplebase.api.payroll.service.CompensationFoundation.Target;
import java.time.LocalDate;
import java.text.Normalizer;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CompensationQueryService {
    private final CompensationStore changes;
    private final CompensationFoundation access;
    private final CompensationQueryStore store;
    private final AuthorizationService auth;

    public List<Assignment> list(long employee, String component, LocalDate on, String username) {
        if (component != null && !CompensationEligibility.supports(component))
            throw new BusinessRuleException("Mã lương hoặc phụ cấp không hợp lệ.");
        if (on != null && (on.getYear() < 1 || on.getYear() > 9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        return find(username, employee, null, component, on);
    }

    public History history(long employee, long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID mức lương hoặc phụ cấp không hợp lệ.");
        var rows = find(username, employee, id, null, null);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy mức lương hoặc phụ cấp.");
        return new History(rows.getFirst(), store.events(id));
    }

    public Workspace workspace(WorkspaceFilter filter,String username) {
        var actor = viewer(username);
        if (filter.componentCode()!=null && !CompensationEligibility.supports(filter.componentCode()))
            throw new BusinessRuleException("Mã lương hoặc phụ cấp không hợp lệ.");
        var date = filter.effectiveOn();
        if (date!=null && (date.getYear()<1 || date.getYear()>9999))
            throw new BusinessRuleException("Ngày tra cứu không hợp lệ.");
        var labelCache = new HashMap<Long,EmployeeLabel>();
        var visibility = new HashMap<Target,Boolean>();
        var rows = new ArrayList<WorkspaceRow>();
        var term = normalized(filter.search());
        int limit = Objects.requireNonNullElse(filter.limit(),20);
        long active = 0, future = 0;
        Long next = null;
        for (var item : store.workspace(filter.employeeId(),filter.componentCode())) {
            var target = target(item);
            if (!visibility.computeIfAbsent(target,key -> access.canReadScope(actor,key,null))) continue;
            var employee = labelCache.computeIfAbsent(item.employeeId(),id -> label(actor,id));
            if (!matches(employee,term)) continue;
            if (covers(item,actor.date())) active++;
            if (item.effectiveFrom().isAfter(actor.date())) future++;
            if (date!=null && (!covers(item,date) || !access.canReadScope(actor,target,date))) continue;
            if (filter.beforeId()!=null && item.id()>=filter.beforeId()) continue;
            if (rows.size()<limit) rows.add(row(item,employee));
            else if (next==null) next = rows.getLast().assignment().id();
        }
        return new Workspace(actor.date(),active,future,rows,next);
    }

    public AssignmentDetail detail(long employee,long id,String username) {
        var actor = viewer(username);
        if (employee<=0 || id<=0) throw new BusinessRuleException("Nhân viên hoặc phân bổ không hợp lệ.");
        access.checkReadScope(actor,employee,null,List.of(),CompensationFoundation.VIEW);
        var item = readable(actor,employee,id).orElseThrow(
                () -> new ResourceNotFoundException("Không tìm thấy mức lương hoặc phụ cấp."));
        Long predecessor = store.predecessor(id,employee);
        if (predecessor!=null && readable(actor,employee,predecessor).isEmpty()) predecessor = null;
        var events = store.events(id).stream().map(event -> {
            if (event.successorId()==null || readable(actor,employee,event.successorId()).isPresent()) return event;
            return new Event(event.action(),event.actorId(),event.occurredAt(),event.reason(),event.effectiveTo(),event.decisionAssetId(),null);
        }).toList();
        boolean canChange = item.effectiveTo()==null && actor.has(CompensationFoundation.MANAGE)
                && access.canChangeScope(actor,target(item));
        return new AssignmentDetail(row(item,label(actor,employee)),events,predecessor,canChange,
                canChange ? changes.lockedThrough(item.effectiveFrom()) : null);
    }

    private List<Assignment> find(String username, long employee, Long id, String component, LocalDate on) {
        if (employee <= 0) throw new BusinessRuleException("ID nhân viên không hợp lệ.");
        access.checkReadScope(username, employee, on, List.of());
        var rows = store.find(employee, id, component, on);
        if (!rows.isEmpty()) access.checkReadScope(username, employee, on, rows.stream()
                .map(r -> new Target(r.employeeId(), r.effectiveFrom(), r.effectiveTo())).toList());
        return rows;
    }

    private Access viewer(String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (!actor.has(CompensationFoundation.VIEW)) throw AuthorizationService.denied();
        return actor;
    }

    private Optional<Assignment> readable(Access actor,long employee,long id) {
        return store.find(employee,id,null,null).stream()
                .filter(item -> access.canReadScope(actor,target(item),null)).findFirst();
    }

    private EmployeeLabel label(Access actor,long id) {
        return auth.canEmployee(actor,"employee.view","employee.view_protected",id,actor.date())
                ? store.employee(id) : new EmployeeLabel(id,null,null);
    }

    private static WorkspaceRow row(Assignment item,EmployeeLabel employee) {
        return new WorkspaceRow(item,item.rate().stripTrailingZeros().toPlainString(),employee);
    }

    private static Target target(Assignment assignment) {
        return new Target(assignment.employeeId(),assignment.effectiveFrom(),assignment.effectiveTo());
    }

    private static boolean covers(Assignment assignment,LocalDate date) {
        return !assignment.effectiveFrom().isAfter(date)
                && (assignment.effectiveTo()==null || date.isBefore(assignment.effectiveTo()));
    }

    private static boolean matches(EmployeeLabel employee,String term) {
        return normalized(employee.name()).contains(term) || normalized(employee.code()).contains(term)
                || term.equals(Long.toString(employee.id())) || term.equals("#"+employee.id());
    }

    private static String normalized(String value) {
        return Normalizer.normalize(Objects.toString(value,"").strip(),Normalizer.Form.NFD)
                .replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replace('đ','d');
    }
}
