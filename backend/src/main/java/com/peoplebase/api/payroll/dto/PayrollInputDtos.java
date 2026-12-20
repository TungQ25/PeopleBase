package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PayrollInputDtos {
    private PayrollInputDtos() {}

    public record Decision(long enteredById, Instant enteredAt, boolean confirmed,
                           Long confirmedById, Instant confirmedAt) {}

    public record Deduction(int versionNo, Long importBatchId, BigDecimal bhxhAmount, BigDecimal bhytAmount,
                            BigDecimal bhtnAmount, BigDecimal pitAmount, String sourceNote, Decision decision) {}

    public record ManualItem(long id, String componentCode, BigDecimal amount, String sourceNote,
                             Long evidenceAssetId, Decision decision) {}

    public record Current(long periodId, long employeeId, Deduction deduction, List<ManualItem> manual) {}

    public record InputEvent(String action, Long actorId, Instant occurredAt, Integer versionNo,
                             Long manualId, Long importBatchId, Boolean sourceVerified, Boolean acknowledgeZero) {}

    public record History(long periodId, long employeeId, List<Deduction> deductions, List<ManualItem> manual,
                          List<InputEvent> events) {}

    public record DeductionRow(long employeeId, Deduction deduction) {}
    public record DeductionRegister(long confirmed, long pending, List<DeductionRow> items,
                                    Long nextAfterEmployeeId) {}
    public record Batch(long id, long importedById, Instant importedAt, long visibleRows) {}
    public record BatchHistory(List<Batch> items, Long nextBeforeBatchId) {}

    public record ConfirmInput(@NotNull @Positive Long employeeId,
                               @NotNull @AssertTrue Boolean sourceVerified,
                               @NotNull Boolean acknowledgeZero) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record EnterManual(@NotNull @Positive Long employeeId,
                              @NotBlank @Pattern(regexp = "PROJECT_BONUS|OTHER_EARNINGS|ADVANCE_RECOVERY|OTHER_DEDUCTIONS")
                              String componentCode,
                              @NotNull @PositiveOrZero BigDecimal amount,
                              @NotBlank @Size(max = 2000) String sourceNote,
                              @Positive Long evidenceAssetId,
                              @NotBlank @Size(max = 255) String sourceKey) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record ManualReceipt(long id, long periodId, long employeeId, boolean confirmed) {}

    public record EnterDeductions(@NotNull @Positive Long employeeId,
                                  @NotNull @PositiveOrZero Integer expectedLastVersion,
                                  @NotNull @PositiveOrZero BigDecimal bhxhAmount,
                                  @NotNull @PositiveOrZero BigDecimal bhytAmount,
                                  @NotNull @PositiveOrZero BigDecimal bhtnAmount,
                                  @NotNull @PositiveOrZero BigDecimal pitAmount,
                                  @NotBlank @Size(max = 2000) String sourceNote) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record DeductionReceipt(long periodId, long employeeId, int versionNo, boolean confirmed) {}

    public record ImportRequest(@NotNull @Positive Long fileAssetId,
                                @NotBlank @Size(max = 2000) String sourceNote,
                                @NotBlank @Size(max = 255) String idempotencyKey) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: " + field);
        }
    }

    public record RowError(int row, String code) {}
    public record ImportedRow(int row, long employeeId, int versionNo) {}
    public record ImportResult(long periodId, Long batchId, List<ImportedRow> accepted, List<RowError> errors) {}
}
