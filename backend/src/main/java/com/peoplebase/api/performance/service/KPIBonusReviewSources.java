package com.peoplebase.api.performance.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.time.LocalDate;
import java.util.*;

/** One canonical projection for the optimistic token; the gateway verifies its native provenance separately. */
@Component
@RequiredArgsConstructor
class KPIBonusReviewSources {
    private final KPIBonusSupport b;
    List<LocalDate> dates(Map<String,Object> review) {
        var s=b.s;var dates=new TreeSet<LocalDate>();
        for(var r:s.rows("select after_data::text as snapshot from audit_logs where entity_type='PerformanceReview' and entity_id=? and action in ('CREATE','CREATE_VERSION','START','SUBMIT') order by id",review.get("id"))){
            var node=b.exact((String)r.get("snapshot")).get("sourceAssignments");if(node==null || !node.isArray())continue;
            for(var source:node){if(!source.hasNonNull("employee_id") || !source.hasNonNull("cycle_id") || !source.hasNonNull("effective_date") || source.get("employee_id").asLong()!=s.number(review,"employee_id") || source.get("cycle_id").asLong()!=s.number(review,"cycle_id"))return List.of();dates.add(LocalDate.parse(source.get("effective_date").asText()));}
        }
        if(!dates.isEmpty()){
            dates.add(LocalDate.parse((String)review.get("cycle_end")));
            for(var row:s.rows("select observation_from,observation_through from kpi_system_evidence_bundles where review_version_id=?",review.get("id")))
                LocalDate.parse((String)row.get("observation_from")).datesUntil(LocalDate.parse((String)row.get("observation_through")).plusDays(1)).forEach(dates::add);
        }return List.copyOf(dates);
    }
    KPIBonusReviewGateway.Context context(Map<String,Object> v) {
        var s=b.s;var source=new LinkedHashMap<String,Object>();source.put("format","M08_BONUS_REVIEW_CONTEXT_V1");source.put("review",v);
        source.put("results",s.rows("select * from performance_review_results where review_version_id=? order by assignment_id",v.get("id")));
        source.put("evidence",s.rows("select * from performance_review_evidence where review_version_id=? order by evidence_id",v.get("id")));
        source.put("decisions",s.rows("select * from performance_review_decisions where review_version_id=? order by id",v.get("id")));source.put("scopeDates",dates(v));
        return new KPIBonusReviewGateway.Context(s.number(v,"employee_id"),s.number(v,"cycle_id"),s.number(v,"review_id"),s.number(v,"id"),((Number)v.get("version_no")).intValue(),s.number(v,"scoring_policy_id"),s.number(v,"rating_policy_id"),b.decimal(v,"final_kpi_score"),(String)v.get("rating"),LocalDate.parse((String)v.get("cycle_start")),LocalDate.parse((String)v.get("cycle_end")),b.hash(source));
    }
}
