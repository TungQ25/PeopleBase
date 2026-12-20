package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollIssueDtos.*;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollIssueService {
    private final PayrollRunFoundation access;
    private final PayrollRunStore runs;
    private final PayrollIssueStore issues;
    private final PayrollCommandStore commands;
    private final PayrollFoundation payroll;
    private final PayrollPolicyDecision decisions;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final com.peoplebase.api.employee.service.EmployeeIdentityService calendar;

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public History list(@Positive long period,Long before,int limit,State state,Gate gate,String username) {
        if(limit<1 || limit>100 || before!=null && before<1) throw new BusinessRuleException("Con trỏ hoặc giới hạn không hợp lệ.");
        authorize(period,username,Action.VIEW,false);
        var header=runs.period(period,false);
        var rows=issues.list(period,null,before,limit+1,state,gate);
        var result=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        return new History(period,result,rows.size()>limit ? result.getLast().id() : null,header.status(),header.currentRunId());
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail detail(@Positive long period,@Positive long id,String username) {
        authorize(period,username,Action.VIEW,false);
        var issue=issues.issue(period,id,false);
        var source=issue.sourceReferenceId()==null && issue.runId()==null ? null
                : issues.source(period,issue.sourceReferenceId(),issue.runId());
        return new Detail(period,issue,issues.events(id),source);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Issue create(@Positive long period,@NotNull @Valid Create input,String username) {
        long actor=authorize(period,username,Action.RESOLVE,true);
        var replay=commands.replay(input.requestKey(),period,actor,"ISSUE_CREATE",input,Issue.class);
        if(replay.isPresent()) return replay.get();
        editable(period);
        if(input.code().system) throw new BusinessRuleException("Mã vấn đề này chỉ được sinh từ nguồn hoặc kết quả Run.");
        if(input.employeeId()!=null) access.authorizeEmployee(username,period,input.employeeId(),Action.RESOLVE);
        if(input.runId()!=null && !Objects.equals(runs.period(period,false).currentRunId(),input.runId()))
            throw new ConflictException("Chỉ gắn vấn đề vào Run hiện hành.");
        if(input.sourceReferenceId()!=null && !issues.matchesSource(period,input.sourceReferenceId(),input.employeeId(),input.runId()))
            throw new BusinessRuleException("Tham chiếu nguồn không thuộc kỳ, nhân viên hoặc phiên tính đã chọn.");
        long id=issues.insert(period,input.runId(),input.employeeId(),input.code(),input.details().strip(),input.sourceReferenceId(),actor);
        issues.event(id,"OPEN",actor,input.reason().strip(),null);
        audit(actor,id,"OPEN",input.reason(),input.code().name());
        var result=issues.issue(period,id,false);
        commands.record(input.requestKey(),period,actor,"ISSUE_CREATE",input,result);
        return result;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Issue resolve(@Positive long period,@Positive long id,@NotNull @Valid Resolve input,boolean waive,String username) {
        String operation=waive?"ISSUE_WAIVE":"ISSUE_RESOLVE";
        long actor=authorize(period,username,waive?Action.WAIVE:Action.RESOLVE,true);
        var replay=commands.replay(input.requestKey(),period,actor,operation,input,Issue.class);
        if(replay.isPresent()) {
            if(replay.get().id()!=id) throw new ConflictException("Mã yêu cầu thuộc vấn đề khác.");
            return replay.get();
        }
        editable(period);
        var issue=issues.issue(period,id,true);
        if(!"OPEN".equals(issue.state()) || "LEGACY".equals(issue.origin())) throw new ConflictException("Vấn đề đã xử lý hoặc cần đối soát lịch sử.");
        Long policy=null;
        var business=calendar.lockBusinessDate(clock);
        if(waive) {
            if(!"REVIEW_NOTE".equals(issue.code()) || !"WARNING".equals(issue.stage())
                    || (policy=issues.waiverPolicy(business.date()))==null)
                throw new ConflictException("Không có chính sách cho phép miễn trừ loại vấn đề này.");
            evidence(input.evidenceAssetId(),actor);
        } else if("ZERO_NET_REVIEW_REQUIRED".equals(issue.code())) {
            access.authorize(username,runs.period(period,false),Action.REVIEW);
            if(issue.runId()==null || count("select count(*) from payroll_payslips where run_id=? and employee_id=? and net_amount=0",
                    issue.runId(),issue.employeeId())!=1) throw new ConflictException("Nguồn phiếu lương số dư 0 không khớp.");
        } else if(!Set.of("REVIEW_NOTE","PAYMENT_REVIEW_REQUIRED").contains(issue.code())) {
            throw new ConflictException("Vấn đề nguồn hoặc quyền duyệt phải được xác minh tự động, không được đóng thủ công.");
        } else if("PAYMENT_REVIEW_REQUIRED".equals(issue.code())) evidence(input.evidenceAssetId(),actor);
        issues.resolve(id,actor,input.reason().strip(),input.evidenceAssetId(),policy,
                waive?business.date():null);
        issues.event(id,waive?"WAIVE":"RESOLVE",actor,input.reason().strip(),input.evidenceAssetId());
        audit(actor,id,waive?"WAIVE":"RESOLVE",input.reason(),issue.code());
        var result=issues.issue(period,id,false);
        commands.record(input.requestKey(),period,actor,operation,input,result);
        return result;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Policy> policies(String username) { payroll.viewConfiguration(username); return issues.policies(); }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Policy register(@NotNull @Valid PolicyRegister input,String username) {
        var authority=payroll.lockCommand(username,PayrollFoundation.Command.MANAGE_POLICY);
        var now=decisions.validate(authority.actorId(),input.decisionAssetId(),input.effectiveFrom(),input.effectiveTo(),input.expectedLastVersion(),
                ()->issues.policies().stream().mapToInt(Policy::version).max().orElse(0));
        long id=jdbc.queryForObject("""
                insert into payroll_issue_waiver_policies(version_no,code,effective_period,decision_asset_id,approved_by_id,approved_at)
                values (?,'REVIEW_NOTE',daterange(?,?,'[)'),?,?,?) returning id
                """,Long.class,input.expectedLastVersion()+1,input.effectiveFrom(),input.effectiveTo(),input.decisionAssetId(),
                authority.actorId(),java.sql.Timestamp.from(now.checkedAt()));
        payroll.recordAudit(authority.actorId(),"PAYROLL_ISSUE_WAIVER_POLICY","PayrollIssueWaiverPolicy",id,input.reason(),Map.of(),
                Map.of("permission",PayrollFoundation.Command.MANAGE_POLICY.permission,"code","REVIEW_NOTE"));
        return issues.policies().stream().filter(p->p.id()==id).findFirst().orElseThrow();
    }
    private long authorize(long period,String username,Action action,boolean write) {
        long actor=access.begin(username,action,write);
        var header=runs.period(period,write);
        access.authorize(username,header,action); return actor;
    }
    private void editable(long period) {
        if(Set.of("APPROVED","CLOSED").contains(runs.period(period,false).status())) throw new ConflictException("Kỳ lương đã duyệt, không xử lý issue qua lệnh trước duyệt.");
    }
    private void evidence(Long id,long actor) {
        if(id==null || !decisions.lockDecision(id,actor,clock.instant())) throw new BusinessRuleException("Cần chứng từ PAYROLL_DECISION hợp lệ của người xử lý.");
    }
    private long count(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    private void audit(long actor,long issue,String action,String reason,String code) {
        payroll.recordAudit(actor,"PAYROLL_ISSUE_"+action,"PayrollIssue",issue,reason,Map.of(),Map.of("code",code));
    }
}
