package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;

/** Complete DB-derived bundles only. No document fallback, Progress aggregation or client actual. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class NativeKPIReviewEvidenceGateway implements KPIReviewEvidenceGateway {
    private final KPIAssignmentSupport s;
    public ActualProof verifyActual(Context context,VerificationInput input,long verifierAccountId){
        if(input.proposedActual()!=null || input.proposedAchieved()!=null)throw new ConflictException("KPI_UNSUPPORTED: actual/outcome phải lấy từ nguồn native, không nhập từ client.");
        var row=load(context,List.of(input.evidenceId())).get(input.evidenceId());
        if(row==null || number(row,"assignment_id")!=input.assignmentId() || number(row,"assignment_revision_no")!=input.assignmentRevision() || number(row,"captured_by_id")!=verifierAccountId)throw stale();
        return new ActualProof(input.evidenceId(),decimal(row,"verified_actual"),null,lineage(row),(String)row.get("source_digest"));
    }
    public Proof verify(Context context,List<Source> sources){
        if(sources==null || sources.isEmpty() || sources.size()>100)throw stale();
        var ids=new TreeSet<Long>();var assessments=new HashSet<Long>();
        for(var source:sources){
            if(source.verifiedEvidenceId()==null || source.reviewedScore()!=null || source.overrideEvidenceId()!=null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"KPI_UNSUPPORTED: manual/override evidence chưa đủ điều kiện Storage/scanner.");
            if(!ids.add(source.verifiedEvidenceId()) || !assessments.add(source.assessmentId()))throw stale();
        }
        var rows=load(context,List.copyOf(ids));var proofs=new ArrayList<MetricProof>();
        for(var source:sources){
            var r=rows.get(source.verifiedEvidenceId());
            if(r==null || number(r,"assignment_id")!=source.assignmentId() || number(r,"assignment_revision_no")!=source.assignmentRevision()
                    || number(r,"definition_id")!=source.definitionId() || !Objects.equals(r.get("scoring_method"),source.method()) || !Objects.equals(r.get("source_kind"),source.systemSource())
                    || !same(decimal(r,"target_value"),source.target()) || !same(decimal(r,"weight_pct"),source.weight()) || !same(decimal(r,"verified_actual"),source.verifiedActual()))throw stale();
            proofs.add(new MetricProof(source.assessmentId(),source.assignmentId(),source.assignmentRevision(),null,lineage(r),(String)r.get("source_digest")));
        }
        return new Proof(List.copyOf(proofs));
    }
    private Map<Long,Map<String,Object>> load(Context context,List<Long> ids){
        if(context==null || ids.isEmpty())throw stale();String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        var headerArgs=new ArrayList<Object>(ids);headerArgs.add(context.employeeId());headerArgs.add(context.cycleId());headerArgs.add(context.reviewVersionId());
        var headers=s.rows("select e.id,e.source_kind,e.system_bundle_id from kpi_evidence e left join kpi_system_evidence_bundles b on b.id=e.system_bundle_id where e.id in ("+placeholders+") and e.employee_id=? and e.cycle_id=? and (b.id is null or b.review_version_id=?)",headerArgs.toArray());
        if(headers.size()!=ids.size())throw stale();
        if(headers.stream().anyMatch(r->"DOCUMENT".equals(r.get("source_kind"))))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Storage/scanner proof chưa được mở.");
        if(headers.stream().anyMatch(r->r.get("system_bundle_id")==null))throw stale();
        Object[] args=new Object[ids.size()+1];args[0]=context.reviewVersionId();for(int i=0;i<ids.size();i++)args[i+1]=ids.get(i);
        s.sql.queryForList("select kpi_lock_native_sources(?,e.assignment_id,e.assignment_revision_no) from kpi_evidence e where e.id in ("+placeholders+") order by e.assignment_id",args);
        var result=new LinkedHashMap<Long,Map<String,Object>>();
        for(var r:s.rows("""
            select e.id evidence_id,e.assignment_id,e.assignment_revision_no,e.employee_id,e.cycle_id,e.source_kind,
              b.id bundle_id,b.review_version_id,b.binding_definition_id definition_id,b.captured_by_id,b.verified_actual,b.source_digest,
              r.scoring_method,r.target_value,r.weight_pct,r.scoring_policy_id,r.rating_policy_id,
              v.cycle_start,v.cycle_end,kpi_native_bundle_valid(b.id) valid
            from kpi_evidence e left join kpi_system_evidence_bundles b on b.id=e.system_bundle_id
            join kpi_assignment_revisions r on r.assignment_id=e.assignment_id and r.revision_no=e.assignment_revision_no
            left join performance_review_versions v on v.id=b.review_version_id
            where e.id in (
            """+placeholders+")",ids.toArray())){
            if("DOCUMENT".equals(r.get("source_kind")))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Storage/scanner proof chưa được mở.");
            if(r.get("bundle_id")==null || !Boolean.TRUE.equals(r.get("valid")) || number(r,"review_version_id")!=context.reviewVersionId()
                    || number(r,"employee_id")!=context.employeeId() || number(r,"cycle_id")!=context.cycleId()
                    || number(r,"scoring_policy_id")!=context.scoringPolicyId() || number(r,"rating_policy_id")!=context.ratingPolicyId()
                    || !context.cycleStart().toString().equals(r.get("cycle_start")) || !context.cycleEnd().toString().equals(r.get("cycle_end")))throw stale();
            result.put(number(r,"evidence_id"),r);
        }
        if(result.size()!=ids.size())throw stale();return result;
    }
    private String lineage(Map<String,Object> row){return "native-system:1:"+number(row,"bundle_id");}
    private long number(Map<String,Object> r,String key){return ((Number)r.get(key)).longValue();}
    private BigDecimal decimal(Map<String,Object> r,String key){return r.get(key)==null?null:new BigDecimal(r.get(key).toString());}
    private boolean same(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null && a.compareTo(b)==0;}
    private static ConflictException stale(){return new ConflictException("KPI_SOURCE_UNAVAILABLE: bundle/source/revision không còn khớp.");}
}
