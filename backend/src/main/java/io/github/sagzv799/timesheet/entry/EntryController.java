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

/**
 * Logging time. Reading happens through the week view ({@code /api/weeks}). Members work on their own
 * entries; admins can also change or delete anyone's, under the same rules (EditPolicy).
 */
@RestController
@RequestMapping("/api/entries")
public class EntryController {

    private final TimeEntryService service;

    public EntryController(TimeEntryService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<EntryView> create(@AuthenticationPrincipal AppUser user, @Valid @RequestBody EntryRequest body) {
        TimeEntry entry = service.create(actor(user), body.input());
        return ResponseEntity.created(URI.create("/api/entries/" + entry.getId())).body(EntryView.of(entry));
    }

    @PutMapping("/{id}")
    public EntryView update(@AuthenticationPrincipal AppUser user, @PathVariable long id,
            @Valid @RequestBody EntryUpdate body) {
        return EntryView.of(service.update(actor(user), id, body.version(), body.input()));
    }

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
