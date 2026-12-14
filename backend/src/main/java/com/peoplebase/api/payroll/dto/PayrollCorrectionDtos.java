package com.peoplebase.api.payroll.dto;

import jakarta.validation.constraints.*;
import java.util.*;

public final class PayrollCorrectionDtos {
    private PayrollCorrectionDtos() {}
    public record Detect(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedRevision,
                         @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record SourceChange(String kind,Long employeeId,Long referenceId,String code) {}
    public record Detection(UUID requestKey,long periodId,long revision,Long snapshotId,Long runId,
                            String stage,String fingerprint,List<SourceChange> changes) {}
}
