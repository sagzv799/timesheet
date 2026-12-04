package io.github.sagzv799.timesheet.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;

import io.github.sagzv799.timesheet.auth.AuthProperties;
import io.github.sagzv799.timesheet.auth.SignInFailureHandler;
import io.github.sagzv799.timesheet.auth.SignInOidcUserService;
import io.github.sagzv799.timesheet.auth.SignInPolicy;
import io.github.sagzv799.timesheet.auth.SignOutSuccessHandler;
import io.github.sagzv799.timesheet.auth.UserProvisioning;

import tools.jackson.databind.json.JsonMapper;

/**
 * Browser sign-in with OpenID Connect: Spring runs the whole exchange with the provider on the server
 * and gives the browser a session cookie (stored in Postgres, unreadable from JavaScript). The React
 * app never sees a token.
 *
 * <ul>
 *   <li>The page itself and the health check are public; the React app asks {@code /api/me} and sends
 *       people to {@code /login} when it gets a 401.</li>
 *   <li>Anything under {@code /api} needs a signed-in member; {@code /api/admin/**} and the actuator
 *       beyond health need an admin. Refusals are JSON problems (401 or 403, see {@link ProblemResponses}),
 *       never a redirect: a redirect to a login page is useless to {@code fetch}.</li>
 *   <li>Every POST, PUT, PATCH and DELETE needs the CSRF token: Spring puts it in the {@code XSRF-TOKEN}
 *       cookie, which the page can read, and the page sends it back in the {@code X-XSRF-TOKEN} header.
 *       Another site can make the browser send our cookies but can't read them, so it can't forge the
 *       header.</li>
 *   <li>{@code POST /logout} ends the session and answers with where to go next (see
 *       {@link SignOutSuccessHandler}).</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

    @Bean
    SignInPolicy signInPolicy(AuthProperties auth) {
        return new SignInPolicy(auth);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ClientRegistrationRepository clients,
            SignInPolicy signInPolicy, UserProvisioning provisioning, AuthProperties auth, JsonMapper json)
            throws Exception {
        ProblemResponses problems = new ProblemResponses(json);
        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/login", "/oauth2/**", "/login/oauth2/**", "/logout").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").hasRole("MEMBER")
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                // Spring would save every signed-out request to replay after sign-in, creating a session
                // row for each stray API call. Sign-in always lands on "/", so there's nothing to replay.
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.spa())
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .oauth2Login(login -> login
                        .loginPage("/login")
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(pkceResolver(clients)))
                        .userInfoEndpoint(userInfo -> userInfo
                                .oidcUserService(new SignInOidcUserService(new OidcUserService(), signInPolicy, provisioning::provision)))
                        .failureHandler(new SignInFailureHandler())
                        .defaultSuccessUrl("/", true))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(new SignOutSuccessHandler(auth.endSessionUri(), json)))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /**
     * PKCE on every sign-in, even though the app also has a client secret: it ties the code the browser
     * brings back to the login attempt that started it, so an intercepted code is useless.
     */
    private static DefaultOAuth2AuthorizationRequestResolver pkceResolver(ClientRegistrationRepository clients) {
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(clients,
                OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        return resolver;
    }
}
