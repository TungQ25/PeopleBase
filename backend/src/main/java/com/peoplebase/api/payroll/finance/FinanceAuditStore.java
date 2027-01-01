package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

/** Finance command replay and immutable V6 lineage, enlisted in the native write transaction.
 * No raw request, destination, recipient token, asset storage key or external evidence body is logged.
 * Hashes bind requests/proofs; this store does not itself establish source/evidence authority.
 */
@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceAuditStore {
    private static final String ENTITY="PayrollFinance";
    private final FinanceStore store;
    private final PayrollRunStore runStore;

    record Command(String action,long payslipId,long actorId,String requestKey,String requestDigest) {}
    record Grant(String action,String source,String scope,Long grantId,Long roleId,Long assignmentId) {}
    record Stamp(String version,String digest) {}
    record Trail(String beforeVersion,String afterVersion,List<String> recordIds,List<String> relatedRecordIds,
        String resultState,Stamp source,Stamp evidence,Stamp operationalAuthority,List<Grant> grants,
        LocalDate businessDate,String businessTimezone,String timezoneRevision,Map<String,String> facts) {
        Trail(String beforeVersion,String afterVersion,List<String> recordIds,List<String> relatedRecordIds,
                String resultState,Stamp source,Stamp evidence,Stamp operationalAuthority,List<Grant> grants,
                LocalDate businessDate,String businessTimezone,String timezoneRevision){
            this(beforeVersion,afterVersion,recordIds,relatedRecordIds,resultState,source,evidence,operationalAuthority,
                grants,businessDate,businessTimezone,timezoneRevision,Map.of());
        }
        Trail {
            recordIds=recordIds==null?null:List.copyOf(recordIds);
            relatedRecordIds=relatedRecordIds==null?null:List.copyOf(relatedRecordIds);
            grants=grants==null?null:List.copyOf(grants);
            facts=facts==null?Map.of():Map.copyOf(facts);
        }
    }
    record Receipt(long auditId,Command command,Trail trail) {}

    String requestDigest(Object strictRequest) {
        return store.jdbc().queryForObject("select encode(sha256(convert_to(cast(? as jsonb)::text,'UTF8')),'hex')",
            String.class,store.json().writeValueAsString(strictRequest));
    }

    Receipt replay(Command command) {
        validate(command);
        // Same first reservation as PayrollRunStore; global request-key lookup and append are serialized.
        runStore.reserve();
        var row=store.optional("""
            select id,action,entity_id,actor_id,after_data::text as data from audit_logs
            where entity_type=? and after_data->'command'->>'requestKey'=? order by id limit 1
            """,ENTITY,command.requestKey());
        if(row==null)return null;
        var receipt=store.json().readValue((String)row.get("data"),Receipt.class);
        if(!command.equals(receipt.command()) || !command.action().equals(row.get("action"))
                ||store.number(row,"entity_id")!=command.payslipId()||store.number(row,"actor_id")!=command.actorId()
                ||store.number(row,"id")!=receipt.auditId())
            throw new ConflictException("Mã lệnh đã dùng cho nội dung, đối tượng hoặc người thực hiện khác.");
        return receipt;
    }

    Receipt append(Command command,Trail trail,String reason,Instant recordedAt) {
        return append(command,ignored->trail,reason,recordedAt);
    }
    Receipt append(Command command,java.util.function.LongFunction<Trail> factory,String reason,Instant recordedAt) {
        if(replay(command)!=null)throw new ConflictException("Lệnh đã có kết quả; cần trả đúng receipt đã ghi.");
        long id=store.jdbc().queryForObject("select nextval(pg_get_serial_sequence('audit_logs','id'))",Long.class);
        var trail=factory.apply(id);
        if(FinanceRules.blank(reason)||reason.length()>2000||recordedAt==null||trail==null
                ||trail.recordIds()==null||trail.relatedRecordIds()==null||trail.grants()==null)
            throw new BusinessRuleException("Audit cần lý do và lineage đầy đủ của lệnh.");
        var receipt=new Receipt(id,command,trail);
        int written=store.jdbc().update("""
            insert into audit_logs(id,entity_type,entity_id,action,actor_id,actor_username,after_data,reason,occurred_at)
            select ?,?,?,?,?,a.username,cast(? as jsonb),?,? from user_accounts a where a.id=?
            """,id,ENTITY,command.payslipId(),command.action(),command.actorId(),store.json().writeValueAsString(receipt),
            reason,Timestamp.valueOf(LocalDateTime.ofInstant(recordedAt,ZoneOffset.UTC)),command.actorId());
        if(written!=1)throw new ConflictException("Tài khoản thực hiện không còn tồn tại; không được ghi thiếu audit.");
        return receipt;
    }

    private void validate(Command command) {
        if(command==null||command.payslipId()<=0||command.actorId()<=0||FinanceRules.blank(command.action())
                ||!command.action().matches("PAYROLL_FINANCE_[A-Z_]{1,220}")
                ||FinanceRules.blank(command.requestKey())||command.requestKey().length()>100
                ||command.requestDigest()==null||!command.requestDigest().matches("[a-f0-9]{64}"))
            throw new BusinessRuleException("Thiếu định danh hoặc fingerprint hợp lệ của lệnh Finance.");
    }
}
