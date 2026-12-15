package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.*;
import com.peoplebase.api.payroll.repository.PayrollImportStore;
import com.peoplebase.api.payroll.service.PayrollInputFoundation.Action;
import com.peoplebase.api.payroll.service.PayrollWorkbook.RowData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@org.springframework.validation.annotation.Validated
public class PayrollImportService {
    private final AuthorizationService auth;
    private final PayrollInputFoundation access;
    private final PayrollInputValidation validation;
    private final PayrollImportStore store;
    private final PayrollWorkbook workbook;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ImportResult importDeductions(long period, @NotNull @Valid ImportRequest input, String username) {
        var actor = auth.access(username);
        if (!actor.has(Action.IMPORT.permission)) throw AuthorizationService.denied();
        if (period <= 0) throw new BusinessRuleException("Kỳ lương không hợp lệ.");
        String note = PayrollInputValidation.source(input.sourceNote());
        String key = PayrollInputValidation.source(input.idempotencyKey());
        var asset = store.asset(input.fileAssetId(), actor.accountId(), clock.instant())
                .orElseThrow(AuthorizationService::denied);
        var rows = workbook.read(asset.key(), asset.size(), asset.digest());
        var counts = new HashMap<String, Integer>();
        for (var row : rows)
            if (row.code().matches("[A-Z0-9_-]{1,30}")) counts.merge(row.code(), 1, Integer::sum);
        var ids = store.employees(counts.keySet());
        if (ids.isEmpty()) return new ImportResult(period, null, List.of(),
                rows.stream().map(r -> new RowError(r.row(), "INVALID_EMPLOYEE_CODE")).toList());

        var authority = validation.lockPeriod(username, Action.IMPORT, period, ids.values());
        if (authority.actorId() != actor.accountId()) throw AuthorizationService.denied();
        if (!ids.equals(store.employees(counts.keySet())))
            throw new ConflictException("Mã nhân viên đã thay đổi trong khi nhập.");
        store.requireNew(period, key, asset.digest());
        var errors = new ArrayList<RowError>();
        var valid = new ArrayList<RowData>();
        for (var row : rows) {
            Long employee = ids.get(row.code());
            if (employee == null) errors.add(new RowError(row.row(), "INVALID_EMPLOYEE_CODE"));
            else if (counts.get(row.code()) > 1) errors.add(new RowError(row.row(), "DUPLICATE_EMPLOYEE"));
            else if (row.amounts() == null) errors.add(new RowError(row.row(), "INVALID_AMOUNT"));
            else if (!validation.eligible(authority, employee)) errors.add(new RowError(row.row(), "INELIGIBLE"));
            else valid.add(row);
        }
        if (valid.isEmpty()) return new ImportResult(period, null, List.of(), List.copyOf(errors));

        var now = clock.instant();
        long batch = store.batch(period, input.fileAssetId(), authority.actorId(), now, note, key);
        var versions = new LinkedHashMap<Long, Integer>();
        var accepted = new ArrayList<ImportedRow>();
        for (var row : valid) {
            long employee = ids.get(row.code());
            var a = row.amounts();
            int version = store.append(period, employee, batch, authority.actorId(), now,
                    a.bhxh(), a.bhyt(), a.bhtn(), a.pit());
            versions.put(employee, version);
            accepted.add(new ImportedRow(row.row(), employee, version));
        }
        access.auditImport(username, authority, batch, versions);
        return new ImportResult(period, batch, List.copyOf(accepted), List.copyOf(errors));
    }
}
