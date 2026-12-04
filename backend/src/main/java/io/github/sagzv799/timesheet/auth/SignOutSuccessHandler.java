package io.github.sagzv799.timesheet.auth;

import java.io.IOException;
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
 * <ul>
 *   <li>If the provider has a logout page ({@code app.auth.end-session-uri}, Keycloak locally), go
 *       there so its session ends too, then come back to {@code /?signed_out}. Otherwise the very next
 *       sign-in would silently log the same person back in.</li>
 *   <li>Google has no such page, so in AWS it's straight to {@code /?signed_out}.</li>
 * </ul>
 */
public class SignOutSuccessHandler implements LogoutSuccessHandler {

    private final String endSessionUri;
    private final JsonMapper json;

    public SignOutSuccessHandler(String endSessionUri, JsonMapper json) {
        this.endSessionUri = endSessionUri;
        this.json = json;
    }

    @Override
    public void onLogoutSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        String home = ServletUriComponentsBuilder.fromContextPath(request).path("/").query("signed_out").toUriString();
        String target = home;
        if (endSessionUri != null && !endSessionUri.isBlank()
                && authentication != null && authentication.getPrincipal() instanceof OidcUser user) {
            target = UriComponentsBuilder.fromUriString(endSessionUri)
                    .queryParam("id_token_hint", user.getIdToken().getTokenValue())
                    .queryParam("post_logout_redirect_uri", home)
                    .encode()
                    .toUriString();
        }
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), Map.of("redirectUrl", target));
    }
}
