package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.overtime.dto.OvertimeWorkflowDtos.Operation;
import com.peoplebase.api.overtime.service.OvertimeRequestService.Header;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class OvertimeApprovalAuthority {
    private final AuthorizationService auth;
    private final JdbcTemplate jdbc;

    private final WorkflowGrantResolver grants;
    record Authority(Proof grant, Proof protectedGrant, Long protectedPermissionId) {}

    Authority require(Access actor, long employee, Header header, Operation operation, List<LocalDate> dates) {
        boolean self = Objects.equals(actor.employeeId(),employee);
        boolean creator = header.requester()==actor.accountId();
        return switch (operation) {
            case WITHDRAW -> {
                if (!self && !creator) throw AuthorizationService.denied();
                yield require(actor,employee,dates,self ? "overtime.create" : "overtime.create_for_others","overtime.request_protected");
            }
            case CANCEL -> cancel(actor,employee,dates);
            default -> review(actor,employee,header.requester(),dates);
        };
    }

    Authority review(Access actor,long employee,long requester,List<LocalDate> dates) {
        if (Objects.equals(actor.employeeId(),employee) || requester==actor.accountId())
            throw AuthorizationService.denied();
        return require(actor,employee,dates,"overtime.approve","overtime.approve_protected");
    }

    void view(Access actor,long employee,List<LocalDate> dates) {
        require(actor,employee,dates,"overtime.view","overtime.view_protected");
    }

    Authority cancel(Access actor,long employee,List<LocalDate> dates) {
        return require(actor,employee,dates,"overtime.cancel","overtime.cancel_protected");
    }

    Authority compensation(Access actor,long employee,Header header,List<LocalDate> dates,String permission) {
        return compensation(actor,employee,header.requester(),dates,permission);
    }

    Authority compensation(Access actor,long employee,long requester,List<LocalDate> dates,String permission) {
        if (!permission.equals("overtime.view") && (Objects.equals(actor.employeeId(),employee)
                || actor.accountId()==requester)) throw AuthorizationService.denied();
        return require(actor,employee,dates,permission,permission+"_protected");
    }

    Authority confirm(Access actor,long employee,Header header,LocalDate date,boolean reopen) {
        if (Objects.equals(actor.employeeId(),employee) || actor.accountId()==header.requester())
            throw AuthorizationService.denied();
        String permission = reopen ? "overtime.unconfirm" : "overtime.confirm";
        return require(actor,employee,List.of(date),permission,permission+"_protected");
    }

    Authority calculate(Access actor,long employee,LocalDate date) {
        return require(actor,employee,List.of(date),"overtime.calculate","overtime.calculate_protected");
    }

    private Authority require(Access actor,long employee,List<LocalDate> dates,String permission,String extra) {
        var checks = new ArrayList<EmployeeAccess>();
        checks.add(auth.employeeAccess(actor,employee,actor.date()));
        for (var date : dates) checks.add(auth.employeeAccess(actor,employee,date));
        var primary = grants.proof(actor,permission,checks);
        var protectedChecks = checks.stream().filter(EmployeeAccess::protectedTarget).toList();
        if (protectedChecks.isEmpty()) return new Authority(primary,null,null);
        var additional = grants.proof(actor,extra,protectedChecks);
        return new Authority(primary,additional,jdbc.queryForObject(
                "select id from permissions where active and code=?",Long.class,extra));
    }
}
