package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.service.KPIInboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/my-tasks/kpi")
public class KPIInboxController {
    private final KPIInboxService inbox;
    @GetMapping public ResponseEntity<KPIInboxService.Page> read(@RequestParam(required=false) KPIInboxService.Kind kind,
            @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(inbox.read(kind,search,page,size,actor));
    }
}
