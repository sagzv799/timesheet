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

/** Your own running timer. 204 from GET means none is running. */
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

    @GetMapping
    public ResponseEntity<TimerService.TimerView> current(@AuthenticationPrincipal AppUser user) {
        return timers.current(user.getUserId()).map(ResponseEntity::ok).orElse(ResponseEntity.noContent().build());
    }

    @PostMapping
    public ResponseEntity<TimerService.TimerView> start(@AuthenticationPrincipal AppUser user,
            @Valid @RequestBody StartRequest body) {
        return ResponseEntity.created(URI.create("/api/timer"))
                .body(timers.start(user.getUserId(), body.projectId(), body.taskId(), body.note()));
    }

    @PostMapping("/stop")
    public ResponseEntity<EntryView> stop(@AuthenticationPrincipal AppUser user,
            @Valid @RequestBody(required = false) StopRequest body) {
        StopRequest stop = body != null ? body : new StopRequest(null, null);
        TimeEntry entry = timers.stop(new Actor(user.getUserId(), user.isAdmin()), stop.date(), stop.duration());
        return ResponseEntity.created(URI.create("/api/entries/" + entry.getId())).body(EntryView.of(entry));
    }

    @DeleteMapping
    public ResponseEntity<Void> discard(@AuthenticationPrincipal AppUser user) {
        timers.discard(user.getUserId());
        return ResponseEntity.noContent().build();
    }
}
