package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class OvertimeIssueQuery {
    private final OvertimeManagementQuery management;
    private final OvertimeApprovalAuthority authority;
    private final JdbcTemplate jdbc;

    private record Candidate(long employee, long request, long requester, String requestCode,
                             LocalDate workDate, List<LocalDate> dates, Issue issue, Long eligibleConfirmation) {}

    public ManagementIssues list(IssueFilter filter,String username) {
        var actor = management.viewer(username);
        if ((filter.beforeSource()==null)!=(filter.beforeId()==null))
            throw new BusinessRuleException("Mốc phân trang ngoại lệ không hợp lệ.");
        int limit = Objects.requireNonNullElse(filter.limit(),20);
        var results = new ArrayList<ManagementIssue>();
        var labels = new HashMap<Long,EmployeeLabel>();
        var visibility = new HashMap<Long,Boolean>();
        var term = OvertimeManagementQuery.normalized(filter.search());
        IssueCursor next = null;
        try (var candidates = candidates(filter)) {
            var rows = candidates.iterator();
            while (rows.hasNext()) {
                var row = rows.next();
                if (!visibility.computeIfAbsent(row.request(),id -> visible(actor,row))) continue;
                var employee = labels.computeIfAbsent(row.employee(),id -> management.label(actor,id));
                if (!matches(term,row,employee)) continue;
                if (results.size()==limit) {
                    var last = results.getLast().issue();
                    next = new IssueCursor(IssueSource.valueOf(last.source()),last.id());
                    break;
                }
                results.add(new ManagementIssue(employee,row.request(),row.requestCode(),row.workDate(),row.issue(),
                        acknowledgement(actor,row)));
            }
        }
        return new ManagementIssues(results,next);
    }

    private Stream<Candidate> candidates(IssueFilter filter) {
        return jdbc.queryForStream("""
                with all_issues as (
                    select 'OVERTIME' as source,i.id,d.request_id,i.detail_id,d.work_date,i.code,i.blocking,
                           i.details as reason,i.created_at,i.resolved_by_id,i.resolved_at,i.resolution_reason,
                           case when i.code='POLICY_LIMIT' and i.resolved_at is null and p.state<>'FINALIZED'
                               then v.id end as eligible
                    from overtime_issues i join overtime_request_details d on d.id=i.detail_id
                    left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                    left join attendance_periods p on p.id=v.period_id
                    union all
                    select 'WORKFLOW',i.id,i.request_id,i.overtime_detail_id,d.work_date,i.code,i.blocking,i.reason,i.created_at,
                           i.resolved_by_id,i.resolved_at,i.resolution_reason,null
                    from workflow_issues i join overtime_requests o on o.request_id=i.request_id
                    left join overtime_request_details d on d.id=i.overtime_detail_id and d.request_id=i.request_id
                    union all
                    select 'DEADLINE',d.id,d.request_id,d.id,d.work_date,'OVERDUE_CONFIRMATION',true,
                           'Đã đến hạn xác nhận; cần đối soát nguồn chấm công và xác nhận có thẩm quyền.',
                           t.deadline,null,null,null,null
                    from overtime_confirmation_deadlines t join overtime_request_details d on d.id=t.detail_id
                    where t.effective_status='OVERDUE_CONFIRMATION'
                      and not exists(select from overtime_issues i where i.detail_id=d.id
                          and i.code='OVERDUE_CONFIRMATION' and i.resolved_at is null)
                ), filters as (select cast(? as text) source,cast(? as text) state,cast(? as text) cursor_source,
                                      cast(? as bigint) cursor_id)
                select i.*,o.employee_id,w.request_code,w.requester_id,
                       case when w.status in ('APPROVED','COMPLETED') then i.eligible end as confirmation_id,
                       array(select distinct d.work_date from overtime_request_details d where d.request_id=i.request_id
                           order by d.work_date) as dates
                from all_issues i join workflow_requests w on w.id=i.request_id
                join overtime_requests o on o.request_id=i.request_id cross join filters f
                where (f.source is null or i.source=f.source)
                  and (f.state is null or f.state=case when i.resolved_at is not null then 'RESOLVED'
                       when i.blocking then 'BLOCKING' else 'OPEN' end)
                  and (f.cursor_source is null or i.source>f.cursor_source
                       or (i.source=f.cursor_source and i.id<f.cursor_id))
                order by i.source,i.id desc
                """,(r,n) -> {
            var issue = new Issue(r.getString("source"),r.getLong("id"),r.getObject("detail_id",Long.class),
                    r.getString("code"),r.getBoolean("blocking"),r.getString("reason"),instant(r,"created_at"),
                    r.getObject("resolved_by_id",Long.class),instant(r,"resolved_at"),r.getString("resolution_reason"));
            var dates = Arrays.stream((java.sql.Date[])r.getArray("dates").getArray()).map(java.sql.Date::toLocalDate).toList();
            return new Candidate(r.getLong("employee_id"),r.getLong("request_id"),r.getLong("requester_id"),
                    r.getString("request_code"),r.getObject("work_date",LocalDate.class),dates,issue,
                    r.getObject("confirmation_id",Long.class));
        },Objects.toString(filter.source(),null),Objects.toString(filter.state(),null),
                Objects.toString(filter.beforeSource(),null),filter.beforeId());
    }

    private static boolean matches(String search,Candidate row,EmployeeLabel employee) {
        return OvertimeManagementQuery.normalized(row.requestCode()).contains(search)
                || OvertimeManagementQuery.normalized(row.issue().code()).contains(search)
                || OvertimeManagementQuery.normalized(employee.name()).contains(search)
                || OvertimeManagementQuery.normalized(employee.code()).contains(search);
    }

    private boolean visible(Access actor,Candidate row) {
        try {
            authority.view(actor,row.employee(),row.dates());
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private Long acknowledgement(Access actor,Candidate row) {
        if (row.eligibleConfirmation()==null || !actor.has("overtime.resolve_exception")) return null;
        try {
            authority.compensation(actor,row.employee(),row.requester(),row.dates(),"overtime.resolve_exception");
            return row.eligibleConfirmation();
        } catch (AccessDeniedException denied) {
            return null;
        }
    }

    private static Instant instant(ResultSet row,String field) throws SQLException {
        var value = row.getTimestamp(field);
        return value==null ? null : value.toInstant();
    }
}
