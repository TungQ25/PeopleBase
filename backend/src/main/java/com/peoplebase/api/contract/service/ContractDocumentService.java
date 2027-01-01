package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.contract.document.ContractDocumentScanner;
import com.peoplebase.api.contract.document.ContractDocumentStorage;
import com.peoplebase.api.contract.dto.ContractDocument;
import com.peoplebase.api.contract.entity.Contract;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ContractDocumentService {
    static final String DOWNLOAD = "contract.download_file", UPLOAD = "contract.upload_file";
    public static final int MAX_BYTES = 1024 * 1024;
    private final ContractCommandGuard guard;
    private final ContractQuery queries;
    private final AuthorizationService auth;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final ObjectProvider<ContractDocumentStorage> stores;
    private final ObjectProvider<ContractDocumentScanner> scanners;

    private record Head(Long id, String key, String hash, String type, long size, java.time.Instant time) {}
    private static boolean writable(Contract c) {
        return Set.of("DRAFT", "PENDING_EFFECTIVE", "ACTIVE").contains(c.getStatus().name());
    }

    private Contract target(Authentication session, long id, Access actor, String permission) {
        // H03 owns anti-self and protection at both today and the original start date.
        queries.detail(session.getName(), id);
        var c = em.find(Contract.class, id);
        if (!actor.owner()) {
            var cb = em.getCriteriaBuilder();
            var q = cb.createQuery(Long.class);
            var e = q.from(com.peoplebase.api.employee.entity.Employee.class);
            q.select(e.get("id")).where(cb.equal(e.get("id"), c.getEmployee().getId()),
                    auth.employeeScope(actor, permission, null).toPredicate(e, q, cb));
            if (em.createQuery(q).getSingleResultOrNull() == null) throw missing();
        }
        guard.checkSession(session, actor);
        return c;
    }

    private Head head(long id) {
        var rows = sql.query("""
                select d.id,a.storage_key,a.sha256,a.content_type,a.byte_size,a.uploaded_at
                from contract_documents d join document_assets a on a.id=d.asset_id
                where d.contract_id=? and not exists(select from contract_documents n where n.supersedes_id=d.id)
                """, (r,n) -> new Head(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getLong(5),
                    r.getTimestamp(6).toInstant()), id);
        if (rows.size() > 1) throw stale();
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Transactional
    public ContractDocument metadata(Authentication session, long id) {
        var actor = guard.access(session.getName(), DOWNLOAD);
        var c = target(session,id,actor,DOWNLOAD);
        actor = guard.lock(session.getName(),actor,c.getEmployee().getId(),id,DOWNLOAD);
        c = target(session,id,actor,DOWNLOAD);
        var h = head(id);
        return new ContractDocument(h == null ? null : new ContractDocument.Current(h.id.toString(),h.type,h.size,h.time),
                ready(), actor.hasOrganization(UPLOAD) && writable(c));
    }

    @Transactional
    public byte[] download(Authentication session, long id) {
        var actor = guard.access(session.getName(), DOWNLOAD);
        var c = target(session,id,actor,DOWNLOAD);
        actor = guard.lock(session.getName(),actor,c.getEmployee().getId(),id,DOWNLOAD);
        target(session,id,actor,DOWNLOAD);
        requireReady();
        var h = head(id);
        if (h == null) throw missing();
        if (!"application/pdf".equals(h.type) || h.size <= 0 || h.size > MAX_BYTES) throw unavailable();
        byte[] bytes = stores.getObject().read(h.key,MAX_BYTES);
        if (bytes == null || bytes.length != h.size || !digest(bytes).equalsIgnoreCase(h.hash)) throw unavailable();
        inspect(bytes);
        guard.recheck(session.getName(),actor,DOWNLOAD);
        guard.checkSession(session,actor);
        return bytes;
    }

    @Transactional
    public void upload(Authentication session, long id, MultipartFile file, String expected) {
        var actor = guard.access(session.getName(),UPLOAD);
        var c = target(session,id,actor,UPLOAD);
        if (!writable(c)) throw stale();
        // A caller without metadata authority must not probe a head using guessed preconditions.
        if (expected != null && !actor.hasOrganization(DOWNLOAD)) throw AuthorizationService.denied();
        var observed = head(id);
        Long originalHead = observed == null ? null : observed.id;
        if (expected != null && !expected.matches("none|[1-9][0-9]{0,18}")) {
            throw new BusinessRuleException("Phiên bản tài liệu không hợp lệ.");
        }
        if (expected != null && !expected.equals(originalHead == null ? "none" : originalHead.toString())) throw stale();
        long version = c.getVersion(), employee = c.getEmployee().getId();
        requireReady();
        byte[] bytes = read(file);
        inspect(bytes);
        actor = guard.lock(session.getName(),actor,employee,id,UPLOAD);
        c = target(session,id,actor,UPLOAD);
        if (expected != null && !actor.hasOrganization(DOWNLOAD)) throw AuthorizationService.denied();
        var current = head(id);
        if (!writable(c) || c.getVersion() != version || !Objects.equals(originalHead,current == null ? null : current.id)) throw stale();
        requireReady();
        var store = stores.getObject();
        String key = store.writeImmutable(bytes.clone(),digest(bytes));
        if (key == null || key.isBlank() || key.length() > 500) throw unavailable();
        if (!Long.valueOf(0).equals(sql.queryForObject("select count(*) from document_assets where storage_key=?",Long.class,key))) throw unavailable();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                // UNKNOWN retains the object for adapter reconciliation; never guess at commit outcome.
                if (status == STATUS_ROLLED_BACK) store.discardUnreferenced(key);
            }
        });
        byte[] written = store.read(key,MAX_BYTES);
        if (written == null || !MessageDigest.isEqual(bytes,written)) throw unavailable();
        Long asset = sql.queryForObject("""
                insert into document_assets(created_by_id,storage_key,sha256,content_type,byte_size,classification,
                    uploaded_by_id,uploaded_at) values(?,?,?,'application/pdf',?,'CONFIDENTIAL',?,current_timestamp) returning id
                """,Long.class,actor.accountId(),key,digest(bytes),bytes.length,actor.accountId());
        Long document = sql.queryForObject("""
                insert into contract_documents(contract_id,asset_id,supersedes_id,created_by_id)
                values(?,?,?,?) returning id
                """,Long.class,id,asset,originalHead,actor.accountId());
        Long events = sql.queryForObject("""
                select count(*) from audit_logs where entity_type='Contract' and entity_id=? and actor_id=?
                and action=? and after_data=jsonb_build_object('document_id',?::bigint,'asset_id',?::bigint)
                """,Long.class,id,actor.accountId(),originalHead == null ? "UPLOAD_FILE" : "REPLACE_FILE",document,asset);
        if (!Long.valueOf(1).equals(events)) throw stale();
        guard.recheck(session.getName(),actor,UPLOAD);
        guard.checkSession(session,actor);
        // No Contract entity write or manual audit: V6 owns the one document event.
    }

    private boolean ready() {
        var store=stores.getIfUnique(); var scanner=scanners.getIfUnique();
        return store != null && scanner != null && store.ready() && scanner.ready();
    }
    private void requireReady() { if (!ready()) throw unavailable(); }
    private void inspect(byte[] content) {
        var report = scanners.getObject().inspect(content.clone());
        if (report == null || report.verdict() == ContractDocumentScanner.Verdict.UNAVAILABLE) throw unavailable();
        if (report.verdict() != ContractDocumentScanner.Verdict.CLEAN) throw new BusinessRuleException("Tệp không đạt kiểm tra an toàn.");
        if (!digest(content).equals(report.sha256()) || report.policyVersion() == null || report.policyVersion().isBlank()) throw unavailable();
    }
    private byte[] read(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES
                || !"application/pdf".equals(file.getContentType()) || file.getOriginalFilename() == null
                || !file.getOriginalFilename().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            throw new BusinessRuleException("Chọn tệp PDF không rỗng, tối đa 1 MiB.");
        }
        try (var input=file.getInputStream()) {
            byte[] b=input.readNBytes(MAX_BYTES+1);
            String start=new String(b,0,Math.min(8,b.length),StandardCharsets.US_ASCII);
            String end=new String(b,Math.max(0,b.length-1024),Math.min(1024,b.length),StandardCharsets.US_ASCII).stripTrailing();
            if (b.length != file.getSize() || b.length > MAX_BYTES || !start.startsWith("%PDF-") || !end.endsWith("%%EOF")) {
                throw new BusinessRuleException("Nội dung tệp PDF không hợp lệ.");
            }
            return b;
        } catch(IOException failure) { throw new BusinessRuleException("Không đọc được tệp tải lên."); }
    }
    static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static ConflictException stale() { return new ConflictException("Hợp đồng hoặc tài liệu đã thay đổi. Vui lòng tải lại trước khi gửi."); }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Không tìm thấy tài liệu trong phạm vi được xem."); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Dịch vụ tài liệu chưa sẵn sàng."); }
}
