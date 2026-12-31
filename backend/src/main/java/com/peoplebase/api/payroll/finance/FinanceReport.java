package com.peoplebase.api.payroll.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Authorized native facts. A missing canonical source never becomes a zero balance. */
public record FinanceReport(String periodId, Instant observedAt, String businessDate, String timezone,
        String settingsRevision, Totals totals, List<Row> items, long total, int page, int size) {
    public record Money(String state, String amount) {
        static Money available(BigDecimal value) { return new Money("AVAILABLE", value.toPlainString()); }
        static Money unavailable() { return new Money("UNAVAILABLE", null); }
    }
    public record Row(String payslipId, String employeeId, String employeeCode, String employeeName,
            String runId, String runVersion, String snapshotId, String snapshotVersion, String nativeVersion,
            long instructionRevisions, Map<String,Long> attempts, Map<String,Long> reconciliations,
            String reconciledIncoming, String reconciledReversals, long unreconciledSuccesses,
            Map<String,Long> closeExceptionVersions, Map<String,Long> deliveryEvents, Money outstanding) {}
    public record Totals(long payslips, long instructionRevisions, Map<String,Long> attempts,
            Map<String,Long> reconciliations, String reconciledIncoming, String reconciledReversals,
            long unreconciledSuccesses, Map<String,Long> closeExceptionVersions,
            Map<String,Long> deliveryEvents, Money outstanding) {}

    static Totals summarize(List<Row> rows, boolean canonicalAvailable) {
        long instructions=0,unreconciled=0;var attempts=new TreeMap<String,Long>();var ledger=new TreeMap<String,Long>();
        var exceptions=new TreeMap<String,Long>();var deliveries=new TreeMap<String,Long>();
        BigDecimal incoming=BigDecimal.ZERO,reversed=BigDecimal.ZERO,outstanding=BigDecimal.ZERO;
        boolean complete=canonicalAvailable;
        for(var row:rows) {
            instructions+=row.instructionRevisions();unreconciled+=row.unreconciledSuccesses();
            merge(attempts,row.attempts());merge(ledger,row.reconciliations());
            merge(exceptions,row.closeExceptionVersions());merge(deliveries,row.deliveryEvents());
            incoming=incoming.add(new BigDecimal(row.reconciledIncoming()));
            reversed=reversed.add(new BigDecimal(row.reconciledReversals()));
            if("AVAILABLE".equals(row.outstanding().state())) outstanding=outstanding.add(new BigDecimal(row.outstanding().amount()));
            else complete=false;
        }
        return new Totals(rows.size(),instructions,Map.copyOf(attempts),Map.copyOf(ledger),incoming.toPlainString(),
                reversed.toPlainString(),unreconciled,Map.copyOf(exceptions),Map.copyOf(deliveries),
                complete?Money.available(outstanding):Money.unavailable());
    }
    private static void merge(Map<String,Long> target,Map<String,Long> values) {
        values.forEach((key,value)->target.merge(key,value,Long::sum));
    }
}
