package io.github.sagzv799.timesheet.entry;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.entry.EntryViews.EntryRequest;
import io.github.sagzv799.timesheet.entry.EntryViews.EntryUpdate;
import io.github.sagzv799.timesheet.entry.EntryViews.EntryView;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Logging time. Reading happens through the week view ({@code /api/weeks}). Members work on their own
 * entries; admins can also change or delete anyone's, under the same rules (EditPolicy).
 */
@Tag(name = "Time entries", description = "Logging, changing and deleting time. Reading is through the week: GET /api/weeks/{weekStart}.")
@RestController
@RequestMapping("/api/entries")
public class EntryController {

    private final TimeEntryService service;

    public EntryController(TimeEntryService service) {
        this.service = service;
    }

    @Operation(summary = "Log time", description = "For yourself. `duration` is text as people type it: `1.5`, `1:30`, `90m`, `2h`; a bare number is hours. Rounded up to the next 15 minutes; at most 24 hours in an entry and in a day. Refusals: 400 `invalid_duration`, `invalid_task`, `validation`; 409 `archived`, `period_locked` (on or before the books-closed date), `week_submitted` (the week is submitted), `day_over_24h`.")
    @ApiResponse(responseCode = "201", description = "Logged. `Location` is the new entry.", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<EntryView> create(@AuthenticationPrincipal AppUser user, @Valid @RequestBody EntryRequest body) {
        TimeEntry entry = service.create(actor(user), body.input());
        return ResponseEntity.created(URI.create("/api/entries/" + entry.getId())).body(EntryView.of(entry));
    }

    @Operation(summary = "Change an entry", description = "Send the `version` you last read: if the entry changed since, 409 `stale` and nothing is saved. Members change their own entries; admins anyone's, under the same rules. Moving it to another day needs both days to be changeable. Refusals: 404 `not_found` (including someone else's entry, for a member); 409 `stale`, `period_locked` (on or before the books-closed date), `week_submitted` (the week is submitted), `archived` (moving onto an archived project or task), `day_over_24h`.")
    @PutMapping("/{id}")
    public EntryView update(@AuthenticationPrincipal AppUser user, @PathVariable long id,
            @Valid @RequestBody EntryUpdate body) {
        return EntryView.of(service.update(actor(user), id, body.version(), body.input()));
    }

    @Operation(summary = "Delete an entry", description = "The row is deleted; its last state stays in the audit log. `version` as for a change. Refusals: 404 `not_found`; 409 `stale`, `period_locked` (on or before the books-closed date), `week_submitted` (the week is submitted).")
    @ApiResponse(responseCode = "204", description = "Deleted.", content = @Content)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AppUser user, @PathVariable long id,
            @RequestParam long version) {
        service.delete(actor(user), id, version);
        return ResponseEntity.noContent().build();
    }

    private static Actor actor(AppUser user) {
        return new Actor(user.getUserId(), user.isAdmin());
    }
}
