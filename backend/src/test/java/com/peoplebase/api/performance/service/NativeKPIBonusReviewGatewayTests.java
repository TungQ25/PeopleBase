package com.peoplebase.api.performance.service;

import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.common.exception.ConflictException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("unit")
class NativeKPIBonusReviewGatewayTests {
    final KPIAssignmentSupport s=mock(KPIAssignmentSupport.class);
    final KPIBonusSupport b=new KPIBonusSupport(s,mock(WorkflowGrantResolver.class));
    final KPIBonusReviewSources sources=mock(KPIBonusReviewSources.class);
    final KPIReviewService reviews=mock(KPIReviewService.class);
    final NativeKPIBonusReviewGateway gateway=new NativeKPIBonusReviewGateway(b,sources,reviews);
    final KPIBonusReviewGateway.Context context=new KPIBonusReviewGateway.Context(10,20,30,40,1,1,2,new BigDecimal("100.00"),"B",LocalDate.of(2031,1,1),LocalDate.of(2031,1,31),"a".repeat(64));
    final Map<String,Object> header=new LinkedHashMap<>(Map.of("employee_id",10L,"cycle_id",20L,"current_version_no",1));
    final Map<String,Object> version=new LinkedHashMap<>();
    final Map<String,Object> approval=new LinkedHashMap<>(Map.of("id",2L,"action","APPROVE","employee_id",10L,"actor_employee_id",12L,"actor_id",102L,"decided_at","2031-02-02T01:00:00Z"));
    final List<Map<String,Object>> results=List.of(Map.of("assessment_id",7L,"assignment_id",8L));
    NativeKPIBonusReviewGatewayTests(){
        version.putAll(Map.of("review_id",30L,"version_no",1,"status","LOCKED","locked",true,"outcome","SCORED","locked_at","2031-02-02T02:00:00Z","locked_by_id",102L,"reviewer_id",101L,"approval_decision_id",2L,"submit_decision_id",1L));
        var submit=new LinkedHashMap<String,Object>(Map.of("id",1L,"action","SUBMIT","employee_id",10L,"actor_id",101L,"decided_at","2031-02-02T00:00:00Z"));
        String grant="{\"source\":\"ROLE\",\"scope\":\"ORGANIZATION\",\"grantId\":3,\"roleId\":4}";
        for(var decision:List.of(submit,approval)){
            decision.put("authority_source","ROLE");decision.put("authority_scope","ORGANIZATION");
            decision.put("role_grant_id",3L);decision.put("role_id",4L);
            decision.put("authorization_snapshot","{\"reviewVersionId\":40,\"request\":{\"action\":\""+decision.get("action")+"\"},\"grant\":"+grant+",\"assignmentRevisions\":[{\"assignment_id\":8}],\"dates\":[\"2031-01-01\"]}");
        }
        when(s.rows(contains("from performance_reviews where id"),any(Object[].class))).thenReturn(List.of(header));
        when(s.rows(contains("from performance_review_versions where id"),any(Object[].class))).thenReturn(List.of(version));
        when(s.rows(contains("from performance_review_decisions where"),any(Object[].class))).thenReturn(List.of(submit,approval));
        when(s.rows(contains("from performance_review_results where"),any(Object[].class))).thenReturn(results);
        when(sources.dates(version)).thenReturn(List.of(context.cycleStart(),context.cycleEnd()));when(sources.context(version)).thenReturn(context);
        var before="{\"status\":\"APPROVED\"}";
        var after="{\"request\":{\"action\":\"LOCK\"},\"grant\":"+grant+",\"additionalGrant\":"+grant+",\"review\":{\"id\":40,\"employee_id\":10,\"cycle_id\":20,\"status\":\"LOCKED\"},\"sources\":[{\"assessment_id\":7,\"assignment_id\":8}]}";
        when(s.rows(contains("from audit_logs where"),any(Object[].class))).thenReturn(List.of(Map.of("id",9L,"actor_id",102L,"before_json",before,"after_json",after)));
        doAnswer(i->((Number)((Map<?,?>)i.getArgument(0)).get(i.getArgument(1))).longValue()).when(s).number(anyMap(),anyString());
        // Production uses the same Jackson mapper; immutable proof tests do not install runtime evidence adapters.
        org.springframework.test.util.ReflectionTestUtils.setField(s,"json",JsonMapper.builder().build());
    }
    @Test void canonicalPointerDecisionsAuditAndReverificationAreAllRequired(){
        var proof=gateway.verify(context);assertThat(proof.sourceDigest()).isEqualTo(context.sourceDigest());
        assertThat(proof.lineageVersion()).isEqualTo("native-review:1:40:9");assertThat(proof.digest()).matches("[0-9a-f]{64}");
        verify(reviews).requireVerifiedLocked(40);
    }
    @Test void crossEmployeeContextIsRejectedBeforeEvidence(){header.put("employee_id",11L);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void approvedIsNotAReplacementForLocked(){version.put("status","APPROVED");version.put("locked",false);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void supersededCurrentPointerIsRejected(){header.put("current_version_no",2);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void matchingDigestDoesNotReplaceMissingLockAudit(){when(s.rows(contains("from audit_logs where"),any(Object[].class))).thenReturn(List.of());assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void staleCanonicalEvidenceCannotBeBlessedByLockedStatus(){doThrow(new ConflictException("Native source superseded")).when(reviews).requireVerifiedLocked(40);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class).hasMessageContaining("superseded");}
    @Test void approvalCannotBeMadeByTheSubjectOrPrecedeSubmit(){approval.put("actor_employee_id",10L);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);approval.put("actor_employee_id",12L);approval.put("decided_at","2031-02-01T00:00:00Z");assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void opaqueOrWronglyScopedDecisionSnapshotDoesNotProveHistoricalAuthority(){approval.put("authorization_snapshot","{\"reviewVersionId\":40,\"isolatedNativeFixture\":true}");assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);}
    @Test void plausibleSnapshotCannotSubstituteAnotherNativeGrantOrRole(){
        approval.put("role_grant_id",99L);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);
        approval.put("role_grant_id",3L);approval.put("role_id",99L);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(reviews);
    }
    @Test void managementLevelSnapshotPinsItsExactNativeAssignment(){
        approval.put("authority_source","MANAGEMENT_LEVEL");approval.put("level_assignment_id",99L);approval.put("management_level","TEAM_MANAGER");
        approval.put("authorization_snapshot",approval.get("authorization_snapshot").toString().replace("\"source\":\"ROLE\",\"scope\":\"ORGANIZATION\",\"grantId\":3,\"roleId\":4","\"source\":\"MANAGEMENT_LEVEL\",\"scope\":\"ORGANIZATION\",\"assignmentId\":99,\"level\":\"TEAM_MANAGER\""));
        assertThat(gateway.verify(context).reviewVersionId()).isEqualTo(40);
        approval.put("level_assignment_id",100L);assertThatThrownBy(()->gateway.verify(context)).isInstanceOf(ConflictException.class);
    }
}
