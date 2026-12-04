package io.github.sagzv799.timesheet.auth;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

/**
 * After {@code POST /logout} has ended our session, tells the page where to go next as JSON
 * ({@code {"redirectUrl": "..."}}) rather than redirecting. The page calls logout with {@code fetch},
 * and a redirect to the provider's logout page (another origin) can't be followed by {@code fetch};
 * the page sets {@code window.location} instead.
 *
 * <p>The provider's logout page ({@code app.auth.end-session-uri}) is a template, because providers
 * want different parameters:
 * <ul>
 *   <li>Keycloak (standard OpenID Connect):
 *       {@code .../logout?id_token_hint={idToken}&post_logout_redirect_uri={home}}</li>
 *   <li>Cognito: {@code .../logout?client_id=...&logout_uri={home}}</li>
 * </ul>
 * {@code {home}} is {@code <our address>/?signed_out}. With no template, logout ends our session only.
 */
public class SignOutSuccessHandler implements LogoutSuccessHandler {

    private final String endSessionTemplate;
    private final JsonMapper json;

    public SignOutSuccessHandler(String endSessionTemplate, JsonMapper json) {
        this.endSessionTemplate = endSessionTemplate;
        this.json = json;
    }

    @Override
    public void onLogoutSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        String home = ServletUriComponentsBuilder.fromContextPath(request).path("/").query("signed_out").toUriString();
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), Map.of("redirectUrl", target(home, authentication)));
    }

    private String target(String home, Authentication authentication) {
        if (endSessionTemplate == null || endSessionTemplate.isBlank()) {
            return home;
        }
        Map<String, String> values = new HashMap<>();
        values.put("home", home);
        if (endSessionTemplate.contains("{idToken}")) {
            if (authentication == null || !(authentication.getPrincipal() instanceof OidcUser user)) {
                return home; // already signed out here; nothing to tell the provider
            }
            values.put("idToken", user.getIdToken().getTokenValue());
        } else if (authentication == null) {
            return home;
        }
        // Template encoding: each value is percent-encoded whole, so an address inside a query
        // parameter can't break out of it.
        return UriComponentsBuilder.fromUriString(endSessionTemplate).encode().buildAndExpand(values).toUriString();
    }
}
