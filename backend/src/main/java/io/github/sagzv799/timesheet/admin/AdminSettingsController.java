package io.github.sagzv799.timesheet.admin;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.user.Role;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** The lock date and people. Under /api/admin, so admins only. */
@Tag(name = "Admin: people and closing the books", description = "Who can use the app, and the books-closed date.")
@RestController
@RequestMapping("/api/admin")
public class AdminSettingsController {

    public record LockRequest(@NotNull LocalDate lockedThrough, @Size(max = 500) String reason) {
    }

    public record RoleRequest(@NotNull Role role) {
    }

    private final LockService locks;
    private final PeopleService people;

    public AdminSettingsController(LockService locks, PeopleService people) {
        this.locks = locks;
        this.people = people;
    }

    // ---- lock date ----

    @Operation(summary = "The books-closed date", description = "All fields null when no period is closed.")
    @GetMapping("/lock")
    public LockService.LockView lock() {
        return locks.current();
    }

    @Operation(summary = "Close the books through a date", description = "Nothing on or before `lockedThrough` can be added, changed or deleted, by anyone. Up to today; can move either way. Audited with the optional `reason`. Refusals: 400 `lock_in_future`, `validation`.")
    @PutMapping("/lock")
    public LockService.LockView setLock(@AuthenticationPrincipal AppUser admin, @Valid @RequestBody LockRequest body) {
        return locks.set(admin.getUserId(), body.lockedThrough(), body.reason());
    }

    @Operation(summary = "Clear the books-closed date", description = "Audited with the optional `reason`. Refusals: 409 `not_locked`.")
    @ApiResponse(responseCode = "204", description = "Cleared.", content = @Content)
    @DeleteMapping("/lock")
    public ResponseEntity<Void> clearLock(@AuthenticationPrincipal AppUser admin,
            @RequestParam(required = false) @Size(max = 500) String reason) {
        locks.clear(admin.getUserId(), reason);
        return ResponseEntity.noContent().build();
    }

    // ---- people ----

    @Operation(summary = "Everyone", description = "Everyone who has signed in, sorted by name. Nobody is ever deleted.")
    @GetMapping("/people")
    public List<PeopleService.PersonView> people() {
        return people.everyone();
    }

    @Operation(summary = "Change someone's role", description = "Takes effect at once: their sessions are ended. Audited. Refusals: 404 `not_found`; 409 `cannot_change_yourself`.")
    @PutMapping("/people/{id}/role")
    public PeopleService.PersonView role(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody RoleRequest body) {
        return people.changeRole(admin.getUserId(), id, body.role());
    }

    @Operation(summary = "Deactivate someone", description = "They're signed out now and refused at sign-in; their time is kept. Audited. Refusals: 404 `not_found`; 409 `cannot_change_yourself`.")
    @PostMapping("/people/{id}/deactivate")
    public PeopleService.PersonView deactivate(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return people.deactivate(admin.getUserId(), id);
    }

    @Operation(summary = "Reactivate someone", description = "Audited. Refusals: 404 `not_found`; 409 `cannot_change_yourself`.")
    @PostMapping("/people/{id}/activate")
    public PeopleService.PersonView activate(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return people.activate(admin.getUserId(), id);
    }
}
