package com.peoplebase.api.reports;

import com.peoplebase.api.contract.dto.ContractPage;
import com.peoplebase.api.contract.enums.*;
import com.peoplebase.api.contract.service.ContractQuery;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class PeopleReportController {
    private final PeopleReportService people;
    private final ReportReadAccess access;
    private final ContractQuery contracts;
    @GetMapping("/people/historical")
    public ResponseEntity<PeopleReportService.Historical> historical(@RequestParam java.time.LocalDate asOf,
            @RequestParam(required=false) Long departmentId,@RequestParam(required=false) Long teamId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(people.historical(asOf,departmentId,teamId,page,size,actor));
    }
    @GetMapping("/people/current")
    public ResponseEntity<ReportReadAccess.Page> current(@RequestParam(required=false) Long departmentId,@RequestParam(required=false) Long teamId,
            @RequestParam(defaultValue="") String status,@RequestParam(defaultValue="") String employeeType,
            @RequestParam(defaultValue="ALL") String population,@RequestParam(defaultValue="") String search,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(people.current(new PeopleReportService.Filters(departmentId,teamId,status,employeeType,population,search),page,size,actor));
    }
    @Transactional
    @GetMapping("/contracts/current")
    public ResponseEntity<ReportReadAccess.Page> contracts(@Valid @ModelAttribute ContractPage.Filters filters,
            @RequestParam(defaultValue="ALL") String timeState,Authentication actor) {
        var c=access.open(actor,"contract.view");
        if(!c.actor().hasOrganization("contract.view"))throw com.peoplebase.api.auth.service.AuthorizationService.denied();
        ReportReadAccess.bounds(filters.page()==null?0:filters.page(),filters.size()==null?20:filters.size());
        var result=contracts.report(actor.getName(),filters,timeState,c);access.close(c,actor);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
