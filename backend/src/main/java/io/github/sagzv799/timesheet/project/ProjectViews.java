package io.github.sagzv799.timesheet.project;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The JSON shapes of the project endpoints. */
public final class ProjectViews {

    private ProjectViews() {
    }

    public record TaskView(long id, String name, boolean archived) {
        static TaskView of(Task task) {
            return new TaskView(task.getId(), task.getName(), task.isArchived());
        }
    }

    public record ProjectView(long id, String code, String name, String client, boolean billable, boolean archived,
            List<TaskView> tasks) {

        static ProjectView of(ProjectService.ProjectWithTasks p) {
            return of(p.project(), p.tasks());
        }

        static ProjectView of(Project project, List<Task> tasks) {
            return new ProjectView(project.getId(), project.getCode(), project.getName(), project.getClient(),
                    project.isBillable(), project.isArchived(), tasks.stream().map(TaskView::of).toList());
        }
    }

    public record CreateProject(
            // Same rule as the database's check; lower case is accepted and upper-cased.
            @NotBlank @Pattern(regexp = "(?i)^[A-Z0-9][A-Z0-9-]{1,19}$",
                    message = "2 to 20 letters, digits or dashes, starting with a letter or digit") String code,
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Size(max = 100) String client,
            @NotNull Boolean billable) {
    }

    public record UpdateProject(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Size(max = 100) String client,
            @NotNull Boolean billable) {
    }

    public record TaskRequest(@NotBlank @Size(max = 100) String name) {
    }
}
