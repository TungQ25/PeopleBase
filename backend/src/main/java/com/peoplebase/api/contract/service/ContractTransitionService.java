package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.contract.dto.ContractDraft.Decision;
import com.peoplebase.api.contract.dto.ContractPage.Finalized;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.contract.repository.ContractRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.peoplebase.api.contract.service.ContractActivationPolicy.ACTIVATE;

/** Manual clock-driven transitions. Expire remains closed pending its Payroll contract. */
@Service
@RequiredArgsConstructor
public class ContractTransitionService {
    private final ContractCommandGuard guard;
    private final ContractQuery queries;
    private final ContractRepository contracts;
    private final ContractHistory history;
    private final JdbcTemplate sql;
    private final EntityManager em;

    @Transactional
    public Finalized activate(Authentication session,long id,Decision input) {
        var username=session.getName();
        var initial=guard.access(username,ACTIVATE);
        queries.detail(username,id);
        long employee=sql.queryForObject("select employee_id from contracts where id=?",Long.class,id);
        var actor=guard.lock(username,initial,employee,id,ACTIVATE);
        guard.checkSession(session,actor);
        var offer=queries.detail(username,id).activation();
        if (offer!=null && offer.blocker()!=null) throw new ConflictException(offer.blocker());
        var row=contracts.findById(id).orElseThrow(ContractTransitionService::stale);
        if (offer==null || offer.version()==null || offer.version()!=input.version()
                || !actor.date().equals(offer.businessDate()) || row.getEmployee().getId()!=employee) throw stale();
        long cursor=history.lastEvent(id);
        guard.recheck(username,actor,ACTIVATE);
        row.setUpdatedBy(em.getReference(UserAccount.class,actor.accountId()));
        row.setStatus(ContractStatus.ACTIVE);
        try {
            contracts.saveAndFlush(row);
        } catch (OptimisticLockingFailureException | DataIntegrityViolationException conflict) {
            throw stale();
        }
        history.verify(row,cursor,actor.accountId(),input.version(),ContractStatus.PENDING_EFFECTIVE,"ACTIVATE",null);
        history.attachTransitionReason(row,cursor,actor.accountId(),input.reason());
        guard.checkSession(session,actor);
        guard.recheck(username,actor,ACTIVATE);
        return new Finalized(id,row.getVersion(),row.getStatus());
    }

    private static ConflictException stale() {
        return new ConflictException("Hợp đồng hoặc điều kiện kích hoạt đã thay đổi. Vui lòng tải lại.");
    }
}
