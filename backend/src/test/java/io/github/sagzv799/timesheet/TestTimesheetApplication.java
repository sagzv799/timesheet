package io.github.sagzv799.timesheet;

import org.springframework.boot.SpringApplication;

/** Runs the app locally against a throwaway Postgres container: {@code ./mvnw spring-boot:test-run}. */
public class TestTimesheetApplication {

    public static void main(String[] args) {
        SpringApplication.from(TimesheetApplication::main).with(TestcontainersConfiguration.class).run(args);
    }
}
