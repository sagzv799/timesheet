package io.github.sagzv799.timesheet.timesheet;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * A person's week: {@code GET /api/weeks/2026-12-07} (admins can add {@code ?userId=} to read anyone's),
 * and {@code POST /api/weeks/2026-12-07/submit} to hand your own week in.
 */
@Tag(name = "Weeks", description = "A person's week (Monday to Sunday): entries, totals and status, and submitting it.")
@RestController
@RequestMapping("/api/weeks")
public class WeekController {

    private final WeekService weeks;
    private final TimesheetService timesheets;

    public WeekController(WeekService weeks, TimesheetService timesheets) {
        this.weeks = weeks;
        this.timesheets = timesheets;
    }

    @Operation(summary = "A week", description = "Your own week, or (admins) anyone's with `userId`. Includes per-day `editable` and `locked` flags, rows per project and task, totals per day and project, and the entries. Refusals: 400 `not_a_monday`; 404 `not_found` (someone else's week, for a member).")
    @GetMapping("/{weekStart}")
    public WeekView week(@AuthenticationPrincipal AppUser user,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @RequestParam(required = false) Long userId) {
        long owner = userId != null ? userId : user.getUserId();
        return weeks.week(new Actor(user.getUserId(), user.isAdmin()), owner, weekStart);
    }

    /** Submits your own week and answers with it, now read-only. */
    @Operation(summary = "Submit your week", description = "Hands the week in: from now on its entries can't be added, changed or deleted until an admin reopens it. Audited. Answers with the week, now read-only. Refusals: 400 `not_a_monday`; 409 `already_submitted`.")
    @PostMapping("/{weekStart}/submit")
    public WeekView submit(@AuthenticationPrincipal AppUser user,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart) {
        Actor actor = new Actor(user.getUserId(), user.isAdmin());
        timesheets.submit(actor, weekStart);
        return weeks.week(actor, user.getUserId(), weekStart);
    }
}
