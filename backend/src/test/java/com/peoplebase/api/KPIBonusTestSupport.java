package com.peoplebase.api;

import com.peoplebase.api.auth.entity.*;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.auth.security.JwtProperties;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.performance.service.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Isolated, explicitly synthetic native source fixtures. No bean from this file belongs in a runtime JAR. */
final class KPIBonusTestSupport {
    final MockMvc mvc;final JdbcTemplate sql;final ObjectMapper json;final UserAccountRepository accounts;final JwtProperties jwt;final TransactionTemplate tx;
    static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    static final Set<Long> KNOWN=ConcurrentHashMap.newKeySet();
    static volatile boolean reviewReady=true,payoutReady=true,badReview=false,badPayout=false,eligible=true,claimed=false,frozen=false;
    record Source(long employee,long cycle,long assignment,long review){}
    KPIBonusTestSupport(MockMvc mvc,JdbcTemplate sql,ObjectMapper json,UserAccountRepository accounts,JwtProperties jwt,PlatformTransactionManager tx){this.mvc=mvc;this.sql=sql;this.json=json;this.accounts=accounts;this.jwt=jwt;this.tx=new TransactionTemplate(tx);}
    String token(long id){UserAccount a=id==0?accounts.findByUsernameIgnoreCase(ApiTestSupport.OWNER).orElseThrow():accounts.findById(id).orElseThrow();return new JwtTokenService(jwt).issue(a).value();}
    org.springframework.mock.web.MockHttpServletResponse response(String method,String path,Object body,long actor)throws Exception {
        var request=switch(method){case "POST"->post(path);case "PUT"->put(path);default->org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path);};
        request.header("Authorization","Bearer "+token(actor));if(body!=null)request.contentType("application/json").content(json.writeValueAsBytes(body));return mvc.perform(request).andReturn().getResponse();
    }
    JsonNode get(String path,long actor)throws Exception {var r=response("GET",path,null,actor);assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    void ok(String method,String path,Object body,long actor)throws Exception {var r=response(method,path,body,actor);assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(204);}
    void grant(long role,String... codes){for(String code:codes)sql.update("insert into role_permissions(role_id,permission_id) select ?,id from permissions where code=? on conflict do nothing",role,code);}
    void reset(){
        KNOWN.clear();reviewReady=payoutReady=eligible=true;badReview=badPayout=claimed=frozen=false;
        grant(101,"kpi.view","kpi.review","kpi.verify","kpi.bonus_view","kpi.bonus_create");
        grant(102,"kpi.view","kpi.review","kpi.approve","kpi.bonus_view","kpi.bonus_approve","kpi.view_protected","kpi.update_protected");
        grant(103,"kpi.view","kpi.review","kpi.view_protected","kpi.update_protected");
        sql.update("insert into account_roles(account_id,role_id,valid_from,valid_to,granted_by_id,reason) select 104,103,now()-interval '1 day',now()+interval '1 day',101,'Known review fixture' where not exists(select 1 from account_roles where account_id=104 and role_id=103)");
        sql.update("update employee_assignments set management_level='TEAM_MANAGER' where employee_id=103 and management_level<>'TEAM_MANAGER'");
        sql.update("insert into manager_assignments(manager_id,team_id,management_level,effective_from) select 103,102,'TEAM_MANAGER',current_date-10 where not exists(select 1 from manager_assignments where manager_id=103 and team_id=102)");
    }
    Source source(long employee,String score){return source(employee,score,true);}
    Source source(long employee,String score,boolean locked){return sourceStage(employee,score,locked?"LOCKED":"APPROVED");}
    Source sourceAt(long employee,String stage){if(!Set.of("UNDER_MANAGER_REVIEW","PENDING_APPROVAL").contains(stage))throw new IllegalArgumentException("Explicit isolated inbox stage required");return sourceStage(employee,"115",stage);}
    private Source sourceStage(long employee,String score,String stage){boolean locked=stage.equals("LOCKED");return tx.execute(status->{try{
        LocalDate today=LocalDate.now(ZONE);long c;
        var cycles=sql.queryForList("select id from performance_cycles where start_date=?",Long.class,today.withDayOfMonth(1));
        c=cycles.isEmpty()?sql.queryForObject("insert into performance_cycles(code,start_date,status,scoring_policy_id,rating_policy_id,created_by_id,assignment_deadline,progress_cutoff,review_deadline) values(?,?,'OPEN',1,1,101,now()+interval '2 years',now()+interval '3 years',now()+interval '4 years') returning id",Long.class,UUID.randomUUID().toString(),today.withDayOfMonth(1)):cycles.getFirst();
        // Assignment is prepared with the accepted API; the remaining signed scorecard is synthetic native history.
        sql.update("update performance_cycles set status='OPEN',assignment_deadline=now()+interval '2 years',progress_cutoff=now()+interval '3 years',review_deadline=now()+interval '4 years' where id=?",c);
        long d=sql.queryForObject("insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,system_source,created_by_id) values(?,1,'Known bonus KPI','COUNT','HIGHER_IS_BETTER','LATEST_VALUE','NONE',101) returning id",Long.class,"BON_"+UUID.randomUUID());
        ok("POST","/api/kpi-assignments",Map.of("employeeId",employee,"cycleId",c,"definitionId",d,"targetValue","100","weightPct","100","effectiveDate",today.toString(),"reason","Isolated bonus fixture"),0);
        long assignment=sql.queryForObject("select id from employee_kpi_assignments where employee_id=? and cycle_id=?",Long.class,employee,c);
        ok("POST","/api/kpi-assignments/"+assignment+"/transitions",Map.of("status","ACTIVE","version",get("/api/kpi-assignments/"+assignment,0).get("version").asText(),"reason","Known source activation"),0);
        sql.update("update performance_cycles set status='EVALUATING',assignment_deadline=now()-interval '2 minutes',progress_cutoff=now()-interval '1 minute',review_deadline=now()+interval '1 day' where id=?",c);
        long reviewer=sql.queryForObject("select reviewer_id from kpi_assignment_revisions where assignment_id=? and revision_no=1",Long.class,assignment),approver=reviewer==103?106:103;
        long asset=sql.queryForObject("insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(?,repeat('a',64),'application/pdf',16,'INTERNAL',?,clock_timestamp()) returning id",Long.class,"test-only/bonus/"+UUID.randomUUID(),reviewer);
        long evidence=sql.queryForObject("insert into kpi_evidence(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,source_kind,asset_id,actor_id,note) values(?,1,?,?,'COUNT','HIGHER_IS_BETTER','DOCUMENT',?,?,'Isolated canonical fixture, not production verification') returning id",Long.class,assignment,employee,c,asset,reviewer);
        long assessment=sql.queryForObject("insert into kpi_assessments(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,scoring_method,verified_actual,verified_evidence_id,computed_score,reviewer_id) values(?,1,?,?,'COUNT','HIGHER_IS_BETTER',?,?,?,?) returning id",Long.class,assignment,employee,c,new BigDecimal(score),evidence,new BigDecimal(score),reviewer);
        long header=sql.queryForObject("insert into performance_reviews(employee_id,cycle_id,created_by_id) values(?,?,?) returning id",Long.class,employee,c,reviewer);
        long v=sql.queryForObject("insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,rating_policy_id,cycle_start,cycle_end,original_reviewer_id,reviewer_id,created_by_id) select ?,1,?,id,scoring_policy_id,rating_policy_id,start_date,end_date,?,?,? from performance_cycles where id=? returning id",Long.class,header,employee,reviewer,reviewer,reviewer,c);
        if(locked)sql.update("update performance_reviews set current_version_no=1 where id=?",header);
        sql.update("update performance_review_versions v set status='UNDER_MANAGER_REVIEW',reviewer_comment='Known verified native fixture',final_kpi_score=?,rating=b.rating,rating_span=b.score_span from kpi_rating_bands b where v.id=? and b.policy_id=v.rating_policy_id and b.score_span @> ?::numeric",new BigDecimal(score),v,new BigDecimal(score));
        sql.update("insert into performance_review_results(review_version_id,assignment_id,assignment_revision_no,assessment_id,employee_id,cycle_id) values(?,?,1,?,?,?)",v,assignment,assessment,employee,c);
        sql.update("insert into performance_review_evidence(review_version_id,assignment_id,assignment_revision_no,employee_id,evidence_id) values(?,?,1,?,?)",v,assignment,employee,evidence);
        sql.update("insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at) select 'PerformanceReview',?,'CREATE',?,'member'||?::text,jsonb_build_object('sourceAssignments',jsonb_build_array(to_jsonb(r))),'Known immutable scope fixture',clock_timestamp() at time zone 'UTC' from kpi_assignment_revisions r where r.assignment_id=? and r.revision_no=1",v,reviewer,reviewer,assignment);
        if(stage.equals("UNDER_MANAGER_REVIEW"))return new Source(employee,c,assignment,v);
        long submit=nativeReviewDecision(v,employee,reviewer,reviewer,"SUBMIT","kpi.review",reviewer==104?103:reviewer==103?102:101);
        sql.update("update performance_review_versions set status='PENDING_APPROVAL',submit_decision_id=? where id=?",submit,v);
        if(stage.equals("PENDING_APPROVAL"))return new Source(employee,c,assignment,v);
        long approve=nativeReviewDecision(v,employee,reviewer,approver,"APPROVE","kpi.approve",102);
        sql.update("update performance_review_versions set status='APPROVED',approval_decision_id=? where id=?",approve,v);
        if(locked){sql.update("update performance_review_versions set status='LOCKED',locked_by_id=?,locked_at=clock_timestamp() where id=?",approver,v);KNOWN.add(v);}return new Source(employee,c,assignment,v);
    }catch(Exception e){throw new RuntimeException(e);}});}
    long nativeReviewDecision(long v,long employee,long reviewer,long actor,String action,String permission,long role){
        return sql.queryForObject("insert into performance_review_decisions(review_version_id,employee_id,reviewer_id,action,actor_id,permission_id,protected_permission_id,authority_source,authority_scope,role_grant_id,role_id,authorization_snapshot,decided_at,idempotency_key) select ?,?,?,?,?,p.id,(select id from permissions where code='kpi.update_protected'),'ROLE','ORGANIZATION',g.id,g.role_id,'{\"isolatedNativeFixture\":true}'::jsonb,clock_timestamp(),? from permissions p join account_roles g on g.account_id=? and g.role_id=? where p.code=? returning id",Long.class,v,employee,reviewer,action,actor,UUID.randomUUID().toString(),actor,role,permission);
    }
    void payroll(){payroll(false);}
    void payroll(boolean payrollDecision){
        if(sql.queryForObject("select count(*) from payroll_policies",Integer.class)>0)return;
        sql.update("insert into document_assets(id,storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at) values(801,'TEST-ONLY-BONUS-PAYOUT',repeat('b',64),'application/pdf',1,?,101,clock_timestamp())",payrollDecision?"PAYROLL_DECISION":"INTERNAL");
        sql.update("insert into work_credit_policies(id,version_no,effective_period,decision_asset_id,approved_by_id,approved_at) values(801,1,daterange(current_date-90,null,'[)'),801,101,clock_timestamp())");
        sql.update("insert into overtime_basis_policies(id,version_no,effective_period,basis_component_codes,decision_asset_id,approved_by_id,approved_at) values(801,1,daterange(current_date-90,null,'[)'),array['BASE_SALARY']::varchar(30)[],801,101,clock_timestamp())");
        sql.update("insert into payroll_policies(id,plan_code,version_no,effective_period,work_credit_policy_id,overtime_basis_policy_id,decision_asset_id,approved_by_id,approved_at) values(801,'BONUS_TEST',1,daterange(current_date-90,null,'[)'),801,801,801,101,clock_timestamp())");
        for(int i=0;i<2;i++){var start=LocalDate.now(ZONE).withDayOfMonth(1).plusMonths(i);sql.update("insert into payroll_periods(code,plan_code,start_date,end_date,payout_target_date,policy_id) values(?,'BONUS_TEST',?,?,?,801)","BONUS-P"+i,start,YearMonth.from(start).atEndOfMonth(),YearMonth.from(start).atEndOfMonth().plusDays(5));}
    }
    Map<String,Object> policyBody(String code,String base,boolean cancel){
        var tiers=sql.queryForList("select rating,score_span::text as \"scoreSpan\",coefficient from kpi_rating_bands where policy_id=1 order by rating");
        var out=new LinkedHashMap<String,Object>();out.put("code",code);out.put("ratingPolicyId",1);out.put("baseBonusAmount",base);out.put("currency","VND");out.put("allowDraftCancellation",cancel);out.put("effectiveFrom",LocalDate.now(ZONE).withDayOfMonth(1).toString());out.put("tiers",tiers);out.put("reason","Isolated policy sign-off");out.put("idempotencyKey",UUID.randomUUID().toString());return out;
    }
    long policy(String base,boolean cancel)throws Exception {
        var existing=sql.queryForList("select id from kpi_bonus_policies where effective_period @> ?::date",Long.class,YearMonth.from(LocalDate.now(ZONE)).atEndOfMonth());if(!existing.isEmpty())return existing.getFirst();
        var body=policyBody("BONUS",base,cancel);ok("POST","/api/kpi-bonus/policy-drafts",body,0);long id=sql.queryForObject("select max(id) from kpi_bonus_policy_drafts",Long.class);ok("POST","/api/kpi-bonus/policy-drafts/"+id+"/actions",policyAction(id),0);return sql.queryForObject("select published_policy_id from kpi_bonus_policy_drafts where id=?",Long.class,id);
    }
    Map<String,Object> policyAction(long id)throws Exception {return Map.of("version",get("/api/kpi-bonus/policy-drafts/"+id,0).get("version").asText(),"action","ACTIVATE","reason","Explicit synthetic Base approval","idempotencyKey",UUID.randomUUID().toString());}
    JsonNode preview(Source source,String period,long actor)throws Exception {var r=response("POST","/api/kpi-bonus/previews",Map.of("reviewVersionId",source.review(),"payoutPeriodCode",period),actor);assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);return json.readTree(r.getContentAsByteArray());}
    Map<String,Object> draft(Source source,String period,String amount,String adjustment,long actor)throws Exception {
        var q=preview(source,period,actor);assertThat(q.get("ready").asBoolean()).isTrue();var body=new LinkedHashMap<String,Object>();body.put("sourceVersion",q.get("sourceVersion").asText());body.put("reviewVersionId",source.review());body.put("bonusPolicyId",q.get("bonusPolicyId").asLong());body.put("tierId",q.get("tierId").asLong());body.put("proposedAmount",amount);body.put("adjustmentReason",adjustment);body.put("payoutPeriodCode",period);body.put("reason","C&B synthetic proposal");body.put("idempotencyKey",UUID.randomUUID().toString());return body;
    }
    long create(Source source,String amount,String adjustment,long actor)throws Exception {ok("POST","/api/kpi-bonus/proposals",draft(source,"BONUS-P0",amount,adjustment,actor),actor);return sql.queryForObject("select max(id) from kpi_bonus_proposals where employee_id=? and cycle_id=?",Long.class,source.employee(),source.cycle());}
    Map<String,Object> action(long id,String action)throws Exception {return Map.of("version",get("/api/kpi-bonus/proposals/"+id,0).get("version").asText(),"action",action,"reason","Known decision reason","idempotencyKey",UUID.randomUUID().toString());}
    void act(long id,String action,long actor)throws Exception {ok("POST","/api/kpi-bonus/proposals/"+id+"/actions",action(id,action),actor);}
    @TestConfiguration(proxyBeanMethods=false)
    static class Proofs {
        @Bean @org.springframework.context.annotation.Primary KPIBonusReviewGateway reviewProof(JdbcTemplate sql){return c->{
            if(!reviewReady)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Isolated review proof unavailable");
            var row=sql.queryForMap("select v.employee_id,v.cycle_id,v.final_kpi_score,v.rating,h.current_version_no,v.version_no from performance_review_versions v join performance_reviews h on h.id=v.review_id where v.id=? and v.locked",c.reviewVersionId());
            if(!KNOWN.contains(c.reviewVersionId()) || ((Number)row.get("employee_id")).longValue()!=c.employeeId() || ((Number)row.get("cycle_id")).longValue()!=c.cycleId() || ((BigDecimal)row.get("final_kpi_score")).compareTo(c.finalScore())!=0 || !row.get("rating").equals(c.rating()) || !row.get("version_no").equals(row.get("current_version_no")))throw new ConflictException("Unknown isolated native review");
            return new KPIBonusReviewGateway.Proof(c.reviewVersionId(),badReview?"b".repeat(64):c.sourceDigest(),"isolated-review:v1","a".repeat(64));
        };}
        @Bean @org.springframework.context.annotation.Primary KPIBonusPayoutGateway payoutProof(JdbcTemplate sql){return new KPIBonusPayoutGateway(){
            Period period(Map<String,Object> p){return new Period(((Number)p.get("id")).longValue(),(String)p.get("code"),((java.sql.Date)p.get("start_date")).toLocalDate(),((java.sql.Date)p.get("end_date")).toLocalDate(),((java.sql.Date)p.get("payout_target_date")).toLocalDate(),(String)p.get("status"));}
            public List<Period> periods(long employee,long cycle,long review){return sql.queryForList("select * from payroll_periods order by id").stream().map(this::period).toList();}
            public Proof lockAndVerify(Context context){
                if(!payoutReady)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Isolated payout proof unavailable");
                var row=sql.queryForMap("select * from payroll_periods where code=? for share",context.periodCode());var p=period(row);var join=sql.queryForObject("select actual_join_date from employees where id=?",java.sql.Date.class,context.employeeId()).toLocalDate();
                var start=join.isAfter(p.start())?join:p.start();var days=start.datesUntil(p.end().plusDays(1)).toList();
                return new Proof(badPayout?new Context(context.employeeId()+1,context.cycleId(),context.reviewVersionId(),context.periodCode()):context,p,row.get("first_input_locked_at")==null?null:((java.sql.Timestamp)row.get("first_input_locked_at")).toInstant(),(Boolean)row.get("input_lock_history_unknown"),eligible,claimed,frozen,days,"isolated-payout:v1","c".repeat(64));
            }
        };}
    }
}
