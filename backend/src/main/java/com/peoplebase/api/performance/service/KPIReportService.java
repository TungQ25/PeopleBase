package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.reports.ReportReadAccess;
import com.peoplebase.api.reports.ReportReadAccess.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.*;
import static com.peoplebase.api.reports.ReportReadAccess.*;

/** Read-only projections of exact native revisions; no scoring, evidence or payout gateway. */
@Service
@RequiredArgsConstructor
@Transactional
public class KPIReportService {
    private final KPIAssignmentSupport s;
    private final KPIAssignmentService assignments;
    private final KPIReviewService reviews;
    private final KPIBonusService bonuses;
    private final ReportReadAccess access;
    private static final String REPORT="kpi.view_report",VIEW="kpi.view",PROTECTED="kpi.view_protected";
    public Page cycles(int page,int size,Authentication actor) {
        var c=access.open(actor,REPORT,VIEW);bounds(page,size);
        var rows=s.rows("select id,code,start_date,end_date,status,scoring_policy_id,rating_policy_id,business_timezone from performance_cycles order by start_date desc,id desc");
        var visible=rows.stream().filter(cycle->cycleVisible(c,s.number(cycle,"id"))).map(this::cycleProjection).toList();
        access.close(c,actor);
        return new Page(meta(c,"KPI_CYCLE_SOURCE_OVERVIEW_V1"),row("total",(long)visible.size(),"statuses",counts(visible,"status")),Map.of(),Map.of(),slice(visible,page,size),visible.size(),page,size,Map.of());
    }
    private boolean cycleVisible(Context c,long cycle) {
        if(c.actor().hasOrganization(REPORT) && c.actor().hasOrganization(VIEW))return true;
        if(assignmentSources(c,cycle).size()>0)return true;
        return reviewSources(c,cycle,false).size()>0;
    }
    public Page report(long cycle,String section,String status,int page,int size,Authentication actor) {
        var c=access.open(actor,REPORT,VIEW);bounds(page,size);
        if(cycle<1 || !Set.of("ASSIGNMENTS","REVIEWS","RESULTS","BONUS").contains(section))throw new BusinessRuleException("Bộ lọc báo cáo KPI không hợp lệ.");
        var header=s.rows("select id,code,start_date,end_date,status,scoring_policy_id,rating_policy_id,business_timezone from performance_cycles where id=?",cycle);
        if(header.isEmpty() || !cycleVisible(c,cycle))throw new ResourceNotFoundException("Không tìm thấy kỳ KPI trong phạm vi được xem.");
        var source=switch(section) {case "ASSIGNMENTS"->assignmentSources(c,cycle);case "REVIEWS"->reviewSources(c,cycle,false);case "RESULTS"->reviewSources(c,cycle,true);default->bonusSources(c,cycle,false);};
        Set<String> allowed=switch(section){case "ASSIGNMENTS"->Set.of("","DRAFT","ACTIVE","CANCELLED","EXEMPT");case "REVIEWS"->Set.of("","DRAFT","SELF_REVIEWED","UNDER_MANAGER_REVIEW","PENDING_APPROVAL","RETURNED_FOR_REVISION","APPROVED","LOCKED","CANCELLED");case "RESULTS"->Set.of("","LOCKED");default->Set.of("","DRAFT","PENDING_APPROVAL","NEEDS_REVISION","APPROVED","REJECTED","CANCELLED");};
        if(!allowed.contains(status))throw new BusinessRuleException("Trạng thái báo cáo KPI không hợp lệ.");
        var filtered=source.stream().filter(r->status.isEmpty() || status.equals(r.get("status"))).toList();
        var summary=row("total",(long)filtered.size(),"statuses",counts(filtered,"status"),"cycle",cycleProjection(header.getFirst()));
        var availability=new LinkedHashMap<String,String>();availability.put("progressActual","NOT_A_VERIFIED_RESULT");
        if(section.equals("ASSIGNMENTS")) {
            summary.put("assignedEmployees",filtered.stream().map(r->r.get("employeeId")).distinct().count());
            summary.put("activeAssignedEmployees",filtered.stream().filter(r->"ACTIVE".equals(r.get("status"))).map(r->r.get("employeeId")).distinct().count());
            availability.put("eligiblePopulationDenominator","NOT_INFERRED_FROM_ASSIGNMENT_ROWS");
            summary.put("unavailableRevisions",filtered.stream().filter(r->"UNAVAILABLE".equals(r.get("revisionState"))).count());
        }
        if(section.equals("RESULTS")) {
            var valid=filtered.stream().filter(r->"AVAILABLE".equals(r.get("resultState"))).toList();
            summary.put("officialResults",(long)valid.size());summary.put("unavailableLockedSources",(long)filtered.size()-valid.size());
            summary.put("ratings",counts(valid,"rating"));
        }
        if(section.equals("BONUS")) {
            var approved=bonusSources(c,cycle,true);summary.put("approvedAwards",(long)approved.size());
            boolean money=approved.stream().allMatch(r->"AVAILABLE".equals(r.get("amountState")))
                && (approved.size()>0 || c.actor().hasOrganization("kpi.bonus_view"));
            summary.put("approvedAmount",money?approved.stream().map(r->new BigDecimal(r.get("approvedAmount").toString())).reduce(BigDecimal.ZERO,BigDecimal::add).toPlainString():null);
            summary.put("approvedAmountState",money?"AVAILABLE":"FORBIDDEN");availability.put("postingPayment","NOT_INFERRED_FROM_APPROVAL");
        }
        access.close(c,actor);
        return new Page(meta(c,"KPI_NATIVE_"+section+"_V1"),summary,Map.of(),Map.of(),slice(filtered,page,size),filtered.size(),page,size,Map.copyOf(availability));
    }
    private Map<String,Object> cycleProjection(Map<String,Object> v) {
        return row("cycleId",v.get("id").toString(),"code",v.get("code"),"startDate",v.get("start_date"),"endDate",v.get("end_date"),
            "status",v.get("status"),"scoringPolicyId",v.get("scoring_policy_id").toString(),"ratingPolicyId",v.get("rating_policy_id").toString(),"timezone",v.get("business_timezone"));
    }
    private List<Map<String,Object>> assignmentSources(Context c,long cycle) {
        var rows=s.rows("""
            select a.*,r.definition_id,r.revision_no,r.effective_date,r.weight_pct,r.scoring_policy_id,r.rating_policy_id,r.employee_assignment_id,
                e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name
            from employee_kpi_assignments a left join kpi_assignment_revisions r on r.assignment_id=a.id and r.revision_no=a.current_revision_no
            join employees e on e.id=a.employee_id where a.cycle_id=? order by a.employee_id,a.id
            """,cycle);
        return rows.stream().filter(v->assignments.canRead(c.actor(),v) && access.visible(c,s.number(v,"employee_id"),
            v.get("effective_date")==null?List.of():List.of(LocalDate.parse((String)v.get("effective_date"))),PROTECTED,REPORT,VIEW)).map(v->row(
                "assignmentId",v.get("id").toString(),"employeeId",v.get("employee_id").toString(),"employeeCode",v.get("employee_code"),"employeeName",v.get("employee_name"),
                "cycleId",v.get("cycle_id").toString(),"code",v.get("kpi_code"),"status",v.get("status"),"revision",id(v,"revision_no"),"revisionState",v.get("revision_no")==null?"UNAVAILABLE":"AVAILABLE",
                "definitionId",id(v,"definition_id"),"effectiveDate",v.get("effective_date"),"weight",v.get("weight_pct"),
                "employeeAssignmentId",v.get("employee_assignment_id")==null?null:v.get("employee_assignment_id").toString(),
                "scoringPolicyId",id(v,"scoring_policy_id"),"ratingPolicyId",id(v,"rating_policy_id"))).toList();
    }
    private List<Map<String,Object>> reviewSources(Context c,long cycle,boolean official) {
        String current=official?"v.version_no=h.current_version_no and v.locked":"not exists(select 1 from performance_review_versions n where n.review_id=h.id and n.version_no>v.version_no)";
        var rows=s.rows("select v.*,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name from performance_reviews h join performance_review_versions v on v.review_id=h.id join employees e on e.id=v.employee_id where v.cycle_id=? and "+current+" order by v.employee_id,v.id",cycle);
        var result=new ArrayList<Map<String,Object>>();
        for(var v:rows) {
            if(!reviews.reportReadable(c.actor(),v) || !access.visible(c,s.number(v,"employee_id"),reviews.reportDates(v),PROTECTED,REPORT,VIEW))continue;
            var item=row("reviewId",v.get("review_id").toString(),"reviewVersionId",v.get("id").toString(),"version",v.get("version_no").toString(),
                "employeeId",v.get("employee_id").toString(),"employeeCode",v.get("employee_code"),"employeeName",v.get("employee_name"),"cycleId",v.get("cycle_id").toString(),
                "status",v.get("status"),"scoringPolicyId",v.get("scoring_policy_id").toString(),"ratingPolicyId",v.get("rating_policy_id").toString(),
                "submitDecisionId",id(v,"submit_decision_id"),"approvalDecisionId",id(v,"approval_decision_id"),"lockedAt",v.get("locked_at"),"outcome",v.get("outcome"));
            if(official) {
                var lineage=s.rows("select assignment_id,assignment_revision_no,assessment_id from performance_review_results where review_version_id=? order by assignment_id",v.get("id"));
                boolean valid="SCORED".equals(v.get("outcome")) && v.get("final_kpi_score")!=null && v.get("rating")!=null && !lineage.isEmpty()
                    && v.get("approval_decision_id")!=null && v.get("locked_at")!=null;
                item.put("resultState",valid?"AVAILABLE":"UNAVAILABLE_LINEAGE_OR_OUTCOME");item.put("finalScore",valid?v.get("final_kpi_score"):null);item.put("rating",valid?v.get("rating"):null);
                item.put("resultSources",lineage.stream().map(l->row("assignmentId",id(l,"assignment_id"),"revision",id(l,"assignment_revision_no"),"assessmentId",id(l,"assessment_id"))).toList());
            }
            result.add(item);
        }
        return List.copyOf(result);
    }
    private List<Map<String,Object>> bonusSources(Context c,long cycle,boolean approved) {
        String version=approved?"p.version_no=a.current_approved_version_no and p.status='APPROVED'":"not exists(select 1 from kpi_bonus_proposals n where n.award_id=a.id and n.version_no>p.version_no)";
        var proposals=s.rows("select p.*,e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name from kpi_bonus_awards a join kpi_bonus_proposals p on p.award_id=a.id join employees e on e.id=p.employee_id where p.cycle_id=? and "+version+" order by p.employee_id,p.id",cycle);
        var result=new ArrayList<Map<String,Object>>();
        for(var p:proposals) {
            var review=s.one("select * from performance_review_versions where id=?",p.get("review_version_id"));var dates=new TreeSet<>(reviews.reportDates(review));dates.add(LocalDate.parse((String)p.get("cycle_end")));
            var pinned=bonuses.reportScopeDates(p);
            if(pinned.isEmpty() && (!c.actor().hasOrganization(REPORT) || !c.actor().hasOrganization(VIEW) || !c.actor().hasOrganization(PROTECTED)))continue;
            dates.addAll(pinned);
            if(!reviews.reportReadable(c.actor(),review) || !access.visible(c,s.number(p,"employee_id"),dates,PROTECTED,REPORT,VIEW))continue;
            boolean money=bonuses.reportMoneyReadable(c.actor(),p) && access.visible(c,s.number(p,"employee_id"),dates,PROTECTED,"kpi.bonus_view");
            result.add(row("proposalId",id(p,"id"),"awardId",id(p,"award_id"),"version",id(p,"version_no"),"employeeId",id(p,"employee_id"),"employeeCode",p.get("employee_code"),
                "employeeName",p.get("employee_name"),"cycleId",id(p,"cycle_id"),"status",p.get("status"),"reviewVersionId",id(p,"review_version_id"),
                "bonusPolicyId",id(p,"bonus_policy_id"),"tierId",id(p,"tier_id"),"submitDecisionId",id(p,"submit_decision_id"),"approvalDecisionId",id(p,"approval_decision_id"),
                "amountState",money?"AVAILABLE":"FORBIDDEN","calculatedAmount",money?p.get("calculated_amount"):null,"proposedAmount",money?p.get("proposed_amount"):null,
                "approvedAmount",money?p.get("approved_amount"):null,"currency",p.get("currency")));
        }
        return List.copyOf(result);
    }
    private static String id(Map<String,Object> v,String key) { return v.get(key)==null?null:v.get(key).toString(); }
}
