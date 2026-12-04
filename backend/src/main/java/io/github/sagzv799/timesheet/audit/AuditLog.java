package io.github.sagzv799.timesheet.audit;

import java.time.Clock;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the audit trail.
 *
 * <p>{@link Propagation#MANDATORY}: recording only works inside the caller's transaction, and fails
 * loudly if there isn't one. So a change and its audit row always commit together or roll back
 * together; there is no code path that saves one without the other.
 *
 * <p>Callers pass a snapshot record (for example {@code TimeEntry.snapshot()}), not the entity itself.
 * A snapshot is a fixed, deliberate list of fields, so what ends up in the log doesn't silently change
 * when someone adds a getter to an entity.
 */
@Service
public class AuditLog {

    private final AuditEntryRepository entries;
    private final JsonMapper json;
    private final Clock clock;

    public AuditLog(AuditEntryRepository entries, JsonMapper json, Clock clock) {
        this.entries = entries;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param actorId who made the change; {@code null} when the system did (e.g. creating a user at first sign-in)
     * @param before  the row before the change; {@code null} for a create
     * @param after   the row after the change; {@code null} for a delete
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEntry record(Long actorId, AuditSubject subject, Long subjectId, AuditAction action,
            Object before, Object after) {
        if (before == null && after == null) {
            throw new IllegalArgumentException("An audit entry needs a before or an after");
        }
        return entries.save(new AuditEntry(actorId, subject.dbName(), subjectId, action,
                toJson(before), toJson(after), clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEntry created(Long actorId, AuditSubject subject, Long subjectId, Object after) {
        return record(actorId, subject, subjectId, AuditAction.CREATE, null, after);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEntry updated(Long actorId, AuditSubject subject, Long subjectId, Object before, Object after) {
        return record(actorId, subject, subjectId, AuditAction.UPDATE, before, after);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEntry deleted(Long actorId, AuditSubject subject, Long subjectId, Object before) {
        return record(actorId, subject, subjectId, AuditAction.DELETE, before, null);
    }

    /** The full history of one row, oldest first. */
    @Transactional(readOnly = true)
    public List<AuditEntry> historyOf(AuditSubject subject, Long subjectId) {
        return entries.findByEntityAndEntityIdOrderByIdAsc(subject.dbName(), subjectId);
    }

    private String toJson(Object snapshot) {
        return snapshot == null ? null : json.writeValueAsString(snapshot);
    }
}
