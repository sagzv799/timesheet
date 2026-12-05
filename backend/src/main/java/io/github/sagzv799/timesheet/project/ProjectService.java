package io.github.sagzv799.timesheet.project;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;

/**
 * Projects and their tasks: what time is logged against. Everyone reads the active ones; admins change
 * them. Nothing is ever deleted, only archived, so old entries keep pointing at something real. Every
 * change is audited with the admin who made it.
 */
@Service
public class ProjectService {

    /** The picker's view: an active project with its active tasks. */
    public record ProjectWithTasks(Project project, List<Task> tasks) {
    }

    private final ProjectRepository projects;
    private final TaskRepository tasks;
    private final AuditLog audit;
    private final Clock clock;

    public ProjectService(ProjectRepository projects, TaskRepository tasks, AuditLog audit, Clock clock) {
        this.projects = projects;
        this.tasks = tasks;
        this.audit = audit;
        this.clock = clock;
    }

    // ---- reading -------------------------------------------------------------------------------------

    /** What people can log time against: active projects, each with its active tasks. Two queries. */
    @Transactional(readOnly = true)
    public List<ProjectWithTasks> active() {
        List<Project> active = projects.findByArchivedAtIsNullOrderByCodeAsc();
        Map<Long, List<Task>> byProject = tasks.findActiveByProjectIds(ids(active)).stream()
                .collect(Collectors.groupingBy(Task::getProjectId));
        return active.stream().map(p -> new ProjectWithTasks(p, byProject.getOrDefault(p.getId(), List.of()))).toList();
    }

    /** Everything, archived included, for the admin screen. */
    @Transactional(readOnly = true)
    public List<ProjectWithTasks> all() {
        List<Project> all = projects.findAllByOrderByCodeAsc();
        Map<Long, List<Task>> byProject = tasks.findByProjectIdInOrderByNameAsc(ids(all)).stream()
                .collect(Collectors.groupingBy(Task::getProjectId));
        return all.stream().map(p -> new ProjectWithTasks(p, byProject.getOrDefault(p.getId(), List.of()))).toList();
    }

    // ---- projects ------------------------------------------------------------------------------------

    @Transactional
    public Project createProject(long adminId, String code, String name, String client, boolean billable) {
        String normalisedCode = code.strip().toUpperCase(Locale.ROOT);
        if (projects.findByCode(normalisedCode).isPresent()) {
            throw ApiException.conflict("duplicate_code", "There's already a project with code " + normalisedCode + ".");
        }
        Project project = projects.saveAndFlush(new Project(normalisedCode, name.strip(), client.strip(), billable));
        audit.created(adminId, AuditSubject.PROJECT, project.getId(), project.snapshot());
        return project;
    }

    /** Name, client and billable can change; the code can't (it's typed in quick entry and in exports). */
    @Transactional
    public Project updateProject(long adminId, long projectId, String name, String client, boolean billable) {
        Project project = project(projectId);
        return changeProject(adminId, project, p -> {
            p.rename(name.strip(), client.strip(), billable);
            return p;
        });
    }

    @Transactional
    public Project archiveProject(long adminId, long projectId) {
        return changeProject(adminId, project(projectId), p -> {
            p.archive(clock.instant());
            return p;
        });
    }

    @Transactional
    public Project unarchiveProject(long adminId, long projectId) {
        return changeProject(adminId, project(projectId), p -> {
            p.unarchive();
            return p;
        });
    }

    // ---- tasks ---------------------------------------------------------------------------------------

    @Transactional
    public Task createTask(long adminId, long projectId, String name) {
        project(projectId); // 404 if there's no such project
        String clean = name.strip();
        if (tasks.existsByProjectIdAndNameIgnoreCase(projectId, clean)) {
            throw ApiException.conflict("duplicate_task", "This project already has a task called " + clean + ".");
        }
        Task task = tasks.saveAndFlush(new Task(projectId, clean));
        audit.created(adminId, AuditSubject.TASK, task.getId(), task.snapshot());
        return task;
    }

    @Transactional
    public Task renameTask(long adminId, long taskId, String name) {
        Task task = task(taskId);
        String clean = name.strip();
        if (!clean.equalsIgnoreCase(task.getName()) && tasks.existsByProjectIdAndNameIgnoreCase(task.getProjectId(), clean)) {
            throw ApiException.conflict("duplicate_task", "This project already has a task called " + clean + ".");
        }
        return changeTask(adminId, task, t -> {
            t.rename(clean);
            return t;
        });
    }

    @Transactional
    public Task archiveTask(long adminId, long taskId) {
        return changeTask(adminId, task(taskId), t -> {
            t.archive(clock.instant());
            return t;
        });
    }

    @Transactional
    public Task unarchiveTask(long adminId, long taskId) {
        return changeTask(adminId, task(taskId), t -> {
            t.unarchive();
            return t;
        });
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private Project project(long id) {
        return projects.findById(id).orElseThrow(() -> ApiException.notFound("Project"));
    }

    private Task task(long id) {
        return tasks.findById(id).orElseThrow(() -> ApiException.notFound("Task"));
    }

    /** Applies a change and audits it, but only if something actually changed. */
    private Project changeProject(long adminId, Project project, Function<Project, Project> change) {
        Project.Snapshot before = project.snapshot();
        change.apply(project);
        Project.Snapshot after = project.snapshot();
        if (!after.equals(before)) {
            projects.flush();
            audit.record(adminId, AuditSubject.PROJECT, project.getId(), AuditAction.UPDATE, before, after);
        }
        return project;
    }

    private Task changeTask(long adminId, Task task, Function<Task, Task> change) {
        Task.Snapshot before = task.snapshot();
        change.apply(task);
        Task.Snapshot after = task.snapshot();
        if (!after.equals(before)) {
            tasks.flush();
            audit.record(adminId, AuditSubject.TASK, task.getId(), AuditAction.UPDATE, before, after);
        }
        return task;
    }

    private static List<Long> ids(List<Project> list) {
        return list.stream().map(Project::getId).toList();
    }
}
