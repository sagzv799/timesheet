package io.github.sagzv799.timesheet.entry;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.github.sagzv799.timesheet.rules.Durations;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The JSON shapes of the time entry endpoints. */
public final class EntryViews {

    private EntryViews() {
    }

    /** Duration as typed ("1.5", "1:30", "90m"); the server reads and rounds it. */
    public record EntryRequest(
            @NotNull Long projectId,
            @NotNull Long taskId,
            @NotNull LocalDate date,
            @NotBlank String duration,
            @Size(max = 500) String note) {

        TimeEntryService.EntryInput input() {
            return new TimeEntryService.EntryInput(projectId, taskId, date, duration, note);
        }
    }

    /** An edit says which version of the entry it was based on. */
    public record EntryUpdate(
            @NotNull Long projectId,
            @NotNull Long taskId,
            @NotNull LocalDate date,
            @NotBlank String duration,
            @Size(max = 500) String note,
            @NotNull Long version) {

        TimeEntryService.EntryInput input() {
            return new TimeEntryService.EntryInput(projectId, taskId, date, duration, note);
        }
    }

    /** {@code hours} is for display (two decimals); {@code minutes} is what's stored and what to compute with. */
    public record EntryView(long id, long userId, long projectId, long taskId, LocalDate date, int minutes,
            BigDecimal hours, String note, long version) {

        public static EntryView of(TimeEntry e) {
            return new EntryView(e.getId(), e.getUserId(), e.getProjectId(), e.getTaskId(), e.getWorkDate(),
                    e.getMinutes(), Durations.toHours(e.getMinutes()), e.getNote(), e.getVersion());
        }
    }
}
