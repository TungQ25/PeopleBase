package com.peoplebase.api;

import com.peoplebase.api.employee.dto.LifecycleTasks.*;
import com.peoplebase.api.employee.service.LifecycleTaskService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.auth.security.JwtTokenService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("api")
@Tag("concurrency")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts={"/api-fixture.sql","/api-lifecycle-tasks.sql"},executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class LifecycleTaskApiTests extends ApiTestSupport {
    @DynamicPropertySource static void life07Schema(DynamicPropertyRegistry properties) {
        properties.add("spring.flyway.schemas",()->"life07_tasks_api");
        properties.add("spring.flyway.default-schema",()->"life07_tasks_api");
        properties.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to life07_tasks_api,public");
        properties.add("spring.jpa.properties.hibernate.default_schema",()->"life07_tasks_api");
    }
    @Autowired PlatformTransactionManager transactions;
    @Autowired LifecycleTaskService service;
    @Autowired UserAccountRepository userAccounts;
    @Autowired JwtProperties jwt;
    @Autowired javax.sql.DataSource dataSource;
    // Exercise real JWT/session/grants without repeatedly testing the separate login throttle.
    private String member(int id) {return new JwtTokenService(jwt).issue(userAccounts.findById((long)id).orElseThrow()).value();}
    private String owner() {return new JwtTokenService(jwt).issue(userAccounts.findByUsernameIgnoreCase(OWNER).orElseThrow()).value();}
    private JsonNode createCase(String token,long employee)throws Exception {
        return call(post("/api/lifecycle-cases"),token,Map.of("employeeId",employee,"kind","ONBOARDING","reason","Synthetic manual checklist"),201);
    }
    private JsonNode readCase(String token,String id)throws Exception {return call(get("/api/lifecycle-cases/"+id),token,null,200);}
    private Map<String,Object> definition(String title,long assignee,long version,boolean mandatory) {
        return new LinkedHashMap<>(Map.of("title",title,"description","Synthetic task description","assigneeId",assignee,
                "version",version,"mandatory",mandatory,"reason","Synthetic task assignment"));
    }
    private JsonNode createTask(String token,String caseId,String title,long assignee,boolean mandatory)throws Exception {
        long version=readCase(token,caseId).path("version").asLong();
        return call(post("/api/lifecycle-cases/"+caseId+"/tasks"),token,definition(title,assignee,version,mandatory),201);
    }
    private Map<String,Object> command(long version) {return new LinkedHashMap<>(Map.of("version",version,"confirmed",true,"reason","Synthetic independent decision"));}
    private JsonNode task(String token,String id,boolean own)throws Exception {
        return call(get("/api/lifecycle-tasks/"+(own?"me/":"")+id),token,null,200).path("task");
    }
    private JsonNode action(String token,String id,String action,boolean own,int expected)throws Exception {
        var input=command(task(token,id,own).path("version").asLong());
        if(action.equals("complete") || action.equals("progress"))input.put("result","Completed synthetic handover; no external file proof");
        return call(post("/api/lifecycle-tasks/"+id+"/"+action),token,input,expected);
    }
    @Test void migrationRegistersSevenPermissionsWithoutDefaultGrants() {
        assertThat(jdbc.queryForObject("select count(*) from permissions where module='lifecycle_task' and active",Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("select count(*) from management_level_permissions m join permissions p on p.id=m.permission_id where p.module='lifecycle_task'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from role_permissions m join permissions p on p.id=m.permission_id where p.module='lifecycle_task' and m.role_id not in (820,821,822)",Integer.class)).isZero();
    }
    @Test void manualChecklistCompletesThroughIndependentVerifiedTasksAndHasImmutableHistory()throws Exception {
        var manager=member(106);var worker=member(107);var verifier=member(109);
        var before=employment();var c=createCase(manager,102);String caseId=c.path("id").asText();
        var t=createTask(manager,caseId,"Verify laptop receipt",107,true);String id=t.path("id").asText();
        action(worker,id,"start",true,200);action(worker,id,"progress",true,200);action(worker,id,"complete",true,200);
        action(manager,id,"verify",false,403);action(worker,id,"verify",true,403);
        action(verifier,id,"verify",false,200);
        var current=readCase(manager,caseId);assertThat(current.path("actions").toString()).contains("complete-case");
        call(post("/api/lifecycle-cases/"+caseId+"/complete"),manager,command(current.path("version").asLong()),200);
        assertThat(readCase(manager,caseId).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(call(get("/api/lifecycle-tasks/"+id+"/history"),manager,null,200)).hasSize(5);
        assertThat(employment()).isEqualTo(before);
        assertThatThrownBy(()->jdbc.update("update lifecycle_task_events set reason='rewrite' where task_id=?",Long.parseLong(id)))
                .hasStackTraceContaining("immutable");
        call(post("/api/lifecycle-tasks/"+id+"/cancel"),manager,command(task(manager,id,false).path("version").asLong()),409);
    }
    @Test void selfProjectionNeverExposesParentEmployeeOtherTasksOrDecisionActors()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,103).path("id").asText();
        String id=createTask(manager,c,"SELF limited view",107,false).path("id").asText();
        String other=createTask(manager,c,"Other performer private",108,false).path("id").asText();
        var own=task(worker,id,true);
        assertThat(own.path("employeeId").isNull()).isTrue();assertThat(own.path("employeeName").isNull()).isTrue();
        assertThat(own.path("assigneeId").isNull()).isTrue();
        assertThat(own.path("caseId").isNull()).isTrue();assertThat(own.path("caseVersion").isNull()).isTrue();
        call(get("/api/lifecycle-tasks/me/"+other),worker,null,404);
        call(get("/api/lifecycle-cases/"+c),worker,null,404);
        call(get("/api/lifecycle-tasks/"+id),worker,null,404);
        var history=call(get("/api/lifecycle-tasks/me/"+id+"/history"),worker,null,200);
        assertThat(history.get(0).path("actorId").isNull()).isTrue();assertThat(history.get(0).path("reason").isNull()).isTrue();
        assertThat(history.get(0).path("caseVersion").isNull()).isTrue();
    }
    @Test void antiSelfProtectedTargetsAndUnknownPermissionFailClosed()throws Exception {
        var manager=member(106);
        call(post("/api/lifecycle-cases"),manager,Map.of("employeeId",106,"kind","ONBOARDING","reason","Self forbidden"),403);
        call(post("/api/lifecycle-cases"),manager,Map.of("employeeId",104,"kind","ONBOARDING","reason","Protected forbidden"),403);
        call(post("/api/lifecycle-cases"),member(102),Map.of("employeeId",108,"kind","ONBOARDING","reason","No manage"),403);
        call(get("/api/lifecycle-tasks/me"),owner(),null,403);
    }
    @Test void staleVersionUnknownFieldsAndIllegalCommandPayloadCannotWrite()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,108).path("id").asText();
        String id=createTask(manager,c,"Strict payload",107,false).path("id").asText();
        call(post("/api/lifecycle-cases/"+c+"/tasks"),manager,definition("Stale case",107,0,false),409);
        var bad=command(0);bad.put("force",true);
        call(post("/api/lifecycle-tasks/"+id+"/start"),worker,bad,400);
        var input=command(0);input.put("assigneeId",108);
        call(post("/api/lifecycle-tasks/"+id+"/start"),worker,input,400);
        action(worker,id,"start",true,200);
        call(post("/api/lifecycle-tasks/"+id+"/start"),worker,command(0),409);
        call(post("/api/lifecycle-tasks/"+id+"/complete"),worker,command(1),400);
        assertThat(task(worker,id,true).path("status").asText()).isEqualTo("IN_PROGRESS");
    }
    @Test void reassignmentImmediatelyRemovesFormerAssigneeAccess()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,110).path("id").asText();
        String id=createTask(manager,c,"Controlled reassignment",107,false).path("id").asText();
        var input=command(0);input.put("assigneeId",108);
        call(post("/api/lifecycle-tasks/"+id+"/assign"),manager,input,200);
        call(get("/api/lifecycle-tasks/me/"+id),worker,null,404);
        call(post("/api/lifecycle-tasks/"+id+"/start"),worker,command(1),403);
        assertThat(task(member(108),id,true).path("actions").toString()).contains("start");
    }
    @Test void mandatoryCancelledIsNotSatisfiedAndWaiverRequiresIndependentActor()throws Exception {
        var manager=member(106);var reviewer=member(109);String c=createCase(manager,111).path("id").asText();
        String id=createTask(manager,c,"Mandatory decision",107,true).path("id").asText();
        action(manager,id,"waive",false,403);
        action(reviewer,id,"waive",false,200);
        String optional=createTask(manager,c,"Optional cancellation",108,false).path("id").asText();
        action(manager,optional,"cancel",false,200);
        assertThat(readCase(manager,c).path("actions").toString()).contains("complete-case");
        String other=createCase(manager,112).path("id").asText();
        String mandatory=createTask(manager,other,"Cancelled mandatory",107,true).path("id").asText();
        action(manager,mandatory,"cancel",false,200);
        var state=readCase(manager,other);
        call(post("/api/lifecycle-cases/"+other+"/complete"),manager,command(state.path("version").asLong()),409);
    }
    @Test void mandatoryDowngradeIsRejectedAtTodoAndInProgressIncludingOwner()throws Exception {
        var manager=member(106);var owner=owner();
        for(int step=0;step<2;step++) {
            String c=createCase(manager,124+step).path("id").asText();
            String id=createTask(manager,c,"Mandatory cannot be removed",107,true).path("id").asText();
            if(step==1) action(member(107),id,"start",true,200);
            // Owner can edit this task, but has no exception to the mandatory invariant.
            call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),owner,
                    definition("Owner may edit other fields",107,task(manager,id,false).path("version").asLong(),true),200);
            for(String actor:List.of(manager,owner)) {
                var before=digest();var current=task(manager,id,false);
                var response=call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),actor,
                        definition("Attempted downgrade",107,current.path("version").asLong(),false),400);
                assertThat(response.path("message").asText()).contains("Không thể chuyển nhiệm vụ bắt buộc");
                assertThat(digest()).isEqualTo(before);
                assertThat(task(manager,id,false).path("mandatory").asBoolean()).isTrue();
            }
        }
    }
    @Test void postgresRejectsMandatoryDowngradeAtTodoAndInProgressWithoutAnyActorException()throws Exception {
        var manager=member(106);var tx=new TransactionTemplate(transactions);
        long ownerId=userAccounts.findByUsernameIgnoreCase(OWNER).orElseThrow().getId();
        for(int step=0;step<2;step++) {
            String c=createCase(manager,126+step).path("id").asText();
            String id=createTask(manager,c,"Native mandatory invariant",107,true).path("id").asText();
            if(step==1) action(member(107),id,"start",true,200);
            for(long actor:List.of(106L,ownerId)) {
                var before=digest();
                assertThatThrownBy(()->tx.executeWithoutResult(s->jdbc.update("""
                        update lifecycle_tasks set mandatory=false,version=version+1,updated_by_id=?,updated_at=clock_timestamp() where id=?
                        """,actor,Long.parseLong(id))))
                        .hasStackTraceContaining("Mandatory lifecycle task cannot become optional");
                assertThat(digest()).isEqualTo(before);
            }
        }
    }
    @Test void optionalCanBecomeMandatoryAtTodoAndInProgressAndCancellationCannotSatisfyIt()throws Exception {
        var manager=member(106);
        for(int step=0;step<2;step++) {
            String c=createCase(manager,128+step).path("id").asText();
            String id=createTask(manager,c,"Optional promoted to mandatory",107,false).path("id").asText();
            if(step==1) action(member(107),id,"start",true,200);
            call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),manager,
                    definition("Promoted mandatory",107,task(manager,id,false).path("version").asLong(),true),200);
            assertThat(task(manager,id,false).path("mandatory").asBoolean()).isTrue();
            var before=digest();
            call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),manager,
                    definition("Cannot undo promotion",107,task(manager,id,false).path("version").asLong(),false),400);
            assertThat(digest()).isEqualTo(before);
            action(manager,id,"cancel",false,200);
            assertThat(readCase(manager,c).path("actions").toString()).doesNotContain("complete-case");
            call(post("/api/lifecycle-cases/"+c+"/complete"),manager,command(readCase(manager,c).path("version").asLong()),409);
        }
    }
    @Test void promotedMandatoryCanOnlyBeWaivedByIndependentActorBeforeChecklistCompletes()throws Exception {
        var manager=member(106);String c=createCase(manager,130).path("id").asText();
        String id=createTask(manager,c,"Independent mandatory waiver",107,false).path("id").asText();
        call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),manager,definition("Promoted obligation",107,0,true),200);
        action(manager,id,"waive",false,403);
        action(member(107),id,"waive",true,403);
        action(member(109),id,"waive",false,200);
        assertThat(task(manager,id,false).path("mandatory").asBoolean()).isTrue();
        call(post("/api/lifecycle-cases/"+c+"/complete"),manager,command(readCase(manager,c).path("version").asLong()),200);
        assertThat(readCase(manager,c).path("status").asText()).isEqualTo("COMPLETED");
    }
    @Test void emptyChecklistCannotCompleteAndDeadlineHasNoInventedSla()throws Exception {
        var manager=member(106);String c=createCase(manager,113).path("id").asText();
        call(post("/api/lifecycle-cases/"+c+"/complete"),manager,command(0),409);
        String id=createTask(manager,c,"No deadline",107,false).path("id").asText();
        assertThat(task(manager,id,false).path("dueDate").isNull()).isTrue();
        assertThat(task(manager,id,false).path("overdue").asBoolean()).isFalse();
        var input=definition("Explicit past deadline",107,0,false);input.put("dueDate",LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1).toString());
        call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),manager,input,200);
        assertThat(task(manager,id,false).path("overdue").asBoolean()).isTrue();
        action(member(107),id,"start",true,200);action(member(107),id,"complete",true,200);
    }
    @Test void auditFailureRollsBackTaskCaseAndEventAtRealCommit()throws Exception {
        var manager=member(106);String c=createCase(manager,114).path("id").asText();
        String taskId=createTask(manager,c,"Rollback existing task",107,false).path("id").asText();
        var before=digest();
        jdbc.execute("create function life07_test_fail() returns trigger language plpgsql as $$ begin if NEW.entity_type='LifecycleTask' then raise exception 'life07 synthetic audit failure'; end if; return NEW; end $$");
        jdbc.execute("create trigger life07_fail before insert on audit_logs for each row execute function life07_test_fail()");
        try {
            var response=mvc.perform(post("/api/lifecycle-cases/"+c+"/tasks").header("Authorization","Bearer "+manager)
                    .contentType("application/json").content(mapper.writeValueAsBytes(definition("Rollback task",107,1,false))))
                    .andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(response.getContentAsString()).path("message").asText()).contains("nhật ký");
            assertThat(digest()).isEqualTo(before);
            response=mvc.perform(post("/api/lifecycle-tasks/"+taskId+"/start").header("Authorization","Bearer "+member(107))
                    .contentType("application/json").content(mapper.writeValueAsBytes(command(0)))).andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(response.getContentAsString()).path("message").asText()).contains("nhật ký");
        } finally {jdbc.execute("drop trigger life07_fail on audit_logs");jdbc.execute("drop function life07_test_fail()");}
        assertThat(digest()).isEqualTo(before);
    }
    @Test void concurrentSameVersionOnlyOneProgressCommandCommits()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,116).path("id").asText();
        String id=createTask(manager,c,"Concurrent start",107,false).path("id").asText();
        var executor=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try {
            Callable<Integer> command=()-> {ready.countDown();assertThat(go.await(10,TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/lifecycle-tasks/"+id+"/start").header("Authorization","Bearer "+worker)
                        .contentType("application/json").content(mapper.writeValueAsBytes(command(0))))
                        .andReturn().getResponse().getStatus();};
            var first=executor.submit(command);var second=executor.submit(command);
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();go.countDown();
            assertThat(List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
            assertThat(jdbc.queryForObject("select count(*) from lifecycle_task_events where task_id=?",Integer.class,Long.parseLong(id))).isEqualTo(2);
        } finally {go.countDown();executor.shutdownNow();}
    }
    @Test void countsSearchAndPaginationAreFilteredBeforeSelfProjection()throws Exception {
        var manager=member(106);String c=createCase(manager,117).path("id").asText();
        createTask(manager,c,"LIFE07-VISIBLE A",107,false);createTask(manager,c,"LIFE07-VISIBLE B",107,false);
        createTask(manager,c,"LIFE07-VISIBLE PRIVATE",108,false);
        var result=call(get("/api/lifecycle-tasks/me").param("search","LIFE07-VISIBLE").param("size","1").param("page","1"),member(107),null,200);
        assertThat(result.path("total").asLong()).isEqualTo(2);assertThat(result.path("items")).hasSize(1);
        assertThat(result.toString()).doesNotContain("PRIVATE");
        call(get("/api/lifecycle-tasks/me").param("size","0"),member(107),null,400);
    }
    @Test void databaseRejectsMissingEventAtCommitAndNeverAllowsTerminalMutation()throws Exception {
        var manager=member(106);String c=createCase(manager,118).path("id").asText();
        String id=createTask(manager,c,"Native guards",107,false).path("id").asText();
        var tx=new TransactionTemplate(transactions);var before=digest();
        assertThatThrownBy(()->tx.executeWithoutResult(s->jdbc.update("update lifecycle_tasks set version=version+1,title='Unaudited change' where id=?",Long.parseLong(id))))
                .hasStackTraceContaining("Missing or mismatched lifecycle task event");
        assertThat(digest()).isEqualTo(before);
        action(member(109),id,"waive",false,200);
        assertThatThrownBy(()->jdbc.update("update lifecycle_tasks set title='Rewrite',version=version+1 where id=?",Long.parseLong(id)))
                .hasStackTraceContaining("Immutable lifecycle task");
        assertThatThrownBy(()->jdbc.update("delete from lifecycle_tasks where id=?",Long.parseLong(id)))
                .hasStackTraceContaining("cannot be removed");
        assertThatThrownBy(()->jdbc.execute("truncate lifecycle_task_events")).hasStackTraceContaining("immutable");
    }
    @Test void optionalCancellationStillCannotFinishOtherOpenTasks()throws Exception {
        var manager=member(106);String c=createCase(manager,119).path("id").asText();
        String id=createTask(manager,c,"Cancel optional only",107,false).path("id").asText();
        createTask(manager,c,"Still waiting",108,false);
        action(manager,id,"cancel",false,200);
        var current=readCase(manager,c);
        call(post("/api/lifecycle-cases/"+c+"/complete"),manager,command(current.path("version").asLong()),409);
    }
    @Test void doneEvidenceCannotBeEditedOrReassignedAndSubjectCannotVerify()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,120).path("id").asText();
        String id=createTask(manager,c,"Immutable completion evidence",107,true).path("id").asText();
        action(worker,id,"start",true,200);action(worker,id,"complete",true,200);
        call(put("/api/lifecycle-cases/"+c+"/tasks/"+id),manager,definition("Rewrite result",108,2,false),409);
        var input=command(2);input.put("assigneeId",108);
        call(post("/api/lifecycle-tasks/"+id+"/assign"),manager,input,403);
        assertThat(task(worker,id,true).path("result").asText()).contains("Completed synthetic");
    }
    @Test void revokedProgressPermissionCannotBeReplacedByReadRights()throws Exception {
        var manager=member(106);String c=createCase(manager,121).path("id").asText();
        String id=createTask(manager,c,"Revoked performer",107,false).path("id").asText();
        var worker=member(107);
        jdbc.update("delete from role_permissions rp using permissions p where rp.role_id=821 and rp.permission_id=p.id and p.code='lifecycle_task.progress_self'");
        try {
            assertThat(task(worker,id,true).path("actions")).isEmpty();
            call(post("/api/lifecycle-tasks/"+id+"/start"),worker,command(0),403);
        } finally {jdbc.update("insert into role_permissions(role_id,permission_id) select 821,id from permissions where code='lifecycle_task.progress_self'");}
    }
    private JsonNode approvedResignation(long employee)throws Exception {
        String owner=owner(),reviewer=member(109);
        var draft=call(post("/api/resignation-requests"),owner,Map.of("employeeId",employee,
                "proposedLwd",LocalDate.now(java.time.ZoneOffset.UTC).toString(),"reason","Synthetic valid source"),201);
        String id=draft.path("id").asText();
        var submit=command(draft.path("version").asLong());submit.put("confirmHrManagerEnd",false);
        var response=mvc.perform(post("/api/resignation-requests/"+id+"/submit").header("Authorization","Bearer "+owner)
                .contentType("application/json").content(mapper.writeValueAsBytes(submit)))
                .andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        var submitted=mapper.readTree(response.getContentAsString());
        var available=call(get("/api/resignation-requests/"+id+"/actions").param("version",submitted.path("version").asText()),reviewer,null,200);
        var approval=command(submitted.path("version").asLong());approval.put("taskId",available.path("taskId").asLong());
        approval.put("taskVersion",available.path("taskVersion").asLong());
        approval.put("confirmHrManagerEnd",false);
        var approved=call(post("/api/resignation-requests/"+id+"/approve"),reviewer,approval,200);
        assertThat(approved.path("status").asText()).isEqualTo("APPROVED");return approved;
    }
    @Test void offboardingUsesRealApprovedResignationAndDoesNotChangeLwdOrWorkflow()throws Exception {
        var resignation=approvedResignation(122);String resignationId=resignation.path("id").asText();
        var before=employment();var manager=member(106);
        var created=call(post("/api/lifecycle-cases"),manager,Map.of("employeeId",122,"kind","OFFBOARDING",
                "resignationId",resignationId,"reason","Synthetic manual handover"),201);
        String c=created.path("id").asText();String id=createTask(manager,c,"Unfinished mandatory handover",107,true).path("id").asText();
        assertThat(task(manager,id,false).path("resignationId").asText()).isEqualTo(resignationId);
        assertThat(employment()).isEqualTo(before);
        call(post("/api/lifecycle-cases"),manager,Map.of("employeeId",123,"kind","OFFBOARDING",
                "resignationId",resignationId,"reason","Wrong subject"),409);
    }
    @Test void teamScopeCannotBorrowWideProfileGrantForTaskReadOrWrite()throws Exception {
        var manager=member(106);var team=member(101);
        String own=createCase(manager,131).path("id").asText(),other=createCase(manager,132).path("id").asText();
        createTask(manager,own,"LIFE07-SCOPE own",107,false);createTask(manager,other,"LIFE07-SCOPE secret",107,false);
        call(get("/api/lifecycle-cases/"+own),team,null,200);call(get("/api/lifecycle-cases/"+other),team,null,404);
        var page=call(get("/api/lifecycle-tasks").param("search","LIFE07-SCOPE"),team,null,200);
        assertThat(page.path("total").asLong()).isEqualTo(1);assertThat(page.toString()).doesNotContain("secret");
        call(post("/api/lifecycle-cases/"+other+"/tasks"),team,definition("Forbidden",107,1,false),403);
    }
    @Test void openMandatoryChecklistDoesNotBlockActualJoinOrCreateAnAccount()throws Exception {
        var manager=member(106);String c=createCase(manager,135).path("id").asText();
        String task=createTask(manager,c,"Still incomplete at actual join",107,true).path("id").asText();
        var joined=call(post("/api/employees/135/confirm-join"),manager,Map.of("actualJoinDate",LocalDate.now(java.time.ZoneOffset.UTC).toString(),"version",0),200);
        assertThat(joined.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(task(manager,task,false).path("status").asText()).isEqualTo("TODO");
        assertThat(jdbc.queryForObject("select count(*) from user_accounts where employee_id=135",Integer.class)).isZero();
        assertThat(call(get("/api/lifecycle-cases").param("employeeId","135").param("kind","ONBOARDING"),manager,null,200).path("items")).hasSize(1);
    }
    @Test void permissionRevokedWhileWaitingForOwnerLockIsRecheckedBeforeWriting()throws Exception {
        var manager=member(106);var worker=member(107);String c=createCase(manager,133).path("id").asText();
        String id=createTask(manager,c,"Waiting actor permission",107,false).path("id").asText();
        var executor=Executors.newSingleThreadExecutor();
        try(var held=dataSource.getConnection()) {
            held.setAutoCommit(false);int pid;
            try(var s=held.createStatement()) {
                try(var r=s.executeQuery("select pg_backend_pid()")){r.next();pid=r.getInt(1);}
                s.executeQuery("select id from user_accounts where account_type='SYSTEM_OWNER' for update").close();
            }
            var future=executor.submit(()->mvc.perform(post("/api/lifecycle-tasks/"+id+"/start").header("Authorization","Bearer "+worker)
                    .contentType("application/json").content(mapper.writeValueAsBytes(command(0)))).andReturn().getResponse().getStatus());
            boolean blocked=false;
            for(int n=0;n<300;n++) {
                blocked=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from pg_stat_activity where ?=any(pg_blocking_pids(pid)))",Boolean.class,pid));
                if(blocked)break;Thread.sleep(20);
            }
            assertThat(blocked).as("Actual PostgreSQL lock wait, not just a scheduled worker").isTrue();
            try(var s=held.createStatement()) {s.executeUpdate("delete from role_permissions rp using permissions p where rp.role_id=821 and rp.permission_id=p.id and p.code='lifecycle_task.progress_self'");}
            held.commit();assertThat(future.get(20,TimeUnit.SECONDS)).isEqualTo(403);
            assertThat(task(worker,id,true).path("version").asLong()).isZero();
        } finally {
            executor.shutdownNow();
            jdbc.update("insert into role_permissions(role_id,permission_id) select 821,id from permissions where code='lifecycle_task.progress_self' on conflict do nothing");
        }
    }
    @Test void caseCompletionAndNewTaskCreationCannotBothUseTheSameRevision()throws Exception {
        var manager=member(106);String c=createCase(manager,134).path("id").asText();
        String task=createTask(manager,c,"Existing waived work",107,false).path("id").asText();
        action(member(109),task,"waive",false,200);long version=readCase(manager,c).path("version").asLong();
        var executor=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try {
            var close=executor.submit(()->{ready.countDown();assertThat(go.await(10,TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/lifecycle-cases/"+c+"/complete").header("Authorization","Bearer "+manager)
                        .contentType("application/json").content(mapper.writeValueAsBytes(command(version)))).andReturn().getResponse().getStatus();});
            var add=executor.submit(()->{ready.countDown();assertThat(go.await(10,TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/lifecycle-cases/"+c+"/tasks").header("Authorization","Bearer "+manager)
                        .contentType("application/json").content(mapper.writeValueAsBytes(definition("Competing new work",107,version,true)))).andReturn().getResponse().getStatus();});
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();go.countDown();
            int closed=close.get(20,TimeUnit.SECONDS),created=add.get(20,TimeUnit.SECONDS);
            assertThat(closed==200 && created==409 || closed==409 && created==201).isTrue();
            var finalCase=readCase(manager,c);
            assertThat(finalCase.path("version").asLong()).isEqualTo(version+1);
            assertThat(finalCase.path("status").asText()).isEqualTo(closed==200?"COMPLETED":"OPEN");
        } finally {go.countDown();executor.shutdownNow();}
    }
    @Test void commandsCheckWriteAuthorityBeforeDisclosingStateOrVersion()throws Exception {
        var manager=member(106);String c=createCase(manager,136).path("id").asText();
        String id=createTask(manager,c,"No version oracle",107,false).path("id").asText();
        var stranger=member(108);
        call(post("/api/lifecycle-tasks/"+id+"/start"),stranger,command(999),403);
        action(member(109),id,"waive",false,200);
        call(post("/api/lifecycle-cases/"+c+"/complete"),manager,command(readCase(manager,c).path("version").asLong()),200);
        call(post("/api/lifecycle-tasks/"+id+"/start"),stranger,command(999),403);
        call(post("/api/lifecycle-cases/"+c+"/complete"),stranger,command(999),403);
        call(post("/api/lifecycle-cases/"+c+"/tasks"),stranger,definition("Forbidden",107,999,false),403);
    }
    @Test @org.springframework.transaction.annotation.Transactional
    void dualRoleSelfProjectionCannotExposeAggregateCountersOrManagementActions()throws Exception {
        var manager=member(106);String c=createCase(manager,137).path("id").asText();
        String id=createTask(manager,c,"Dual-role assignee",107,false).path("id").asText();
        jdbc.update("insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason) select 107,820,now()-interval '1 day',id,'Synthetic dual-role read' from user_accounts where username='apiowner'");
        var worker=member(107);var own=task(worker,id,true);
        assertThat(own.path("actions")).extracting(JsonNode::asText).containsExactly("start");
        assertThat(own.path("caseId").isNull()).isTrue();assertThat(own.path("caseVersion").isNull()).isTrue();
        assertThat(task(worker,id,false).path("actions")).extracting(JsonNode::asText).contains("edit","assign","cancel");
        var receipt=action(worker,id,"start",true,200);
        assertThat(receipt.path("caseId").isNull()).isTrue();assertThat(receipt.path("caseVersion").isNull()).isTrue();
        assertThat(receipt.path("version").asLong()).isEqualTo(1);
    }
    private List<String> employment() {return List.of("employees","employee_status_periods","user_accounts","workflow_requests","resignation_requests")
            .stream().map(table->jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t",String.class)).toList();}
    private List<String> digest() {return List.of("lifecycle_cases","lifecycle_tasks","lifecycle_task_events","audit_logs")
            .stream().map(table->jdbc.queryForObject("select md5(coalesce(string_agg(to_jsonb(t)::text,'|' order by to_jsonb(t)::text),'')) from "+table+" t",String.class)).toList();}
}
