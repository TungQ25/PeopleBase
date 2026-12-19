package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.dto.LeaveBalanceDtos.AnnualRoster;
import com.peoplebase.api.leave.service.AnnualBalanceDirectory;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/leave/annual-balances")
public class AnnualBalanceDirectoryController {
    private final AnnualBalanceDirectory directory;

    @GetMapping
    public AnnualRoster list(@RequestParam(required=false) Integer year, @RequestParam(required=false) Long departmentId,
                             @RequestParam(required=false) String search, @RequestParam(defaultValue="0") int page,
                             @RequestParam(defaultValue="10") int size, Authentication actor) {
        return directory.list(year, departmentId, search, page, size, actor.getName());
    }
}
