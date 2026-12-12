package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.snapshot.Snapshots.ApprovalStep;
import com.peoplebase.api.common.snapshot.Snapshots.RoutingSnapshot;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.organization.repository.ManagerAssignmentRepository;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LeaveSubmissionRouting {
    private static final String MANAGER = "leave.approve_manager";
    private static final String HR = "leave.approve_hr";
    private final EmployeeAssignmentService organization;
    private final ManagerAssignmentRepository managers;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final JdbcTemplate jdbc;

    RoutingSnapshot prepare(long request, Long employee, Long creator, BusinessDateContext time, Set<String> warnings) {
        var placement = organization.effectiveAssignment(employee,time.date());
        var line = organization.reportingLine(placement,time.date());
        var steps = new ArrayList<ApprovalStep>();
        var heads = managers.findEffectiveHrHeads(time.date());
        boolean head = organization.isProtectedTarget(placement,time.date());
        var first = account(line.m1());
        var second = account(line.m2());
        var manager = usable(first,employee,creator,MANAGER,time) ? first :
                usable(second,employee,creator,MANAGER,time) ? second : null;
        var hr = head ? first : heads.size()==1 ? accounts.findByEmployeeId(heads.getFirst()).orElse(null) : null;
        if (!usable(hr,employee,creator,HR,time)) hr = null;

        if (head) {
            // CEO may decide once only when independently eligible for both actions.
            var combined = first!=null && manager==first && hr==first ? first : null;
            step(request,creator,time,steps,"CEO_MANAGER_HR",MANAGER,first,combined,"DUAL_AUTHORITY",warnings);
        } else {
            if (line.m1()!=null || line.m2()!=null) {
                step(request,creator,time,steps,"MANAGER",MANAGER,line.m1()==null ? second : first,manager,
                        manager==null ? "UNAVAILABLE" : manager==first ? "M1" : "M2",warnings);
            }
            step(request,creator,time,steps,"HR",HR,hr,hr,"HR_FINAL",warnings);
        }
        return new RoutingSnapshot(1,steps,false,null,null,null,null,"LEAVE_SUBMIT");
    }

    private UserAccount account(Employee employee) {
        return employee==null ? null : accounts.findByEmployeeId(employee.getId()).orElse(null);
    }

    private boolean usable(UserAccount account, Long employee, Long creator, String permission, BusinessDateContext time) {
        if (account==null || account.getId().equals(creator) || account.getEmployee().getId().equals(employee)
                || account.getEmployee().getStatus()!=EmployeeStatus.ACTIVE) return false;
        try {
            return auth.canEmployee(auth.access(account.getUsername()),permission,"leave.approve_protected",employee,time.date());
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private void step(long request, Long actor, BusinessDateContext time, List<ApprovalStep> steps, String code,
                      String permission, UserAccount original, UserAccount assigned, String reason, Set<String> warnings) {
        int number = steps.size()+1;
        Long required = jdbc.queryForObject("select id from permissions where code=?",Long.class,permission);
        Long account = assigned==null ? null : assigned.getId();
        jdbc.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,original_approver_id,
                    assigned_to_id,routing_business_date,assigned_at,status,updated_by_id)
                values (?,?,?,?,?,?,?,?,?,?)
                """,request,number,code,required,original==null ? null : original.getId(),account,time.date(),
                account==null ? null : java.sql.Timestamp.from(time.checkedAt()),number==1 ? "PENDING" : "WAITING",actor);
        if (account==null) {
            String issue = "LEAVE_"+code+"_UNAVAILABLE";
            warnings.add(issue);
            jdbc.update("""
                    insert into workflow_issues(request_id,code,blocking,reason,created_by_id)
                    values (?,?,true,'Chưa có người duyệt đủ điều kiện',?)
                    """,request,issue,actor);
        }
        steps.add(new ApprovalStep(number,code,required,account,reason));
    }
}
