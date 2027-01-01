package com.peoplebase.api.payroll.finance;

import java.util.*;

public record FinanceAdjustmentReport(String periodId, Basis basis, String businessDate, String timezone,
        String settingsRevision, Map<String,Long> counts, List<Row> items, long total, int page, int size) {
    public enum Basis { ORIGIN, TARGET }
    public record Row(String id,String employeeId,String originPeriodId,String targetPeriodId,String originRunId,
            String originItemId,String sourceKind,String oldSourceId,String newSourceId,String signedAmount,String status,
            String handoverId,int handoverRevision,String sourceFingerprint,String nativeVersion) {}
}
