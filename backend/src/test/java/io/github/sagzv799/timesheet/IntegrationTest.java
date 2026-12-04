package io.github.sagzv799.timesheet;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * The whole app against a real Postgres, with the local sign-in settings (Keycloak) but without the
 * sample data. Every test class using this shares one Spring context and one database container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {
}
