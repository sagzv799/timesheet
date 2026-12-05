package io.github.sagzv799.timesheet.project;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.project.ProjectViews.ProjectView;

/** What anyone signed in can log time against: active projects with their active tasks. */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService service;

    public ProjectController(ProjectService service) {
        this.service = service;
    }

    @GetMapping
    public List<ProjectView> active() {
        return service.active().stream().map(ProjectView::of).toList();
    }
}
