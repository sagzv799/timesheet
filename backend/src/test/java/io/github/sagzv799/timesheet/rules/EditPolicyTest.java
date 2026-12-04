package io.github.sagzv799.timesheet.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.rules.EditPolicy.Decision;
import io.github.sagzv799.timesheet.rules.EditPolicy.Denied;
import io.github.sagzv799.timesheet.rules.EditPolicy.Reason;
import io.github.sagzv799.timesheet.rules.EditPolicy.Slot;

class EditPolicyTest {

    static final long ALICE = 1;
    static final long BOB = 2;
    static final long ADMIN = 99;

    static final LocalDate LOCKED_THROUGH = LocalDate.of(2026, 11, 30);
    static final LocalDate LOCK_DAY = LOCKED_THROUGH;                 // on the lock date: locked
    static final LocalDate DAY_AFTER_LOCK = LOCKED_THROUGH.plusDays(1); // first editable day
    static final LocalDate WELL_AFTER = LocalDate.of(2026, 12, 9);

    /**
     * Every combination that matters, as one table. Columns: who acts, whose entry, which day, is that
     * week submitted, is there a lock, expected outcome (ALLOWED or the denial reason).
     */
    @ParameterizedTest(name = "[{index}] {0} on {1}''s entry, {2}, submitted={3}, lock={4} → {5}")
    @CsvSource({
            // owner, open week, no lock: the everyday case
            "ALICE, ALICE, WELL_AFTER,     false, false, ALLOWED",
            // owner, after the lock: fine
            "ALICE, ALICE, DAY_AFTER_LOCK, false, true,  ALLOWED",
            "ALICE, ALICE, WELL_AFTER,     false, true,  ALLOWED",
            // owner, on or before the lock date: locked
            "ALICE, ALICE, LOCK_DAY,       false, true,  PERIOD_LOCKED",
            // owner, submitted week
            "ALICE, ALICE, WELL_AFTER,     true,  false, WEEK_SUBMITTED",
            "ALICE, ALICE, WELL_AFTER,     true,  true,  WEEK_SUBMITTED",
            // locked AND submitted: the lock is the reason given, it's the permanent one
            "ALICE, ALICE, LOCK_DAY,       true,  true,  PERIOD_LOCKED",
            // someone else's entry, as a member: never, whatever the week's state
            "BOB,   ALICE, WELL_AFTER,     false, false, NOT_OWNER",
            "BOB,   ALICE, WELL_AFTER,     true,  false, NOT_OWNER",
            "BOB,   ALICE, LOCK_DAY,       false, true,  NOT_OWNER",
            // admin on someone else's entry: allowed only where the owner could
            "ADMIN, ALICE, WELL_AFTER,     false, false, ALLOWED",
            "ADMIN, ALICE, DAY_AFTER_LOCK, false, true,  ALLOWED",
            "ADMIN, ALICE, WELL_AFTER,     true,  false, WEEK_SUBMITTED",
            "ADMIN, ALICE, LOCK_DAY,       false, true,  PERIOD_LOCKED",
            // admin on their own entry: same rules as anyone
            "ADMIN, ADMIN, LOCK_DAY,       false, true,  PERIOD_LOCKED",
            "ADMIN, ADMIN, WELL_AFTER,     true,  false, WEEK_SUBMITTED",
    })
    void decides(String actor, String owner, String day, boolean submitted, boolean locked, String expected) {
        Decision decision = EditPolicy.check(actor(actor), new Slot(id(owner), day(day), submitted), lock(locked));
        assertThat(outcome(decision)).isEqualTo(expected);
    }

    @Nested
    class Moving {

        final Actor alice = new Actor(ALICE, false);
        final Slot openWeek = new Slot(ALICE, WELL_AFTER, false);
        final Slot submittedWeek = new Slot(ALICE, WELL_AFTER.plusWeeks(1), true);
        final Slot lockedDay = new Slot(ALICE, LOCK_DAY, false);

        @Test
        void withinAnOpenWeekIsAllowed() {
            Slot sameWeekOtherDay = new Slot(ALICE, WELL_AFTER.plusDays(1), false);
            assertThat(EditPolicy.checkMove(alice, openWeek, sameWeekOtherDay, lock(true)).allowed()).isTrue();
        }

        @Test
        void outOfASubmittedWeekIsDenied() {
            // Otherwise "move it to next week" would be a way to delete from a submitted week.
            assertThat(outcome(EditPolicy.checkMove(alice, submittedWeek, openWeek, lock(false))))
                    .isEqualTo("WEEK_SUBMITTED");
        }

        @Test
        void intoASubmittedWeekIsDenied() {
            assertThat(outcome(EditPolicy.checkMove(alice, openWeek, submittedWeek, lock(false))))
                    .isEqualTo("WEEK_SUBMITTED");
        }

        @Test
        void intoOrOutOfALockedPeriodIsDenied() {
            assertThat(outcome(EditPolicy.checkMove(alice, openWeek, lockedDay, lock(true)))).isEqualTo("PERIOD_LOCKED");
            assertThat(outcome(EditPolicy.checkMove(alice, lockedDay, openWeek, lock(true)))).isEqualTo("PERIOD_LOCKED");
        }

        @Test
        void anEntryCannotChangeOwner() {
            Slot bobs = new Slot(BOB, WELL_AFTER, false);
            assertThatThrownBy(() -> EditPolicy.checkMove(new Actor(ADMIN, true), openWeek, bobs, lock(false)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void everyReasonHasAMessageForTheUser() {
        for (Reason reason : Reason.values()) {
            assertThat(reason.message()).isNotBlank();
        }
    }

    // ---- helpers ----

    private static String outcome(Decision decision) {
        return switch (decision) {
            case EditPolicy.Allowed a -> "ALLOWED";
            case Denied d -> d.reason().name();
        };
    }

    private static Actor actor(String name) {
        return new Actor(id(name), name.equals("ADMIN"));
    }

    private static long id(String name) {
        return switch (name) {
            case "ALICE" -> ALICE;
            case "BOB" -> BOB;
            case "ADMIN" -> ADMIN;
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static LocalDate day(String name) {
        return switch (name) {
            case "LOCK_DAY" -> LOCK_DAY;
            case "DAY_AFTER_LOCK" -> DAY_AFTER_LOCK;
            case "WELL_AFTER" -> WELL_AFTER;
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static Optional<LocalDate> lock(boolean locked) {
        return locked ? Optional.of(LOCKED_THROUGH) : Optional.empty();
    }
}
