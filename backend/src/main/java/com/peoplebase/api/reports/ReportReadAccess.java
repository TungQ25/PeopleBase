package com.peoplebase.api.reports;

import com.peoplebase.api.auth.security.JwtTokenService.TokenIdentity;
import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.*;

/** Read reservations follow the existing Owner -> Employee/Account -> Settings order. */
@Component
@RequiredArgsConstructor
public class ReportReadAccess {
    private final AuthorizationService authorization;
    private final WorkflowGrantResolver grants;
    private final AccountService accounts;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    public record Context(Access actor, LocalDate date, String timezone, String settingsId, String settingsRevision,
                          Map<String,Object> settings, Instant observedAt) {}
    public record Meta(String state, String businessDate, String timezone, String settingsId,
                       String settingsRevision, Instant observedAt, String definition) {}
    public record Page(Meta meta, Map<String,Object> summary, Map<String,List<Map<String,Object>>> breakdowns,
                       Map<String,List<Map<String,Object>>> options, List<Map<String,Object>> items,
                       long total, int page, int size, Map<String,String> availability) {}

    public Access live(Authentication authentication) {
        em.clear();
        var a=authorization.access(authentication.getName()).withoutSelfGrants();
        if(!(authentication.getDetails() instanceof TokenIdentity token) || !a.accountId().equals(token.accountId()))
            throw new UnauthorizedException("Phiên đăng nhập không hợp lệ.");
        try {
            if(!authentication.getName().equals(accounts.sessionForToken(token).username())) throw AuthorizationService.denied();
        } catch(org.springframework.security.core.userdetails.UsernameNotFoundException revoked) {
            throw new UnauthorizedException("Phiên đăng nhập đã hết hiệu lực.");
        }
        return a;
    }
    public Context open(Authentication authentication,String... permissions) {
        var a=live(authentication);require(a,permissions);
        // Shared reservations allow concurrent reports and exclude accepted IAM/Lifecycle/KPI writers.
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' order by id for share");
        if(a.employeeId()!=null) sql.queryForList("select id from employees where id=? for share",a.employeeId());
        sql.queryForList("select id from user_accounts where id=? for share",a.accountId());
        a=live(authentication);require(a,permissions);
        var day=calendar.lockBusinessDate(clock);
        if(!a.date().equals(day.date())) throw changed();
        var settings=settings(day.settingsId());
        return new Context(a,day.date(),day.timezone(),day.settingsId().toString(),settings.get("revision").toString(),settings,clock.instant());
    }
    public void require(Access actor,String... permissions) {
        for(String permission:permissions) if(!actor.has(permission)) throw AuthorizationService.denied();
    }
    public boolean visible(Context context,long employee,Collection<LocalDate> dates,String protectedPermission,String... permissions) {
        var a=context.actor();var all=new TreeSet<>(dates);all.add(context.date());
        var checks=all.stream().map(d->authorization.employeeAccess(a,employee,d)).toList();
        try {
            for(String permission:permissions) grants.proof(a,permission,checks);
            if(checks.stream().anyMatch(AuthorizationService.EmployeeAccess::protectedTarget)) grants.proof(a,protectedPermission,checks);
            return true;
        } catch(org.springframework.security.access.AccessDeniedException denied) { return false; }
    }
    public void close(Context context,Authentication authentication) {
        if(!context.actor().equals(live(authentication))) throw AuthorizationService.denied();
        var now=calendar.businessDateContext(clock);
        if(!context.date().equals(now.date()) || !context.timezone().equals(now.timezone())
                || !context.settingsId().equals(now.settingsId().toString()) || !context.settings().equals(settings(now.settingsId()))) throw changed();
    }
    private Map<String,Object> settings(long id) {
        return sql.queryForMap("select id,revision,version,business_timezone,effective_from,effective_to,approved_at from organization_settings where id=?",id);
    }
    public static ConflictException changed() { return new ConflictException("Nguồn hoặc ngày nghiệp vụ báo cáo đã thay đổi. Vui lòng tra cứu lại."); }
    public static void bounds(int page,int size) {
        if(page<0 || size<1 || size>100) throw new BusinessRuleException("Phân trang báo cáo không hợp lệ.");
    }
    public static <T> List<T> slice(List<T> rows,int page,int size) {
        bounds(page,size);long offset=(long)page*size;
        return offset>=rows.size()?List.of():List.copyOf(rows.subList((int)offset,(int)Math.min(offset+size,rows.size())));
    }
    public static Map<String,Object> row(Object... pairs) {
        var out=new LinkedHashMap<String,Object>();for(int n=0;n<pairs.length;n+=2)out.put((String)pairs[n],pairs[n+1]);return out;
    }
    public static Map<String,Object> counts(List<Map<String,Object>> rows,String key) {
        var out=new TreeMap<String,Object>();for(var row:rows)out.merge(Objects.toString(row.get(key),"UNASSIGNED"),1L,(a,b)->(Long)a+(Long)b);return out;
    }
    public static Meta meta(Context context,String definition) {
        return new Meta("AVAILABLE",context.date().toString(),context.timezone(),context.settingsId(),context.settingsRevision(),context.observedAt(),definition);
    }
}
