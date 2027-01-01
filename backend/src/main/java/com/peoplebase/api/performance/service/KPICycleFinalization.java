package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import java.util.*;

/** Checks the employment roster, never only the set of Reviews that happen to exist. */
@Component
@RequiredArgsConstructor
class KPICycleFinalization {
    private final KPIAssignmentSupport s;
    private final KPIReviewService reviews;
    private final ObjectProvider<KPIReviewEvidenceGateway> evidence;
    private List<Long> roster(long cycle){return s.sql.queryForList("""
        select e.id from employees e join employee_types t on t.id=e.employee_type_id
        join performance_cycles c on c.id=?
        where t.code='REGULAR' and e.onboarding_closed_at is null and e.actual_join_date<=c.end_date
          and coalesce((select min(d) from (select e.termination_date as d union all
            select r.approved_last_working_date from resignation_requests r join workflow_requests w on w.id=r.request_id
            where r.target_employee_id=e.id and w.status='APPROVED') lwd),'infinity'::date)>=c.start_date
          and not exists(select 1 from employee_assignments a where a.employee_id=e.id and a.management_level='CEO'
            and (a.effective_period && daterange(c.start_date,c.end_date,'[]') or a.effective_period @> (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date))
        union select a.employee_id from employee_kpi_assignments a where a.cycle_id=? and a.status='ACTIVE'
        order by 1
        """,Long.class,cycle,cycle);}
    List<String> blockers(long cycle){
        var out=new ArrayList<String>();var roster=roster(cycle);if(roster.isEmpty())out.add("Chưa có tập nhân viên bắt buộc đủ chứng cứ; không tự chốt kỳ rỗng.");
        if(evidence.getIfUnique()==null)out.add("Dịch vụ xác minh minh chứng chưa đủ điều kiện.");
        for(long employee:roster)if(currentLocked(employee,cycle).isEmpty()){out.add("Còn nhân viên bắt buộc chưa có bản đánh giá LOCKED hiện hành hoặc đang có correction chưa kết thúc.");break;}
        return out;
    }
    private List<Map<String,Object>> currentLocked(long employee,long cycle){return s.rows("""
        select v.id from performance_reviews h join performance_review_versions v on v.review_id=h.id and v.version_no=h.current_version_no
        where h.employee_id=? and h.cycle_id=? and v.locked and v.outcome='SCORED'
          and not exists(select 1 from performance_review_versions n where n.review_id=h.id and n.version_no>v.version_no)
        """,employee,cycle);}
    void require(long cycle){
        var blockers=blockers(cycle);if(!blockers.isEmpty())throw new ConflictException(String.join(" ",blockers));
        var roster=roster(cycle);for(long employee:roster)s.sql.queryForList("select id from employees where id=? for update",employee);
        s.sql.queryForList("select id from performance_reviews where cycle_id=? order by id for update",cycle);
        s.sql.queryForList("select id from performance_review_versions where cycle_id=? order by id for update",cycle);
        for(long employee:roster){var locked=currentLocked(employee,cycle);if(locked.size()!=1)throw new ConflictException("Tập Review đã thay đổi; chưa đủ điều kiện chốt kỳ.");reviews.requireVerifiedLocked(s.number(locked.getFirst(),"id"));}
    }
}
