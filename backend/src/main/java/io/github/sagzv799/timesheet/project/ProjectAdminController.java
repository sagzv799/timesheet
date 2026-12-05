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

/**
 * Managing projects and tasks. Under {@code /api/admin}, so only admins get here (SecurityConfig).
 * Archiving, never deleting: entries already logged keep pointing at something real.
 */
@RestController
@RequestMapping("/api/admin")
public class ProjectAdminController {

    private final ProjectService service;
    private final TaskRepository tasks;

    public ProjectAdminController(ProjectService service, TaskRepository tasks) {
        this.service = service;
        this.tasks = tasks;
    }

    @GetMapping("/projects")
    public List<ProjectView> all() {
        return service.all().stream().map(ProjectView::of).toList();
    }

    @PostMapping("/projects")
    public ResponseEntity<ProjectView> create(@AuthenticationPrincipal AppUser admin, @Valid @RequestBody CreateProject body) {
        Project project = service.createProject(admin.getUserId(), body.code(), body.name(), body.client(), body.billable());
        return ResponseEntity.created(URI.create("/api/admin/projects/" + project.getId()))
                .body(ProjectView.of(project, List.of()));
    }

    @PutMapping("/projects/{id}")
    public ProjectView update(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody UpdateProject body) {
        return view(service.updateProject(admin.getUserId(), id, body.name(), body.client(), body.billable()));
    }

    @PostMapping("/projects/{id}/archive")
    public ProjectView archive(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return view(service.archiveProject(admin.getUserId(), id));
    }

    @PostMapping("/projects/{id}/unarchive")
    public ProjectView unarchive(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return view(service.unarchiveProject(admin.getUserId(), id));
    }

    @PostMapping("/projects/{id}/tasks")
    public ResponseEntity<TaskView> createTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody TaskRequest body) {
        Task task = service.createTask(admin.getUserId(), id, body.name());
        return ResponseEntity.created(URI.create("/api/admin/tasks/" + task.getId())).body(TaskView.of(task));
    }

    @PutMapping("/tasks/{id}")
    public TaskView renameTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id,
            @Valid @RequestBody TaskRequest body) {
        return TaskView.of(service.renameTask(admin.getUserId(), id, body.name()));
    }

    @PostMapping("/tasks/{id}/archive")
    public TaskView archiveTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return TaskView.of(service.archiveTask(admin.getUserId(), id));
    }

    @PostMapping("/tasks/{id}/unarchive")
    public TaskView unarchiveTask(@AuthenticationPrincipal AppUser admin, @PathVariable long id) {
        return TaskView.of(service.unarchiveTask(admin.getUserId(), id));
    }

    private ProjectView view(Project project) {
        return ProjectView.of(project, tasks.findByProjectIdOrderByNameAsc(project.getId()));
    }
}
