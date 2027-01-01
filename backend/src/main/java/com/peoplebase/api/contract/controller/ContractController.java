package com.peoplebase.api.contract.controller;

import com.peoplebase.api.contract.dto.ContractPage;
import com.peoplebase.api.contract.dto.ContractDraft;
import com.peoplebase.api.contract.service.ContractDraftService;
import com.peoplebase.api.contract.service.ContractTransitionService;
import com.peoplebase.api.contract.dto.MyContractPage;
import com.peoplebase.api.contract.dto.ContractEvents;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.contract.service.ContractQuery;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.Set;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class ContractController {
    private final ContractQuery contracts;
    private final ContractDraftService drafts;
    private final ContractTransitionService transitions;

    @PostMapping("/contracts/{id}/activate")
    public ContractPage.Finalized activate(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return transitions.activate(actor,id,ContractDraft.Decision.parse(body));
    }

    @PostMapping("/contracts/{id}/expire")
    public ContractPage.Finalized expire(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return transitions.expire(actor,id,ContractDraft.Decision.parse(body));
    }

    @GetMapping("/contracts/draft-employees")
    public ContractDraft.People candidates(@Valid @ModelAttribute ContractDraft.Candidates filters, Authentication actor) {
        return drafts.candidates(actor.getName(), filters);
    }

    @PostMapping("/contracts")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ContractDraft.Saved create(@RequestBody JsonNode body, Authentication actor) {
        return drafts.create(actor.getName(), ContractDraft.Input.parse(body, true));
    }

    @PostMapping("/contracts/{id}/finalize")
    public ContractPage.Finalized finalizeContract(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        if (!body.isObject() || body.size() != 1 || !body.has("version")) {
            throw new BusinessRuleException("Chỉ gửi phiên bản hợp đồng cần chốt.");
        }
        return drafts.finalizeContract(actor, id, ContractDraft.Input.parse(body, false).version());
    }

    @PostMapping("/contracts/{id}/return-to-draft")
    public ContractDraft.Saved returnToDraft(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return drafts.returnToDraft(actor, id, ContractDraft.Decision.parse(body));
    }

    @PostMapping("/contracts/{id}/terminate")
    public ContractDraft.Saved terminate(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return drafts.terminate(actor, id, ContractDraft.Terminate.parse(body));
    }

    @PostMapping("/contracts/{id}/cancel")
    public ContractDraft.Saved cancel(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return drafts.cancel(actor, id, ContractDraft.Decision.parse(body));
    }

    @PostMapping("/contracts/{id}/renewals")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ContractDraft.Saved renew(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return drafts.renew(actor, id, ContractDraft.Input.renewal(body));
    }

    @PatchMapping("/contracts/{id}")
    public ContractDraft.Saved update(@PathVariable long id, @RequestBody JsonNode body, Authentication actor) {
        return drafts.update(actor, id, ContractDraft.Input.parse(body, false));
    }

    @GetMapping("/contracts/me")
    public MyContractPage mine(@Valid @ModelAttribute MyContractPage.Filters filters,
                               @RequestParam Map<String, String> params, Authentication actor) {
        if (!Set.of("search", "type", "status", "page", "size").containsAll(params.keySet())) {
            throw new BusinessRuleException("Bộ lọc hợp đồng cá nhân không hợp lệ.");
        }
        return contracts.mine(actor.getName(), filters);
    }

    @GetMapping("/contracts/me/{id}")
    public MyContractPage.Item mine(@PathVariable String id, @RequestParam Map<String, String> params,
                                    Authentication actor) {
        if (!params.isEmpty()) throw new BusinessRuleException("Tham số hợp đồng cá nhân không hợp lệ.");
        return contracts.myDetail(actor.getName(), id);
    }

    @GetMapping("/contracts")
    public ContractPage list(@Valid @ModelAttribute ContractPage.Filters filters, Authentication actor) {
        return contracts.list(actor.getName(), filters.employeeId(), filters);
    }

    @GetMapping("/employees/{id}/contracts")
    public ContractPage byEmployee(@PathVariable long id, @Valid @ModelAttribute ContractPage.Filters filters,
                                   Authentication actor) {
        return contracts.list(actor.getName(), id, filters);
    }

    @GetMapping("/contracts/{id}")
    public ContractPage.Detail detail(@PathVariable long id, Authentication actor) {
        return contracts.detail(actor.getName(), id);
    }

    @GetMapping("/contracts/{id}/history")
    public ContractEvents history(@PathVariable long id, @Valid @ModelAttribute ContractEvents.Filters filters,
                                  @RequestParam Map<String, String> params, Authentication actor) {
        if (!Set.of("before", "size").containsAll(params.keySet())) {
            throw new BusinessRuleException("Tham số lịch sử hợp đồng không hợp lệ.");
        }
        return contracts.events(actor.getName(), id, filters);
    }
}
