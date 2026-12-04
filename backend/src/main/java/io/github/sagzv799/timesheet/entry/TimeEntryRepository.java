package io.github.sagzv799.timesheet.entry;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TimeEntryRepository extends JpaRepository<TimeEntry, Long> {

    /** One person's entries for a date range, e.g. a week. Inclusive at both ends. */
    List<TimeEntry> findByUserIdAndWorkDateBetweenOrderByWorkDateAscIdAsc(Long userId, LocalDate from, LocalDate to);

    /** Everyone's entries for a date range, for the admin overview and export. */
    List<TimeEntry> findByWorkDateBetweenOrderByUserIdAscWorkDateAscIdAsc(LocalDate from, LocalDate to);

    /**
     * Minutes already logged by a person on a day, leaving out one entry (the one being edited; pass
     * {@code null} when creating). Used to keep a day's total at or under 24 hours.
     */
    @Query("""
            select coalesce(sum(e.minutes), 0) from TimeEntry e
            where e.userId = :userId and e.workDate = :day
              and (:excludeId is null or e.id <> :excludeId)
            """)
    int sumMinutesOnDay(Long userId, LocalDate day, Long excludeId);
}
