package io.github.sagzv799.timesheet.rules;

import java.time.LocalDate;
import java.util.Optional;

/**
 * The one place that decides whether a time entry may be created, changed or deleted.
 *
 * <p>Rules, checked in this order (the first one that fails is the reason given):
 * <ol>
 *   <li><b>Ownership.</b> You can only touch your own entries. Admins may touch anyone's, so they can fix
 *       mistakes, but only where the owner still could (rules 2 and 3 apply to them too). Every admin
 *       change is audited with the admin as the actor.</li>
 *   <li><b>Period lock.</b> Nothing on or before the "books closed through" date can change, for anyone.
 *       Finance closed those books; reopening a week doesn't reopen them.</li>
 *   <li><b>Submitted week.</b> A submitted week is frozen until an admin reopens it.</li>
 * </ol>
 *
 * <p>The lock is checked before the week status because it is the stronger, permanent reason: telling
 * someone "your week is submitted" invites them to ask for a reopen that wouldn't help.
 *
 * <p>Pure function of its inputs: callers look up the week's status and the lock and pass them in.
 */
public final class EditPolicy {

    private EditPolicy() {
    }

    /** Who is asking. */
    public record Actor(long userId, boolean admin) {
    }

    /** The state of one date for one owner: is that week submitted? */
    public record Slot(long ownerId, LocalDate date, boolean weekSubmitted) {
    }

    public enum Reason {
        NOT_OWNER("You can only change your own time."),
        PERIOD_LOCKED("This date is in a closed period and can't be changed."),
        WEEK_SUBMITTED("This week has been submitted. Ask an admin to reopen it.");

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    public sealed interface Decision permits Allowed, Denied {
        default boolean allowed() {
            return this instanceof Allowed;
        }
    }

    public record Allowed() implements Decision {
    }

    public record Denied(Reason reason) implements Decision {
    }

    private static final Allowed ALLOWED = new Allowed();

    /**
     * May {@code actor} create, change or delete an entry in {@code slot}?
     *
     * @param lockedThrough the period lock, if finance has set one
     */
    public static Decision check(Actor actor, Slot slot, Optional<LocalDate> lockedThrough) {
        if (actor.userId() != slot.ownerId() && !actor.admin()) {
            return new Denied(Reason.NOT_OWNER);
        }
        if (lockedThrough.isPresent() && !slot.date().isAfter(lockedThrough.get())) {
            return new Denied(Reason.PERIOD_LOCKED);
        }
        if (slot.weekSubmitted()) {
            return new Denied(Reason.WEEK_SUBMITTED);
        }
        return ALLOWED;
    }

    /**
     * May {@code actor} move an entry from one date to another (or change it in place, when both are the
     * same)? Both ends must be editable: otherwise moving an entry out of a submitted week would be a
     * back door for deleting from it, and moving one in would be a back door for adding.
     */
    public static Decision checkMove(Actor actor, Slot from, Slot to, Optional<LocalDate> lockedThrough) {
        if (from.ownerId() != to.ownerId()) {
            throw new IllegalArgumentException("An entry can't change owner");
        }
        Decision leaving = check(actor, from, lockedThrough);
        return leaving.allowed() ? check(actor, to, lockedThrough) : leaving;
    }
}
