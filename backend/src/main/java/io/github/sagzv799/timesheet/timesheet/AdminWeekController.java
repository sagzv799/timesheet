package io.github.sagzv799.timesheet.timesheet;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Admin-only (under /api/admin): hand a submitted week back to its owner, saying why. */
@Tag(name = "Admin: weeks", description = "Reopening someone's submitted week.")
@RestController
@RequestMapping("/api/admin/weeks")
public class AdminWeekController {

    public record ReopenRequest(@NotBlank @Size(max = 500) String reason) {
    }

    private final TimesheetService timesheets;
    private final WeekService weeks;

    public AdminWeekController(TimesheetService timesheets, WeekService weeks) {
        this.timesheets = timesheets;
        this.weeks = weeks;
    }

    @Operation(summary = "Reopen a submitted week", description = "So its owner can change it and submit again. A `reason` is required and kept in the audit log. Answers with the week. Refusals: 400 `not_a_monday`, `validation`; 404 `not_found`; 409 `not_submitted`, `period_locked` (the whole week is in a closed period).")
    @PostMapping("/{weekStart}/reopen")
    public WeekView reopen(@AuthenticationPrincipal AppUser admin,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @RequestParam long userId, @Valid @RequestBody ReopenRequest body) {
        Actor actor = new Actor(admin.getUserId(), true);
        timesheets.reopen(actor, userId, weekStart, body.reason());
        return weeks.week(actor, userId, weekStart);
    }
}
