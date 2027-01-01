package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.sql.Timestamp;
import java.time.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

/** DB-062 approved boundary. Reuses organization identity time, no default zone or native view rewrite.
 * Call after the common Owner reservation. Recheck before effects/response in the SAME transaction.
 */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceBusinessTime {
    private final EmployeeIdentityService identity;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    record Context(long settingsId,int revision,long settingsVersion,String timezone,LocalDate date,Instant checkedAt) {
        String lineage(){return settingsId+":"+revision+":"+settingsVersion;}
    }
    public Context begin(){return pin(identity.lockBusinessDate(clock));}
    Context pin(EmployeeIdentityService.BusinessDateContext selected){
        var context=capture(selected);
        jdbc.queryForObject("select set_config('TimeZone',?,true)",String.class,context.timezone());
        nativeTime(context);
        return context;
    }
    private Context capture(EmployeeIdentityService.BusinessDateContext selected){
        var rows=jdbc.query("""
            select id,revision,version,business_timezone from organization_settings
            where id=? and approved_by_id is not null and approved_at<=?
              and effective_from<=? and (effective_to is null or effective_to>?) for share
            """,(r,n)->new Context(r.getLong(1),r.getInt(2),r.getLong(3),r.getString(4),selected.date(),selected.checkedAt()),
            selected.settingsId(),Timestamp.from(selected.checkedAt()),selected.date(),selected.date());
        if(rows.size()!=1||!rows.getFirst().timezone().equals(selected.timezone()))throw changed();
        return rows.getFirst();
    }
    public void recheck(Context expected){
        var current=capture(identity.lockBusinessDate(clock));
        same(expected,current);
        nativeTime(current);
    }
    private void nativeTime(Context context){
        var zone=jdbc.queryForObject("select current_setting('TimeZone')",String.class);
        var date=jdbc.queryForObject("select CURRENT_DATE",java.sql.Date.class);
        consistent(context,zone,date==null?null:date.toLocalDate());
    }
    static void same(Context before,Context after){
        if(before==null||after==null||before.settingsId()!=after.settingsId()||before.revision()!=after.revision()
                ||before.settingsVersion()!=after.settingsVersion()||!before.timezone().equals(after.timezone())||!before.date().equals(after.date()))throw changed();
    }
    static void consistent(Context context,String nativeZone,LocalDate nativeDate){
        try{
            if(context==null||!context.timezone().equals(nativeZone)||!context.date().equals(nativeDate)
                    ||!context.checkedAt().atZone(ZoneId.of(context.timezone())).toLocalDate().equals(context.date()))throw changed();
        }catch(DateTimeException invalid){throw changed();}
    }
    private static ConflictException changed(){return new ConflictException("Ngày nghiệp vụ, revision hoặc múi giờ đã thay đổi; cần thực hiện lại trong transaction mới.");}
}
