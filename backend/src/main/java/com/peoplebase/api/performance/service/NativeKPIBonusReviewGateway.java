package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/** Verifies native immutable decisions, lock audit and exact assessments in the publisher transaction. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class NativeKPIBonusReviewGateway implements KPIBonusReviewGateway {
    private final KPIBonusSupport b;
    private final KPIBonusReviewSources sources;
    private final KPIReviewService reviews;

    public Proof verify(Context context) {
        if(context==null)throw stale();
        var s=b.s;
        var headers=s.rows("select * from performance_reviews where id=? for update",context.reviewId());
        var versions=s.rows("select * from performance_review_versions where id=? for update",context.reviewVersionId());
        if(headers.size()!=1 || versions.size()!=1)throw stale();
        var h=headers.getFirst();var v=versions.getFirst();
        if(!Objects.equals(h.get("employee_id"),context.employeeId()) || !Objects.equals(h.get("cycle_id"),context.cycleId())
                || !Objects.equals(v.get("review_id"),context.reviewId()) || !Objects.equals(h.get("current_version_no"),v.get("version_no"))
                || !"LOCKED".equals(v.get("status")) || !Boolean.TRUE.equals(v.get("locked")) || !"SCORED".equals(v.get("outcome"))
                || v.get("locked_at")==null || sources.dates(v).isEmpty() || !context.equals(sources.context(v)))throw stale();
        var decisions=s.rows("select * from performance_review_decisions where review_version_id=? order by id for share",context.reviewVersionId());
        var approved=decisions.stream().filter(d->Objects.equals(d.get("id"),v.get("approval_decision_id")) && "APPROVE".equals(d.get("action"))).toList();
        var submitted=decisions.stream().filter(d->Objects.equals(d.get("id"),v.get("submit_decision_id")) && "SUBMIT".equals(d.get("action"))).toList();
        if(approved.size()!=1 || submitted.size()!=1)throw stale();
        var approval=approved.getFirst();var submit=submitted.getFirst();
        if(!decisionSnapshot(approval,context,"APPROVE") || !decisionSnapshot(submit,context,"SUBMIT"))throw stale();
        if(!Objects.equals(approval.get("employee_id"),context.employeeId()) || !Objects.equals(submit.get("employee_id"),context.employeeId())
                || Objects.equals(approval.get("actor_employee_id"),context.employeeId()) || Objects.equals(approval.get("actor_id"),submit.get("actor_id"))
                || Objects.equals(approval.get("actor_id"),v.get("reviewer_id")) || !Objects.equals(submit.get("actor_id"),v.get("reviewer_id"))
                || Instant.parse((String)submit.get("decided_at")).isAfter(Instant.parse((String)approval.get("decided_at")))
                || Instant.parse((String)approval.get("decided_at")).isAfter(Instant.parse((String)v.get("locked_at"))))throw stale();
        var audits=s.rows("select id,actor_id,before_data::text as before_json,after_data::text as after_json,reason from audit_logs where entity_type='PerformanceReview' and entity_id=? and action='LOCK' order by id for share",context.reviewVersionId());
        if(audits.size()!=1)throw stale();
        var audit=audits.getFirst();var before=b.exact((String)audit.get("before_json"));var after=b.exact((String)audit.get("after_json"));
        if(!Objects.equals(audit.get("actor_id"),v.get("locked_by_id")) || !"APPROVED".equals(before.path("status").asText())
                || !"LOCK".equals(after.path("request").path("action").asText()) || !grant(after.get("grant")) || !grant(after.get("additionalGrant"))
                || after.path("review").path("id").asLong()!=context.reviewVersionId() || !"LOCKED".equals(after.path("review").path("status").asText())
                || after.path("review").path("employee_id").asLong()!=context.employeeId() || after.path("review").path("cycle_id").asLong()!=context.cycleId())throw stale();
        // This is a fresh native verification, never FK/status or the producer's digest alone.
        reviews.requireVerifiedLocked(context.reviewVersionId());
        var resultRows=s.rows("select * from performance_review_results where review_version_id=? order by assignment_id",context.reviewVersionId());
        if(!b.same(after.get("sources"),b.exact(s.json.writeValueAsString(resultRows))))throw stale();
        var provenance=new LinkedHashMap<String,Object>();provenance.put("format","INT05_NATIVE_LOCKED_REVIEW_V1");provenance.put("context",context);
        provenance.put("decisions",decisions);provenance.put("lockAudit",audit);provenance.put("results",resultRows);
        return new Proof(context.reviewVersionId(),context.sourceDigest(),"native-review:1:"+context.reviewVersionId()+":"+s.number(audit,"id"),b.hash(provenance));
    }
    private boolean decisionSnapshot(Map<String,Object> decision,Context context,String action){
        if(decision.get("authorization_snapshot")==null)return false;
        var snapshot=b.exact(decision.get("authorization_snapshot").toString());var proof=snapshot.path("grant");
        return snapshot.path("reviewVersionId").asLong()==context.reviewVersionId() && action.equals(snapshot.path("request").path("action").asText())
                && snapshot.path("assignmentRevisions").isArray() && !snapshot.path("assignmentRevisions").isEmpty()
                && snapshot.path("dates").isArray() && !snapshot.path("dates").isEmpty() && grant(proof)
                && proof.path("source").asText().equals(decision.get("authority_source")) && proof.path("scope").asText().equals(decision.get("authority_scope"))
                && switch(proof.path("source").asText()){
                    case "ROLE" -> sameId(decision.get("role_grant_id"),proof.path("grantId").asLong()) && sameId(decision.get("role_id"),proof.path("roleId").asLong());
                    case "MANAGEMENT_LEVEL" -> sameId(decision.get("level_assignment_id"),proof.path("assignmentId").asLong()) && proof.path("level").asText().equals(decision.get("management_level"));
                    default -> false;
                };
    }
    private boolean sameId(Object nativeId,long snapshotId){return nativeId instanceof Number n && snapshotId>0 && n.longValue()==snapshotId;}
    private boolean grant(tools.jackson.databind.JsonNode proof){
        if(proof==null || !proof.isObject() || !Set.of("TEAM","DEPARTMENT","ORGANIZATION").contains(proof.path("scope").asText()))return false;
        return switch(proof.path("source").asText()){
            case "ROLE" -> proof.path("grantId").asLong()>0 && proof.path("roleId").asLong()>0;
            case "MANAGEMENT_LEVEL" -> proof.path("assignmentId").asLong()>0 && !proof.path("level").asText().isBlank();
            default -> false;
        };
    }
    private static ConflictException stale(){return new ConflictException("Native LOCKED Review proof is missing, stale or inconsistent.");}
}
