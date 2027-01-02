package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.performance.service.KPIBonusPayoutGateway;
import com.peoplebase.api.performance.service.KPIBonusPeriodVisibility;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

/** Target-cohort proof only. Capture/claims/posting remain in the existing native Payroll commands. */
@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class NativeKPIBonusPayoutGateway implements KPIBonusPayoutGateway {
    private final JdbcTemplate jdbc;
    private final PayrollPlanEligibilityService plans;
    private final KPIBonusPeriodVisibility visibility;
    private static final JsonMapper JSON=JsonMapper.builder().build();

    public List<Period> periods(long employee,long cycle,long review) {
        var actor=visibility.access(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication());
        return jdbc.query("select id,code,start_date,end_date,payout_target_date,status from payroll_periods where status='OPEN' and first_input_locked_at is null and not input_lock_history_unknown order by start_date,id",
                (rs,n)->new Period(rs.getLong(1),rs.getString(2),rs.getObject(3,LocalDate.class),rs.getObject(4,LocalDate.class),rs.getObject(5,LocalDate.class),rs.getString(6)))
                .stream().filter(p->visibility.visible(actor,employee,p)).map(p->proof(new Context(employee,cycle,review,p.code()),false))
                .filter(p->p.eligible() && !p.claimed() && !p.frozenDependency()).map(Proof::period).toList();
    }
    public Proof lockAndVerify(Context context) {
        if(TransactionSynchronizationManager.isCurrentTransactionReadOnly())throw stale();
        return proof(context,true);
    }
    private Proof proof(Context context,boolean lock) {
        if(context==null || context.employeeId()<=0 || context.cycleId()<=0 || context.reviewVersionId()<=0 || context.periodCode()==null)throw stale();
        // Caller has already reserved awards -> Owner -> Employee/Account -> Cycle/Review. Period is last.
        var rows=jdbc.query("select id,code,start_date,end_date,payout_target_date,status,first_input_locked_at,input_lock_history_unknown from payroll_periods where code=?"+(lock?" for share":""),
                (rs,n)->new PeriodRow(new Period(rs.getLong(1),rs.getString(2),rs.getObject(3,LocalDate.class),rs.getObject(4,LocalDate.class),rs.getObject(5,LocalDate.class),rs.getString(6)),rs.getObject(7,OffsetDateTime.class)==null?null:rs.getObject(7,OffsetDateTime.class).toInstant(),rs.getBoolean(8)),context.periodCode());
        if(rows.size()!=1)throw stale();var row=rows.getFirst();var period=row.period();
        if(period.start().getDayOfMonth()!=1 || !YearMonth.from(period.start()).atEndOfMonth().equals(period.end()) || period.payoutTarget()==null)throw stale();
        boolean review=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from performance_review_versions v join performance_reviews h on h.id=v.review_id and h.current_version_no=v.version_no where v.id=? and v.employee_id=? and v.cycle_id=? and v.status='LOCKED' and v.locked and v.outcome='SCORED')",Boolean.class,context.reviewVersionId(),context.employeeId(),context.cycleId()));
        var plan=plans.evaluate(period.id(),context.employeeId());var cohort=plans.candidates(period.id(),context.employeeId());
        boolean employed=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from employees e join employee_types t on t.id=e.employee_type_id where e.id=? and t.code='REGULAR' and e.status<>'RESIGNED' and (e.termination_date is null or e.termination_date>=?) and not exists(select from resignation_requests r join workflow_requests w on w.id=r.request_id where r.target_employee_id=e.id and w.status in ('APPROVED','COMPLETED') and r.approved_last_working_date<?))",Boolean.class,context.employeeId(),period.payoutTarget(),period.payoutTarget()));
        var claims=jdbc.queryForList("select c.period_id,c.item_id,c.source_reference_id,c.bonus_award_id from payroll_earning_claims c join kpi_bonus_awards a on a.id=c.bonus_award_id where a.employee_id=? and a.cycle_id=? order by c.period_id,c.item_id",context.employeeId(),context.cycleId());
        var frozen=jdbc.queryForList("select r.id,r.snapshot_id,r.bonus_proposal_id from payroll_source_references r join kpi_bonus_proposals p on p.id=r.bonus_proposal_id join kpi_bonus_awards a on a.id=p.award_id where a.employee_id=? and a.cycle_id=? order by r.id",context.employeeId(),context.cycleId());
        boolean snapshot=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_source_snapshots where period_id=?) or exists(select from payroll_runs where period_id=?) or exists(select from payroll_correction_openings where period_id=?)",Boolean.class,period.id(),period.id(),period.id()));
        boolean eligible=review && employed && "OPEN".equals(period.status()) && row.first()==null && !row.unknown()
                && PayrollKpiBonusEligibilityService.populationBlockers(plan).isEmpty() && plans.acceptsInput(period.id(),context.employeeId());
        var basis=new LinkedHashMap<String,Object>();basis.put("format","INT05_NATIVE_PAYOUT_V1");basis.put("context",context);basis.put("period",row);
        basis.put("cohort",cohort);basis.put("claims",claims);basis.put("frozen",frozen);basis.put("hasSnapshotOrRun",snapshot);basis.put("eligible",eligible);
        return new Proof(context,period,row.first(),row.unknown(),eligible,!claims.isEmpty(),snapshot || !frozen.isEmpty(),period.start().datesUntil(period.end().plusDays(1)).toList(),"native-payout:1:"+period.id(),hash(basis));
    }
    private record PeriodRow(Period period,Instant first,boolean unknown) {}
    private static String hash(Object value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static ConflictException stale(){return new ConflictException("Native payout period/cohort proof is unavailable or inconsistent.");}
}
