package com.peoplebase.api.payroll.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll-finance")
@Validated
@RequiredArgsConstructor
class FinanceController {
    private final FinanceQueryService queries;
    private final FinancePaymentService payments;
    private final FinanceExceptionService exceptions;
    private final FinanceCloseService close;
    private final FinanceDeliveryService delivery;
    private final FinanceEvidenceService evidence;
    private final FinanceAdjustmentService adjustments;
    @GetMapping("/handovers") List<Map<String,Object>> handovers(Authentication actor){return adjustments.handovers(actor);}
    @GetMapping("/handovers/{id}/quote") Map<String,Object> quote(@PathVariable @Positive long id,Authentication actor){return adjustments.quote(id,actor);}
    @GetMapping("/adjustments") List<Map<String,Object>> adjustments(Authentication actor){return adjustments.list(actor);}
    @PostMapping("/adjustments") Map<String,Object> createAdjustment(@RequestBody @Valid FinanceRequests.AdjustmentDraft request,Authentication actor){return adjustments.create(request,actor);}
    @PutMapping("/adjustments/{id}") Map<String,Object> editAdjustment(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.AdjustmentDraft request,Authentication actor){return adjustments.edit(id,request,actor);}
    @PostMapping("/adjustments/{id}/decision") Map<String,Object> decideAdjustment(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Decision request,Authentication actor){return adjustments.decide(id,request,actor);}
    @GetMapping("/payslips") List<Map<String,Object>> list(@RequestParam(required=false) @Positive Long periodId,Authentication actor){return queries.list(periodId,actor);}
    @GetMapping("/payslips/{id}") Map<String,Object> detail(@PathVariable @Positive long id,Authentication actor){return queries.detail(id,actor);}
    @PostMapping("/payslips/{id}/instructions") Map<String,Object> instruction(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Instruction request,Authentication actor){return payments.instruction(id,request,actor);}
    @PostMapping("/payslips/{id}/payments") Map<String,Object> payment(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Payment request,Authentication actor){return payments.payment(id,request,actor);}
    @PostMapping("/payments/{id}/reversals") Map<String,Object> reverse(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Reversal request,Authentication actor){return payments.reverse(id,request,actor);}
    @PostMapping("/payments/{id}/reconciliations") Map<String,Object> reconcile(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Reconciliation request,Authentication actor){return payments.reconcile(id,request,actor);}
    @PostMapping("/payslips/{id}/close-exceptions") Map<String,Object> propose(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.CloseException request,Authentication actor){return exceptions.propose(id,request,actor);}
    @PostMapping("/close-exceptions/{id}/decision") Map<String,Object> decide(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Decision request,Authentication actor){return exceptions.decide(id,request,actor);}
    @GetMapping("/periods/{id}/close-readiness") Map<String,Object> readiness(@PathVariable @Positive long id,Authentication actor){return close.readiness(id,actor);}
    @PostMapping("/periods/{id}/close") void close(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Close request,Authentication actor){close.close(id,request,actor);}
    @GetMapping("/payslips/{id}/evidence") List<Map<String,String>> evidence(@PathVariable @Positive long id,@RequestParam PayrollFinanceEvidenceGateway.Purpose purpose,Authentication actor){return evidence.candidates(id,purpose,actor);}
    @GetMapping("/payslips/{id}/delivery-recipients") Map<String,Object> recipients(@PathVariable @Positive long id,Authentication actor){return delivery.recipients(id,actor);}
    @GetMapping("/payslips/{id}/deliveries") List<Map<String,Object>> deliveries(@PathVariable @Positive long id,Authentication actor){return delivery.history(id,actor);}
    @PostMapping("/payslips/{id}/deliveries") Map<String,Object> prepare(@PathVariable @Positive long id,@RequestBody @Valid FinanceRequests.Delivery request,Authentication actor){return delivery.prepare(id,request,actor);}
    @PostMapping("/deliveries/{reference}/receipts") Map<String,Object> receipt(@PathVariable @jakarta.validation.constraints.Pattern(regexp="[A-Za-z0-9:_-]{1,160}") String reference,
        @RequestBody @Valid FinanceRequests.DeliveryReceipt request,Authentication actor){return delivery.receipt(reference,request,actor);}
}
