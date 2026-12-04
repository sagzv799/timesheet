package io.github.sagzv799.timesheet.auth;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * {@code /login} sends the browser to whichever provider this environment signs in with (Keycloak
 * locally, Cognito in AWS). The frontend only ever links to {@code /login}, so it never needs to know.
 */
@Controller
public class LoginController {

    private final AuthProperties auth;

    public LoginController(AuthProperties auth) {
        this.auth = auth;
    }

    @GetMapping("/login")
    public String login() {
        return "redirect:/oauth2/authorization/" + auth.registrationId();
    }
}
