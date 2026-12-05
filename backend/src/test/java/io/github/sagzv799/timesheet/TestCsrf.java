package io.github.sagzv799.timesheet;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import jakarta.servlet.http.Cookie;

/**
 * CSRF the way the browser does it: load a page, read the {@code XSRF-TOKEN} cookie, send it back in
 * the {@code X-XSRF-TOKEN} header. (Spring's {@code csrf()} test helper is avoided: it swaps in a test
 * token store that stays in the shared MockMvc and breaks the real cookie for later tests.)
 */
public final class TestCsrf {

    private TestCsrf() {
    }

    public static RequestPostProcessor token(MockMvc mvc) throws Exception {
        Cookie cookie = mvc.perform(get("/")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        return request -> {
            request.setCookies(cookie);
            request.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return request;
        };
    }
}
