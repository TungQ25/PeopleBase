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

/** Manual clock-driven transitions. Frozen Payroll requires native capture attestations and atomic expiry evidence. */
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
        return transition(session,id,input,false);
    }

    @Transactional
    public Finalized expire(Authentication session,long id,Decision input) {
        return transition(session,id,input,true);
    }

    private Finalized transition(Authentication session,long id,Decision input,boolean expire) {
        String permission=expire?ContractExpirationPolicy.EXPIRE:ACTIVATE;
        var username=session.getName();
        var initial=guard.access(username,permission);
        queries.detail(username,id);
        long employee=sql.queryForObject("select employee_id from contracts where id=?",Long.class,id);
        var actor=guard.lock(username,initial,employee,id,permission);
        guard.checkSession(session,actor);
        var detail=queries.detail(username,id);
        var activation=detail.activation();
        var expiration=detail.expiration();
        Long offered=expire?(expiration==null?null:expiration.version()):(activation==null?null:activation.version());
        String blocker=expire?(expiration==null?null:expiration.blocker()):(activation==null?null:activation.blocker());
        var day=expire?(expiration==null?null:expiration.businessDate()):(activation==null?null:activation.businessDate());
        if (blocker!=null) throw new ConflictException(blocker);
        var row=contracts.findById(id).orElseThrow(ContractTransitionService::stale);
        if (offered==null || offered!=input.version()
                || !actor.date().equals(day) || row.getEmployee().getId()!=employee) throw stale();
        long cursor=history.lastEvent(id);
        guard.recheck(username,actor,permission);
        row.setUpdatedBy(em.getReference(UserAccount.class,actor.accountId()));
        row.setStatus(expire?ContractStatus.EXPIRED:ContractStatus.ACTIVE);
        try {
            contracts.saveAndFlush(row);
        } catch (OptimisticLockingFailureException | DataIntegrityViolationException conflict) {
            throw stale();
        }
        history.verify(row,cursor,actor.accountId(),input.version(),expire?ContractStatus.ACTIVE:ContractStatus.PENDING_EFFECTIVE,
                expire?"EXPIRE":"ACTIVATE",null);
        if (expire) history.attachExpirationReason(row.getId(),cursor,actor.accountId(),input.reason());
        else history.attachTransitionReason(row,cursor,actor.accountId(),input.reason());
        guard.checkSession(session,actor);
        guard.recheck(username,actor,permission);
        return new Finalized(id,row.getVersion(),row.getStatus());
    }

    private static ConflictException stale() {
        return new ConflictException("Hợp đồng hoặc điều kiện chuyển trạng thái đã thay đổi. Vui lòng tải lại.");
    }
}
