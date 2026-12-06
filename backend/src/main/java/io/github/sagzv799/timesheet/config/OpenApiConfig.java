package io.github.sagzv799.timesheet.config;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

/**
 * The OpenAPI document served at {@code /api/docs/openapi.json} (Swagger UI at {@code /api/docs}).
 *
 * <p>Generated from the controllers, so it can't drift from the code. This class adds what the code
 * can't say on its own: how sign-in and CSRF work, and the one error shape every endpoint uses.
 */
@Configuration
public class OpenApiConfig {

    static final String PROBLEM = "Problem";
    private static final String PROBLEM_JSON = "application/problem+json";

    @Bean
    OpenAPI timesheetOpenApi(@Value("${info.app.version:dev}") String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("Timesheet API")
                        .version(version)
                        .description("""
                                The API behind the timesheet app. The web app is its only client, and it
                                lives on the same origin.

                                **Signing in.** There are no API keys or bearer tokens. Sign in through the
                                browser (`/login`, OpenID Connect with Cognito or, locally, Keycloak); the app
                                keeps your session in the `TIMESHEET_SESSION` cookie, which JavaScript can't read.

                                **CSRF.** Every POST, PUT and DELETE must echo the `XSRF-TOKEN` cookie in an
                                `X-XSRF-TOKEN` header. "Try it out" here does that for you.

                                **Roles.** Everything under `/api` needs a signed-in member; `/api/admin/**`
                                needs an admin.

                                **Errors** are RFC 9457 problem documents (`application/problem+json`) with a
                                stable `code` to branch on and a `detail` written for people. Each operation
                                lists the codes it can return.

                                **Units.** Time is stored and sent as whole `minutes` (multiples of 15);
                                `hours` is the same value for display. Dates are `YYYY-MM-DD`, weeks start on
                                Monday.
                                """))
                .servers(List.of(new Server().url("/").description("This server")))
                .components(new Components()
                        .addSecuritySchemes("session", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name("TIMESHEET_SESSION")
                                .description("Set by signing in through the browser at /login."))
                        .addSecuritySchemes("csrf", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-XSRF-TOKEN")
                                .description("The value of the XSRF-TOKEN cookie. Needed on POST, PUT and DELETE."))
                        .addSchemas(PROBLEM, problemSchema()))
                .addSecurityItem(new SecurityRequirement().addList("session"));
    }

    /**
     * Adds to every operation the errors any of them can return, in the shared problem shape, and the
     * CSRF requirement on writes. Business-rule codes are listed in each operation's own description.
     */
    @Bean
    OperationCustomizer standardErrors() {
        return (operation, handler) -> {
            boolean read = handler.hasMethodAnnotation(GetMapping.class);
            boolean takesInput = Arrays.stream(handler.getMethodParameters()).anyMatch(p -> p.hasParameterAnnotation(
                    RequestParam.class) || p.hasParameterAnnotation(PathVariable.class) || p.hasParameterAnnotation(RequestBody.class));
            boolean namesSomething = Arrays.stream(handler.getMethodParameters())
                    .anyMatch(p -> p.hasParameterAnnotation(PathVariable.class));
            ApiResponses responses = operation.getResponses();
            if (takesInput) {
                putIfAbsent(responses, "400", "The request is invalid (`validation`, `malformed_request`, or a rule's own code).");
            }
            putIfAbsent(responses, "401", "Not signed in (`signed_out`).");
            putIfAbsent(responses, "403", read
                    ? "Signed in, but not allowed (`forbidden`)."
                    : "Not allowed (`forbidden`), or the CSRF token is missing or stale (`csrf`).");
            if (namesSomething) {
                putIfAbsent(responses, "404", "No such thing, or not yours to see (`not_found`).");
            }
            if (!read) {
                putIfAbsent(responses, "409", "A rule says no, or the data changed since you read it. See the codes above.");
                operation.addSecurityItem(new SecurityRequirement().addList("session").addList("csrf"));
            }
            return operation;
        };
    }

    private static void putIfAbsent(ApiResponses responses, String status, String description) {
        if (!responses.containsKey(status)) {
            responses.addApiResponse(status, new ApiResponse().description(description)
                    .content(new Content().addMediaType(PROBLEM_JSON,
                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM)))));
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema<?> problemSchema() {
        Schema fieldProblem = new ObjectSchema()
                .addProperty("field", new StringSchema().example("duration"))
                .addProperty("message", new StringSchema().example("must not be blank"));
        return new ObjectSchema()
                .description("An RFC 9457 problem document. Branch on `code`; show `detail` to people.")
                .properties(Map.of(
                        "status", new IntegerSchema().example(409),
                        "code", new StringSchema().example("week_submitted").description("Stable, for code to branch on."),
                        "title", new StringSchema().example("Conflict"),
                        "detail", new StringSchema().example("This week has been submitted. Ask an admin to reopen it."),
                        "instance", new StringSchema().example("/api/entries"),
                        "errors", new ArraySchema().items(fieldProblem)
                                .description("Only on `validation`: which fields, and why.")))
                .required(List.of("status", "code", "detail"));
    }
}
