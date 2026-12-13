package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.Current;
import com.peoplebase.api.payroll.repository.PayrollSnapshotStore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PayrollSnapshotSealService {
    private final PayrollInputSnapshotService inputs;
    private final PayrollSnapshotStore store;
    private final PayrollFoundation payroll;
    private final PayrollInputLockFoundation locks;

    // Stable source order from the resolvers. Never hash caller identity, lock time or generated row IDs.
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();

    private record Manifest(int format, String periodCode, LocalDate start, LocalDate end,
                            PayrollEmployeeSnapshotService.Policy policy,
                            List<PayrollEmployeeSnapshotService.Day> employees,
                            List<PayrollWorkCreditSnapshotService.Employee> work, List<Current> inputs,
                            List<PayrollInputSnapshotService.Overtime> overtime,
                            List<PayrollInputSnapshotService.Bonus> bonuses) {}

    public record Sealed(long snapshotId, int version, Instant sealedAt, String fingerprint) {}

    // Internal step only. V44 rejects COMMIT unless the caller links the seal in the same transaction.
    public Sealed seal(long periodId, String username, String reason) {
        var prepared = inputs.prepare(periodId, username);
        var employees = prepared.work().employees();
        var check = employees.check();
        check.requireReady();
        var context = check.authority().context();
        var period = context.period();
        if (!check.report().checkedSourcesReady() || !check.blockers().isEmpty()
                || !context.equals(locks.begin(username, periodId, PayrollInputLockFoundation.Action.LOCK)))
            throw new ConflictException("Nguồn hoặc quyền khóa kỳ lương đã thay đổi.");
        var manifest = new Manifest(1, period.code(), period.start(), period.end(), employees.policy(),
                employees.days(), prepared.work().work(), prepared.inputs(), prepared.overtime(), prepared.bonuses());
        var payload = JSON.writeValueAsBytes(manifest);
        var header = store.create(employees.policy(), context.actorId(), period.firstLockedAt() != null);
        var seal = store.persist(header, prepared, payload, context.actorId());
        payroll.recordAudit(context.actorId(), "PAYROLL_SNAPSHOT_SEAL", "PayrollSourceSnapshot", header.id(),
                reason, Map.of(), Map.of("periodId", Long.toString(periodId), "version", Integer.toString(header.version()),
                        "fingerprint", seal.fingerprint(), "permission", context.action().permission,
                        "grant", context.grant().toString()));
        return new Sealed(header.id(), header.version(), seal.at(), seal.fingerprint());
    }
}
