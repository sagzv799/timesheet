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

/** Admin-only (under /api/admin): hand a submitted week back to its owner, saying why. */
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

    @PostMapping("/{weekStart}/reopen")
    public WeekView reopen(@AuthenticationPrincipal AppUser admin,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @RequestParam long userId, @Valid @RequestBody ReopenRequest body) {
        Actor actor = new Actor(admin.getUserId(), true);
        timesheets.reopen(actor, userId, weekStart, body.reason());
        return weeks.week(actor, userId, weekStart);
    }
}
