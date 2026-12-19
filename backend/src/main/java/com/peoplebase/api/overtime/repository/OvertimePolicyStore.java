package com.peoplebase.api.overtime.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.enums.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class OvertimePolicyStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Optional<Policy> replay(UUID key, long actor, String operation, Long id, Input input) {
        return jdbc.query("""
                select result, actor_id=? and operation=? and policy_id=coalesce(cast(? as bigint),policy_id)
                    and payload=cast(? as jsonb) from overtime_policy_commands where request_key=?
                """,(r,n) -> {
            if (!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã dùng cho thao tác khác.");
            return json.readValue(r.getString(1),Policy.class);
        },actor,operation,id,json.writeValueAsString(input),key).stream().findFirst();
    }

    public void record(UUID key, long actor, String operation, Input input, Policy policy) {
        jdbc.update("""
                insert into overtime_policy_commands(request_key,actor_id,policy_id,operation,payload,result)
                values (?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,key,actor,policy.id(),operation,json.writeValueAsString(input),json.writeValueAsString(policy));
    }

    public record Revision(long id, int number, LocalDate start, LocalDate end) {}

    public Optional<Revision> latest(String code) {
        return jdbc.query("""
                select id,revision_no,effective_from,effective_to from overtime_policies
                where code=? order by revision_no desc limit 1 for update
                """,(r,n) -> new Revision(r.getLong(1),r.getInt(2),r.getObject(3,LocalDate.class),
                r.getObject(4,LocalDate.class)),code).stream().findFirst();
    }

    public void close(long id, LocalDate end) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from overtime_request_details where policy_id=? and work_date>=?)
                """,Boolean.class,id,end)))
            throw new ConflictException("Đã có chi tiết OT tham chiếu giai đoạn cần đóng.");
        if (jdbc.update("""
                update overtime_policies set effective_to=? where id=? and effective_from<?
                  and (effective_to is null or effective_to>?)
                """,end,id,end,end)!=1) throw new ConflictException("Khoảng hiệu lực đã thay đổi.");
        // Only close conversions created with this policy. Legacy conversions may be shared.
        jdbc.update("""
                update compensatory_policies c set effective_to=? from overtime_windows w
                where w.policy_id=? and w.compensatory_policy_id=c.id
                  and exists(select from overtime_policy_commands where policy_id=? and operation='PUBLISH')
                  and not exists(select from overtime_windows other where other.compensatory_policy_id=c.id
                      and other.policy_id<>?)
                """,end,id,id,id);
    }

    public void lockSchedule(long id, LocalDate start) {
        if (jdbc.queryForList("""
                select id from work_schedules where id=? and (available_from is null or available_from<=?) for update
                """,Long.class,id,start).isEmpty())
            throw new BusinessRuleException("Lịch làm việc không tồn tại hoặc chưa khả dụng.");
    }

    public void checkScope(Window w, LocalDate start, LocalDate end) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from overtime_windows w join overtime_policies p on p.id=w.policy_id
                    where w.schedule_id=? and w.day_context=? and p.effective_period && daterange(?,?,'[)'))
                """,Boolean.class,w.scheduleId(),w.dayContext().name(),start,end)))
            throw new ConflictException("Lịch và loại ngày đã có chính sách OT trong khoảng hiệu lực.");
    }

    public void evidence(long id, long actor, Instant now) {
        if (jdbc.queryForList("""
                select id from document_assets where id=? and uploaded_by_id=? and uploaded_at<=?
                    and byte_size>0 for share
                """,Long.class,id,actor,Timestamp.from(now)).isEmpty())
            throw new BusinessRuleException("Chứng từ không hợp lệ hoặc không thuộc người thực hiện.");
    }

    public long publish(Publish p, String code, int revision, long actor, Instant now) {
        var l = p.limits();
        long id = jdbc.queryForObject("""
                insert into overtime_policies(code,revision_no,name,effective_from,effective_to,backdate_days,
                    confirmation_deadline_minutes,max_details,min_detail_minutes,normal_day_limit_minutes,
                    scheduled_day_off_limit_minutes,holiday_limit_minutes,week_limit_minutes,attendance_cycle_limit_minutes,
                    calendar_month_limit_minutes,year_limit_minutes,limit_evidence_asset_id,approved_by_id,approved_at)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """,Long.class,code,revision,p.name().trim(),p.effectiveFrom(),p.effectiveTo(),p.backdateDays(),
                p.confirmationDeadlineMinutes(),p.maxDetails(),p.minDetailMinutes(),l.normalDayMinutes(),
                l.scheduledDayOffMinutes(),l.holidayMinutes(),l.weekMinutes(),l.attendanceCycleMinutes(),
                Objects.requireNonNullElse(l.calendarMonthMinutes(),2400),Objects.requireNonNullElse(l.yearMinutes(),12000),
                l.evidenceAssetId(),actor,Timestamp.from(now));
        var conversions = new EnumMap<OvertimeDayContext,Long>(OvertimeDayContext.class);
        for (var c : p.conversions()) {
            long conversion = jdbc.queryForObject("""
                    insert into compensatory_policies(code,revision_no,day_context,effective_from,effective_to,
                        credit_minutes_per_ot_minute,approved_by_id,approved_at,evidence_asset_id)
                    values (?,?,?,?,?,?,?,?,?) returning id
                    """,Long.class,code,revision,c.dayContext().name(),p.effectiveFrom(),p.effectiveTo(),
                    c.creditMinutesPerOtMinute(),actor,Timestamp.from(now),c.evidenceAssetId());
            conversions.put(c.dayContext(),conversion);
        }
        for (var w : p.windows()) {
            jdbc.update("""
                    insert into overtime_windows(policy_id,schedule_id,day_context,compensation_type,start_time,
                        end_time,paid_multiplier,compensatory_policy_id) values (?,?,?,?,?,?,?,?)
                    """,id,w.scheduleId(),w.dayContext().name(),w.compensationType().name(),w.startTime(),w.endTime(),
                    w.paidMultiplier(),w.paidMultiplier()==null ? conversions.get(w.dayContext()) : null);
        }
        return id;
    }

    public Policy find(long id) {
        return jdbc.query("select * from overtime_policies where id=?",this::read,id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chính sách OT."));
    }

    public List<PolicySchedule> schedules() {
        return jdbc.query("""
                select id,code,name,revision_no,available_from from work_schedules order by code,revision_no desc
                """,(r,n) -> new PolicySchedule(r.getLong("id"),r.getString("code"),r.getString("name"),
                r.getInt("revision_no"),r.getObject("available_from",LocalDate.class)));
    }

    public List<Policy> list(LocalDate on, String code) {
        return jdbc.query("""
                select * from overtime_policies where (cast(? as date) is null or effective_period @> cast(? as date))
                    and code=coalesce(?,code) order by code,revision_no desc
                """,this::read,on,on,code);
    }

    private Policy read(ResultSet r, int row) throws SQLException {
        long id = r.getLong("id");
        var windows = jdbc.query("""
                select w.*,c.credit_minutes_per_ot_minute from overtime_windows w
                left join compensatory_policies c on c.id=w.compensatory_policy_id where w.policy_id=? order by w.id
                """,(w,n) -> new WindowView(w.getLong("id"),new Window(w.getLong("schedule_id"),
                OvertimeDayContext.valueOf(w.getString("day_context")),
                OvertimeCompensationType.valueOf(w.getString("compensation_type")),
                w.getObject("start_time",LocalTime.class),w.getObject("end_time",LocalTime.class),
                w.getBigDecimal("paid_multiplier")),w.getObject("compensatory_policy_id",Long.class),
                w.getBigDecimal("credit_minutes_per_ot_minute"),null,null),id);
        return new Policy(id,r.getString("code"),r.getInt("revision_no"),r.getString("name"),
                r.getObject("effective_from",LocalDate.class),r.getObject("effective_to",LocalDate.class),
                r.getInt("backdate_days"),r.getInt("confirmation_deadline_minutes"),r.getInt("max_details"),
                r.getObject("min_detail_minutes",Integer.class),
                new Limits(r.getInt("normal_day_limit_minutes"),r.getInt("scheduled_day_off_limit_minutes"),
                        r.getInt("holiday_limit_minutes"),r.getInt("week_limit_minutes"),
                        r.getInt("attendance_cycle_limit_minutes"),r.getInt("calendar_month_limit_minutes"),
                        r.getInt("year_limit_minutes"),r.getObject("limit_evidence_asset_id",Long.class)),
                windows,r.getTimestamp("approved_at").toInstant());
    }
}
