package io.github.sagzv799.timesheet.project;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.auth.AppUser;
import io.github.sagzv799.timesheet.project.ProjectViews.CreateProject;
import io.github.sagzv799.timesheet.project.ProjectViews.ProjectView;
import io.github.sagzv799.timesheet.project.ProjectViews.TaskRequest;
import io.github.sagzv799.timesheet.project.ProjectViews.TaskView;
import io.github.sagzv799.timesheet.project.ProjectViews.UpdateProject;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Managing projects and tasks. Under {@code /api/admin}, so only admins get here (SecurityConfig).
 * Archiving, never deleting: entries already logged keep pointing at something real.
 */
@Tag(name = "Admin: projects and tasks", description = "Projects and tasks are archived, never deleted: logged time keeps pointing at them.")
@RestController
@RequestMapping("/api/admin")
public class ProjectAdminController {

    private final ProjectService service;
    private final TaskRepository tasks;

    public ProjectAdminController(ProjectService service, TaskRepository tasks) {
        this.service = service;
        this.tasks = tasks;
    }

    @Operation(summary = "Every project and task", description = "Archived ones included.")
    @GetMapping("/projects")
    public List<ProjectView> all() {
        return service.all().stream().map(ProjectView::of).toList();
    }

    @Operation(summary = "Create a project", description = "`code` is 2 to 20 letters, digits or dashes, stored in upper case. Audited. Refusals: 400 `validation`; 409 `duplicate_code`.")
    @ApiResponse(responseCode = "201", description = "Created.", useReturnTypeSchema = true)
    @PostMapping("/projects")
    public ResponseEntity<ProjectView> create(@AuthenticationPrincipal AppUser admin, @Valid @RequestBody CreateProject body) {
        Project project = service.createProject(admin.getUserId(), body.code(), body.name(), body.client(), body.billable());
        return ResponseEntity.created(URI.create("/api/admin/projects/" + project.getId()))
                .body(ProjectView.of(project, List.of()));
    }

    @Operation(summary = "Change a project", description = "Name, client and billable; the code never changes. Audited.")
    @PutMapping("/projects/{id}")
    public ProjectView update(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody UpdateProject body) {
        return view(service.updateProject(admin.getUserId(), id, body.name(), body.client(), body.billable()));
    }

    @Operation(summary = "Archive a project", description = "No new time can be logged on it or its tasks. Audited.")
    @PostMapping("/projects/{id}/archive")
    public ProjectView archive(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return view(service.archiveProject(admin.getUserId(), id));
    }

    @Operation(summary = "Unarchive a project", description = "Audited.")
    @PostMapping("/projects/{id}/unarchive")
    public ProjectView unarchive(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return view(service.unarchiveProject(admin.getUserId(), id));
    }

    @Operation(summary = "Add a task", description = "Audited. Refusals: 409 `duplicate_task`.")
    @ApiResponse(responseCode = "201", description = "Created.", useReturnTypeSchema = true)
    @PostMapping("/projects/{id}/tasks")
    public ResponseEntity<TaskView> createTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody TaskRequest body) {
        Task task = service.createTask(admin.getUserId(), id, body.name());
        return ResponseEntity.created(URI.create("/api/admin/tasks/" + task.getId())).body(TaskView.of(task));
    }

    @Operation(summary = "Rename a task", description = "Audited. Refusals: 409 `duplicate_task`.")
    @PutMapping("/tasks/{id}")
    public TaskView renameTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody TaskRequest body) {
        return TaskView.of(service.renameTask(admin.getUserId(), id, body.name()));
    }

    @Operation(summary = "Archive a task", description = "Audited.")
    @PostMapping("/tasks/{id}/archive")
    public TaskView archiveTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return TaskView.of(service.archiveTask(admin.getUserId(), id));
    }

    @Operation(summary = "Unarchive a task", description = "Audited.")
    @PostMapping("/tasks/{id}/unarchive")
    public TaskView unarchiveTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return TaskView.of(service.unarchiveTask(admin.getUserId(), id));
    }

    private ProjectView view(Project project) {
        return ProjectView.of(project, tasks.findByProjectIdOrderByNameAsc(project.getId()));
    }
}
