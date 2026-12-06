package io.github.sagzv799.timesheet.timer;

import java.net.URI;
import java.time.LocalDate;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.entry.EntryViews.EntryView;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Your own running timer. 204 from GET means none is running. */
@Tag(name = "Timer", description = "Your running timer: at most one, kept on the server. Stopping it logs a time entry.")
@RestController
@RequestMapping("/api/timer")
public class TimerController {

    public record StartRequest(@NotNull Long projectId, @NotNull Long taskId, @Size(max = 500) String note) {
    }

    /** Both optional: the day it started where you are, and a duration to log instead of the elapsed time. */
    public record StopRequest(LocalDate date, @Size(max = 20) String duration) {
    }

    private final TimerService timers;

    public TimerController(TimerService timers) {
        this.timers = timers;
    }

    @Operation(summary = "Your running timer", description = "With `startedAt` and the server's `now`, so a client can show elapsed time whatever its own clock says. 204 when no timer is running.")
    @ApiResponse(responseCode = "200", description = "A timer is running.", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "204", description = "No timer is running.", content = @Content)
    @GetMapping
    public ResponseEntity<TimerService.TimerView> current(@AuthenticationPrincipal AppUser user) {
        return timers.current(user.getUserId()).map(ResponseEntity::ok).orElse(ResponseEntity.noContent().build());
    }

    @Operation(summary = "Start a timer", description = "Refusals: 400 `invalid_task`, `validation`; 409 `timer_running`, `archived`.")
    @ApiResponse(responseCode = "201", description = "Started.", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<TimerService.TimerView> start(@AuthenticationPrincipal AppUser user,
            @Valid @RequestBody StartRequest body) {
        return ResponseEntity.created(URI.create("/api/timer"))
                .body(timers.start(user.getUserId(), body.projectId(), body.taskId(), body.note()));
    }

    @Operation(summary = "Stop the timer and log the time", description = "Logs a time entry through the same rules as POST /api/entries: the elapsed time rounded up to 15 minutes (at least 15), on `date`, the day it started where you are (defaults to the server's date; at most a day either side). Or send `duration` to log that instead. If logging is refused, the timer keeps running. Refusals: 400 `bad_day`, `invalid_duration`; 409 `no_timer`, `timer_too_long` (over 24 hours: send a `duration`), `period_locked` (on or before the books-closed date), `week_submitted` (the week is submitted), `archived`, `day_over_24h`.")
    @ApiResponse(responseCode = "201", description = "Logged. `Location` is the new entry.", useReturnTypeSchema = true)
    @PostMapping("/stop")
    public ResponseEntity<EntryView> stop(@AuthenticationPrincipal AppUser user,
            @Valid @RequestBody(required = false) StopRequest body) {
        StopRequest stop = body != null ? body : new StopRequest(null, null);
        TimeEntry entry = timers.stop(new Actor(user.getUserId(), user.isAdmin()), stop.date(), stop.duration());
        return ResponseEntity.created(URI.create("/api/entries/" + entry.getId())).body(EntryView.of(entry));
    }

    @Operation(summary = "Discard the timer", description = "Nothing is logged. Refusals: 409 `no_timer`.")
    @ApiResponse(responseCode = "204", description = "Discarded.", content = @Content)
    @DeleteMapping
    public ResponseEntity<Void> discard(@AuthenticationPrincipal AppUser user) {
        timers.discard(user.getUserId());
        return ResponseEntity.noContent().build();
    }
}
