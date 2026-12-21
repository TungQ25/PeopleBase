package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

import static com.peoplebase.api.employee.service.TemporaryInactiveRouting.*;
import static com.peoplebase.api.employee.service.TemporaryInactiveWorkflow.stale;

/** V4 persistence for the two lifecycle workflows with a reporting-line step and a final HR step. */
@Component
@RequiredArgsConstructor
class LifecycleApprovals {
    private final JdbcTemplate sql;
    private final TemporaryInactiveRouting routing;
    private final ObjectMapper json;

    record Task(long id,int step,long version,String code,long permission,Route selection,Long prior) {}
    interface Request {
        long id();
        long version();
        long author();
        Access actor();
        Target target();
        Task task();
        default LocalDate day() { return actor().date(); }
    }

    private long permissionId(String code) {
        return sql.query("select id from permissions where code=? and active",(r,n)->r.getLong(1),code)
                .stream().findFirst().orElseThrow(AuthorizationService::denied);
    }

    long open(Request c,int number,Route route,String reason) {
        Long account=route.assigned();
        long task=sql.queryForObject("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,original_approver_id,
                  assigned_to_id,routing_business_date,assigned_at,status,updated_by_id)
                values(?,?,?,?,?,?,?,case when ?::bigint is null then null else clock_timestamp() end,'PENDING',?)
                returning id
                """,Long.class,c.id(),number,route.code(),permissionId(permission(route.code())),route.original(),
                account,c.day(),account,c.actor().accountId());
        event(c,task,route.original(),route,reason);
        return task;
    }

    private void event(Request c,long task,Long from,Route route,String reason) {
        sql.update("""
                insert into approval_routing_events(request_id,task_id,from_account_id,to_account_id,actor_id,
                  business_date,reason,authorization_snapshot) values(?,?,?,?,?,?,?,?::jsonb)
                """,c.id(),task,from,route.assigned(),c.actor().accountId(),c.day(),reason,json.writeValueAsString(route));
    }

    void reassign(Request c,Route route,String reason) {
        var task=c.task();
        if (sql.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=case when ?::bigint is null then null else clock_timestamp() end,
                  routing_business_date=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and status='PENDING' and version=?
                """,route.assigned(),route.assigned(),c.day(),c.actor().accountId(),task.id(),task.version())!=1) throw stale();
        event(c,task.id(),task.selection().assigned(),route,reason);
    }

    OffsetDateTime recordDecision(Request c,boolean approve,String reason) {
        boolean resignation=RES_MANAGER.equals(c.task().code()) || RES_HR.equals(c.task().code());
        var a=c.actor();
        var task=c.task();
        String permission=permission(task.code());
        var proof=routing.proof(a,c.target(),permission);
        var route=sql.queryForObject("select routing_snapshot::text from workflow_requests where id=?",String.class,c.id());
        String snapshot=json.writeValueAsString(Map.of("route",json.readTree(route),"selection",task.selection(),
                "version",c.version(),"taskVersion",task.version(),"step",task.code(),"actor",a.accountId(),
                "day",c.day(),"proof",proof,"permission",permission,"protected",c.target().guarded()));
        var at=sql.queryForObject("select clock_timestamp()",OffsetDateTime.class);
        String status=approve?"APPROVED":"REJECTED";
        if (sql.update("""
                update approval_tasks set assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,status=?,
                    updated_at=?,updated_by_id=?,version=version+1 where id=? and request_id=? and status='PENDING'
                    and version=? and (assigned_to_id is null or assigned_to_id=?)
                """,a.accountId(),at,at,status,at,a.accountId(),task.id(),c.id(),task.version(),a.accountId())!=1) throw stale();
        sql.update("""
                insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,
                    decision,decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,
                    authority_source,authority_scope,role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
                values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb)
                """,task.id(),c.id(),c.author(),resignation?"RESIGNATION":"TEMPORARY_INACTIVE",c.target().employee(),a.accountId(),approve?"APPROVE":"REJECT",
                at,c.day(),reason,(resignation?"RES:":"TI:")+c.id()+":"+task.id()+":"+c.version(),task.permission(),
                c.target().guarded()?permissionId(PersonnelChangeAccess.WRITE_PROTECTED):null,proof.source(),
                proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId(),proof.level(),snapshot);
        return at;
    }
}
