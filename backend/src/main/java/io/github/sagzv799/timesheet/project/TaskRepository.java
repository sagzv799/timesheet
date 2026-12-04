package io.github.sagzv799.timesheet.project;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TaskRepository extends JpaRepository<Task, Long> {

    List<Task> findByProjectIdOrderByNameAsc(Long projectId);

    /**
     * Tasks people can log time against, for the entry picker. A task is only usable if neither it
     * nor its project is archived: archiving a project must hide all its tasks too.
     */
    @Query("""
            select t from Task t
            where t.projectId in :projectIds
              and t.archivedAt is null
              and exists (select 1 from Project p where p.id = t.projectId and p.archivedAt is null)
            order by t.name
            """)
    List<Task> findActiveByProjectIds(Collection<Long> projectIds);
}
