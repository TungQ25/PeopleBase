package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayComponentResponse;
import com.peoplebase.api.payroll.dto.PayComponentCatalogDtos.*;
import com.peoplebase.api.payroll.enums.*;
import com.peoplebase.api.payroll.service.PayComponentService;
import java.util.List;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/pay-components")
@RequiredArgsConstructor
public class PayComponentController {
    private final PayComponentService components;

    @GetMapping
    public List<PayComponentResponse> list(@RequestParam(required = false) PayComponentType direction,
                                           @RequestParam(required = false) PayCalculationMethod calculationMethod,
                                           @RequestParam(required = false) Boolean rateBased,
                                           Authentication actor) {
        return components.list(direction, calculationMethod, rateBased, actor.getName());
    }

    @GetMapping("/{code}")
    public PayComponentResponse detail(@PathVariable String code, Authentication actor) {
        return components.detail(code, actor.getName());
    }

    @GetMapping("/catalog")
    public List<Entry> catalog(Authentication actor) {
        return components.catalog(actor.getName());
    }

    @GetMapping("/{code}/presentation")
    public ResponseEntity<Entry> presentation(@PathVariable String code,Authentication actor) {
        return tagged(components.presentation(code,actor.getName()));
    }

    @PatchMapping("/{code}/presentation")
    public ResponseEntity<Entry> rename(@PathVariable String code,@RequestHeader(HttpHeaders.IF_MATCH) String tag,
                                        @Valid @RequestBody Rename input,Authentication actor) {
        return tagged(components.rename(code,tag,input,actor.getName()));
    }

    private ResponseEntity<Entry> tagged(Entry entry) {
        return ResponseEntity.ok().eTag(entry.display().tag()).body(entry);
    }
}
