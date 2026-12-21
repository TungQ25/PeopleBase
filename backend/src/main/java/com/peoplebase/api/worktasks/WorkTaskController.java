package com.peoplebase.api.worktasks;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/my-tasks/work")
public class WorkTaskController {
    private final WorkTaskInbox inbox;

    @GetMapping
    public WorkTaskInbox.Page read(@RequestParam(required = false) WorkTask.Kind kind,
                                   @RequestParam(defaultValue = "") @Size(max = 150) String search,
                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                   @RequestParam(defaultValue = "15") @Min(1) @Max(100) int size,
                                   Authentication actor) {
        return inbox.read(actor.getName(), kind, search, page, size);
    }
}
