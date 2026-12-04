package io.github.sagzv799.timesheet.timesheet;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TimesheetRepository extends JpaRepository<Timesheet, Long> {

    Optional<Timesheet> findByUserIdAndWeekStart(Long userId, LocalDate weekStart);

    /** All weeks starting within a range, for the admin overview. */
    List<Timesheet> findByWeekStartBetween(LocalDate from, LocalDate to);
}
