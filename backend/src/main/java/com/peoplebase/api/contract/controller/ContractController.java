package com.peoplebase.api.contract.controller;

import com.peoplebase.api.contract.dto.ContractPage;
import com.peoplebase.api.contract.service.ContractQuery;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class ContractController {
    private final ContractQuery contracts;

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
    public ContractPage.Item detail(@PathVariable long id, Authentication actor) {
        return contracts.detail(actor.getName(), id);
    }
}
