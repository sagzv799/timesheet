package io.github.sagzv799.timesheet.project;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    Optional<Project> findByCode(String code);

    /** Everything, archived included, for the admin screen. */
    List<Project> findAllByOrderByCodeAsc();

    /** What people can log time against. */
    List<Project> findByArchivedAtIsNullOrderByCodeAsc();
}
