package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Type;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class LeaveQueryService {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;

    private record Row(Summary summary, String reason, List<LocalDate> dates) {}

    private Access viewer(String username, long employee) {
        var actor = auth.access(username);
        if (!allowed(actor,employee,actor.date())) throw AuthorizationService.denied();
        return actor;
    }

    private boolean allowed(Access actor, long employee, LocalDate date) {
        return auth.canEmployee(actor,"leave.view","leave.view_protected",employee,date);
    }

    public Page list(long employee, Filter filter, String username) {
        var actor = viewer(username,employee);
        if (filter.from()!=null && filter.to()!=null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.");
        int limit = filter.limit()==null ? 20 : filter.limit();
        var items = new ArrayList<Summary>();
        var checked = new HashMap<LocalDate,Boolean>();
        Long before = filter.beforeId();
        // Apply resource-date scope before counting results or exposing a cursor.
        while (true) {
            var batch = rows(employee,filter,before,null,limit+1);
            for (var row : batch) {
                before = row.summary().id();
                if (!row.dates().stream().allMatch(d -> checked.computeIfAbsent(d,x -> allowed(actor,employee,x))))
                    continue;
                if (items.size()==limit) return new Page(items,items.getLast().id());
                items.add(row.summary());
            }
            if (batch.size()<=limit) return new Page(items,null);
        }
    }

    public History detail(long employee, long id, String username) {
        var actor = viewer(username,employee);
        var row = rows(employee,new Filter(null,null,null,null,null,null),null,id,1).stream()
                .filter(r -> r.dates().stream().allMatch(d -> allowed(actor,employee,d)))
                .findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn nghỉ."));
        var shifts = jdbc.query("""
                select work_date,slot,scheduled_shift_id from leave_request_days where request_id=?
                order by work_date,case slot when 'MORNING_SHIFT' then 1 else 2 end
                """,(rs,n) -> new Shift(rs.getObject(1,LocalDate.class),Unit.valueOf(rs.getString(2)),rs.getLong(3)),id);
        var cancellations = jdbc.query("""
                select w.id,case when w.status='PENDING' then 'PENDING_CANCELLATION_APPROVAL' else w.status end,w.version
                from leave_cancellation_requests c join workflow_requests w on w.id=c.request_id
                where c.original_leave_request_id=? order by w.id
                """,(rs,n) -> new Cancellation(rs.getLong(1),rs.getString(2),rs.getLong(3)),id);
        // REQUEST_CANCEL is recorded against the original but returns the new workflow ID.
        var events = jdbc.query("""
                select workflow,operation,result->>'status',cast(result->>'version' as bigint),recorded_at from (
                    select request_id as workflow,operation,result,recorded_at from leave_request_commands where request_id=?
                    union all
                    select cast(result->>'workflowId' as bigint),operation,result,recorded_at from leave_workflow_commands
                    where workflow_id=? or workflow_id in (
                        select request_id from leave_cancellation_requests where original_leave_request_id=?)
                ) events order by recorded_at,workflow,4
                """,(rs,n) -> new Event(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),
                        rs.getTimestamp(5).toInstant()),id,id,id);
        var corrections = jdbc.query(LeaveCorrectionService.HISTORY+" where c.request_id=? order by c.revision",
                LeaveCorrectionService::revision,id);
        var effective = jdbc.query("""
                select work_date,slot,scheduled_shift_id from leave_effective_slots where request_id=?
                order by work_date,case slot when 'MORNING_SHIFT' then 1 else 2 end
                """,(rs,n) -> new Shift(rs.getObject(1,LocalDate.class),Unit.valueOf(rs.getString(2)),rs.getLong(3)),id);
        return new History(row.summary(),row.reason(),shifts,cancellations,events,corrections,effective);
    }

    private List<Row> rows(long employee, Filter f, Long before, Long id, int limit) {
        return jdbc.query("""
                select w.id,w.request_code,l.leave_type_code,w.version,w.reason,
                    case when w.status<>'PENDING' then w.status when t.step_code='HR' then 'PENDING_HR_APPROVAL'
                        else 'PENDING_MANAGER_APPROVAL' end as state,
                    array_agg(d.work_date order by d.work_date) as dates,
                    array(select a.work_date from leave_shift_corrections c join scheduled_shifts a
                        on a.id in (c.before_shift_id,c.after_shift_id) where c.request_id=w.id) as corrected
                from leave_requests l join workflow_requests w on w.id=l.request_id
                join leave_current_days d on d.request_id=l.request_id
                left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                where l.employee_id=? and w.id<coalesce(cast(? as bigint),9223372036854775807)
                    and w.id=coalesce(cast(? as bigint),w.id)
                    and l.leave_type_code=coalesce(?,l.leave_type_code) and w.status=coalesce(?,w.status)
                group by w.id,l.leave_type_code,t.step_code
                having bool_or(d.work_date between coalesce(cast(? as date),d.work_date)
                    and coalesce(cast(? as date),d.work_date))
                order by w.id desc limit ?
                """,(rs,n) -> {
            var dates = Arrays.stream((java.sql.Date[])rs.getArray("dates").getArray())
                    .map(java.sql.Date::toLocalDate).toList();
            var summary = new Summary(rs.getLong("id"),rs.getString("request_code"),
                    Type.valueOf(rs.getString("leave_type_code")),rs.getString("state"),rs.getLong("version"),
                    dates.getFirst(),dates.getLast(),BigDecimal.valueOf(dates.size()).divide(BigDecimal.TWO));
            var history = new ArrayList<>(dates);
            Arrays.stream((java.sql.Date[])rs.getArray("corrected").getArray())
                    .map(java.sql.Date::toLocalDate).forEach(history::add);
            return new Row(summary,rs.getString("reason"),history);
        },employee,before,id,Objects.toString(f.leaveType(),null),Objects.toString(f.status(),null),f.from(),f.to(),limit);
    }
}
