package io.github.sagzv799.timesheet.project;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.project.ProjectViews.ProjectView;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** What anyone signed in can log time against: active projects with their active tasks. */
@Tag(name = "Projects", description = "What time can be logged against.")
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService service;

    public ProjectController(ProjectService service) {
        this.service = service;
    }

    @Operation(summary = "Active projects and their active tasks", description = "Sorted by code. Archived projects and tasks are left out: no new time can go on them.")
    @GetMapping
    public List<ProjectView> active() {
        return service.active().stream().map(ProjectView::of).toList();
    }
}
