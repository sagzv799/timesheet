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

/** The lock date and people. Under /api/admin, so admins only. */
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

    @GetMapping("/lock")
    public LockService.LockView lock() {
        return locks.current();
    }

    @PutMapping("/lock")
    public LockService.LockView setLock(@AuthenticationPrincipal AppUser admin, @Valid @RequestBody LockRequest body) {
        return locks.set(admin.getUserId(), body.lockedThrough(), body.reason());
    }

    @DeleteMapping("/lock")
    public ResponseEntity<Void> clearLock(@AuthenticationPrincipal AppUser admin,
            @RequestParam(required = false) @Size(max = 500) String reason) {
        locks.clear(admin.getUserId(), reason);
        return ResponseEntity.noContent().build();
    }

    // ---- people ----

    @GetMapping("/people")
    public List<PeopleService.PersonView> people() {
        return people.everyone();
    }

    @PutMapping("/people/{id}/role")
    public PeopleService.PersonView role(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody RoleRequest body) {
        return people.changeRole(admin.getUserId(), id, body.role());
    }

    @PostMapping("/people/{id}/deactivate")
    public PeopleService.PersonView deactivate(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return people.deactivate(admin.getUserId(), id);
    }

    @PostMapping("/people/{id}/activate")
    public PeopleService.PersonView activate(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return people.activate(admin.getUserId(), id);
    }
}
