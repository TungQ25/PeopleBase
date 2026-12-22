package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.dto.ContractPage.Finalization;
import com.peoplebase.api.contract.dto.ContractPage.Renewal;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.contract.enums.ContractType;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
@RequiredArgsConstructor
class ContractFinalizationPolicy {
    static final String FINALIZE = "contract.finalize";
    private final EntityManager em;
    private final JdbcTemplate sql;

    static boolean authorized(Access actor) {
        // AuthorizationService only retains HR_MANAGER bound to the actor's current HR Head appointment.
        return actor.hasOrganization("contract.view") && actor.hasOrganization(FINALIZE)
                && (actor.owner() || actor.roles().contains(AuthorizationService.HR_MANAGER));
    }

    // Shared by the read-only preview and the command after acquiring the employee and source locks.
    Finalization preview(Contract draft, Renewal renewal, LocalDate today) {
        String blocker = blocker(draft, renewal, today);
        if (blocker != null) return new Finalization(null, null, today, blocker);
        ContractStatus status = today.isBefore(draft.getStartDate()) ? ContractStatus.PENDING_EFFECTIVE
                : draft.getEndDate() != null && today.isAfter(draft.getEndDate()) ? ContractStatus.EXPIRED
                : ContractStatus.ACTIVE;
        return new Finalization(draft.getVersion(), status, today, null);
    }

    private String blocker(Contract draft, Renewal renewal, LocalDate today) {
        var start = draft.getStartDate();
        var end = draft.getEndDate();
        var employee = draft.getEmployee();
        String code = draft.getContractCode();
        if (draft.getStatus() != ContractStatus.DRAFT || draft.getFinalizedAt() != null
                || draft.getFinalizedBy() != null || !originalDraft(draft.getId())) {
            return "Không đủ chứng cứ về lịch sử bản nháp để chốt.";
        }
        if (draft.getSignedDate() == null) return "Bổ sung ngày ký trước khi chốt hợp đồng.";
        if (draft.getSignedDate().isAfter(today)) return "Ngày ký không được sau ngày nghiệp vụ.";
        if (code == null || code.isBlank() || !code.equals(code.strip()) || code.codePointCount(0, code.length()) > 50
                || start == null || draft.getContractType() == null
                || (draft.getContractType() == ContractType.INDEFINITE_TERM) != (end == null)
                || end != null && end.isBefore(start)) return "Kiểm tra lại số hợp đồng, loại và thời hạn.";
        if (draft.getPreviousContract() != null && (renewal == null || start.isBefore(renewal.suggestedStart()))) {
            return "Không thể xác minh hợp đồng nguồn và thời hạn gia hạn.";
        }
        if (employee.getActualJoinDate() == null || employee.getActualJoinDate().isAfter(today)
                || employee.getTerminationDate() != null || !eligible(employee, start, end, today)) {
            return "Kiểm tra tình trạng nhận việc và thời hạn làm việc đã duyệt.";
        }
        if (Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from contracts where employee_id=? and id<>?
                    and effective_period && daterange(?,?,'[]'))
                """, Boolean.class, employee.getId(), draft.getId(), start, end))) {
            return "Thời hạn trùng với hợp đồng đã chốt, tính cả ngày đầu và ngày cuối.";
        }
        if (payrollUsed(draft)) return "Thời hạn liên quan đến nguồn lương đã sử dụng hoặc kỳ đã khóa. Cần đối soát trước khi chốt.";
        return null;
    }

    private boolean originalDraft(long id) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from contracts c join audit_logs a on a.entity_type='Contract' and a.entity_id=c.id
                    where c.id=? and a.actor_id is not null and a.before_data is null and a.after_data->>'status'='DRAFT'
                    and a.after_data->>'employee_id'=c.employee_id::text
                    and a.action=case when c.previous_contract_id is null then 'CREATE' else 'RENEW' end
                    and (a.after_data->>'previous_contract_id') is not distinct from c.previous_contract_id::text)
                and not exists(select from audit_logs where entity_type='Contract' and entity_id=? and action='FINALIZE')
                and not exists(select from contracts where previous_contract_id=?)
                """, Boolean.class, id, id, id));
    }

    private boolean eligible(Employee employee, LocalDate start, LocalDate end, LocalDate today) {
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Long.class);
        var e = query.from(Employee.class);
        query.select(e.get("id")).where(cb.equal(e, employee),
                e.get("status").in(EmployeeStatus.ACTIVE, EmployeeStatus.TEMPORARILY_INACTIVE),
                ContractDraftPolicy.eligiblePeriod(cb, query, e, start, end));
        if (em.createQuery(query).getSingleResultOrNull() == null) return false;
        // A new EXPIRED row at a past LWD would itself satisfy ResignationApplication.sources.
        return end == null || !end.isBefore(today) || !Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from resignation_requests r join workflow_requests w on w.id=r.request_id
                    where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                    and r.approved_last_working_date=?)
                """, Boolean.class, employee.getId(), end));
    }

    private boolean payrollUsed(Contract draft) {
        // PayrollContractStore resolves by period even when no typed reference to this draft exists.
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from payroll_periods p where p.period_span && daterange(?,?,'[]')
                    and (p.status<>'OPEN' or p.input_lock_history_unknown or p.first_input_locked_at is not null
                        or exists(select from payroll_source_snapshots s where s.period_id=p.id)))
                or exists(select from compensation_assignments where contract_id=?)
                or exists(select from payroll_source_references where contract_id=?)
                """, Boolean.class, draft.getStartDate(), draft.getEndDate(), draft.getId(), draft.getId()));
    }
}
