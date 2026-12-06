package io.github.sagzv799.timesheet.me;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.user.Role;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Who is signed in. The React app calls this first: a 401 means "send them to /login". */
@Tag(name = "Me", description = "Who is signed in.")
@RestController
@RequestMapping("/api/me")
public class MeController {

    public record Me(long id, String name, String email, Role role, boolean admin) {
    }

    @Operation(summary = "Who is signed in", description = "Your id, name, email and role, from the session (no database read).")
    @GetMapping
    public Me me(@AuthenticationPrincipal AppUser user) {
        if (user == null) {
            // Signed in, but the session predates the current sign-in code (e.g. across a deploy that
            // changed what a session holds). Treat it as signed out so the page signs in again.
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return new Me(user.getUserId(), user.getDisplayName(), user.getEmail(), user.getRole(), user.isAdmin());
    }
}
