package io.github.sagzv799.timesheet.config;

import java.io.IOException;
import java.net.URI;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Makes every request look like it arrived at the app's public address ({@code app.public-url}).
 *
 * <p>In AWS the browser talks HTTPS to CloudFront, CloudFront talks HTTP to the load balancer, and the
 * load balancer overwrites {@code X-Forwarded-Proto} with {@code http}; CloudFront doesn't pass on the
 * host the browser used at all. Left alone, the app would think it lives at
 * {@code http://<load balancer>} and build sign-in return addresses, logout redirects and cookies for
 * the wrong place. The app is only ever reached through CloudFront, so rather than guess its address
 * from headers, it's told.
 */
class PublicUrlFilter extends OncePerRequestFilter {

    private final String scheme;
    private final String host;
    private final int port;

    PublicUrlFilter(String publicUrl) {
        URI uri = URI.create(publicUrl);
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw new IllegalStateException("app.public-url must be an absolute URL, got: " + publicUrl);
        }
        this.scheme = uri.getScheme();
        this.host = uri.getHost();
        this.port = uri.getPort() != -1 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(new PublicRequest(request), response);
    }

    private final class PublicRequest extends HttpServletRequestWrapper {

        PublicRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getScheme() {
            return scheme;
        }

        @Override
        public String getServerName() {
            return host;
        }

        @Override
        public int getServerPort() {
            return port;
        }

        @Override
        public boolean isSecure() {
            return "https".equals(scheme);
        }

        @Override
        public StringBuffer getRequestURL() {
            StringBuffer url = new StringBuffer(scheme).append("://").append(host);
            boolean defaultPort = ("https".equals(scheme) && port == 443) || ("http".equals(scheme) && port == 80);
            if (!defaultPort) {
                url.append(':').append(port);
            }
            return url.append(getRequestURI());
        }
    }
}
