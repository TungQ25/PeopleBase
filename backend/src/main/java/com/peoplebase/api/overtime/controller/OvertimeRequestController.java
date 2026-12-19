package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.*;
import com.peoplebase.api.overtime.service.OvertimeRequestService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/overtime/employees/{employeeId}/requests")
public class OvertimeRequestController {
    private final OvertimeRequestService service;

    @GetMapping("/editor-context")
    public List<EditorDay> editorContext(@PathVariable long employeeId,
                                         @RequestParam("date") @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) List<LocalDate> dates,
                                         Authentication actor) {
        return service.delegatedEditorContext(employeeId,dates,actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RequestView create(@PathVariable Long employeeId, @Valid @RequestBody Draft input, Authentication actor) {
        return service.save(employeeId,null,input,actor.getName());
    }

    @PutMapping("/{id}")
    public RequestView edit(@PathVariable Long employeeId, @PathVariable Long id,
                            @Valid @RequestBody Draft input, Authentication actor) {
        return service.save(employeeId,id,input,actor.getName());
    }

    @PostMapping("/{id}/submit")
    public RequestView submit(@PathVariable Long employeeId, @PathVariable Long id,
                              @Valid @RequestBody Submit input, Authentication actor) {
        return service.submit(employeeId,id,input,actor.getName());
    }
}
