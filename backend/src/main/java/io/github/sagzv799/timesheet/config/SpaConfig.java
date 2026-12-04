package io.github.sagzv799.timesheet.config;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the built React app from {@code classpath:/static}.
 *
 * <ul>
 *   <li>{@code /assets/**}: Vite puts a content hash in these file names, so browsers may cache them for a year.</li>
 *   <li>Any other path that is not a real file gets {@code index.html}, so the browser's router can handle
 *       deep links like {@code /weeks/2026-12-07}. Server-owned paths ({@code /api}, {@code /actuator}, sign-in)
 *       never fall back: an unknown API path must stay a 404, not turn into a web page.</li>
 * </ul>
 */
@Configuration
public class SpaConfig implements WebMvcConfigurer {

    static final List<String> SERVER_PREFIXES = List.of("api/", "actuator/", "oauth2/", "login/", "logout");

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());

        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(new SpaFallbackResolver());
    }

    static final class SpaFallbackResolver extends PathResourceResolver {
        @Override
        protected Resource getResource(String resourcePath, Resource location) throws IOException {
            Resource requested = location.createRelative(resourcePath);
            if (requested.exists() && requested.isReadable()) {
                return requested;
            }
            if (isServerPath(resourcePath) || looksLikeFile(resourcePath)) {
                return null;
            }
            Resource index = new ClassPathResource("static/index.html");
            return index.exists() ? index : null;
        }

        private static boolean isServerPath(String path) {
            return SERVER_PREFIXES.stream().anyMatch(path::startsWith);
        }

        /** A missing {@code /favicon.ico} or {@code /app.js} should be a 404, not the app's HTML. */
        private static boolean looksLikeFile(String path) {
            String last = path.substring(path.lastIndexOf('/') + 1);
            return last.contains(".");
        }
    }
}
