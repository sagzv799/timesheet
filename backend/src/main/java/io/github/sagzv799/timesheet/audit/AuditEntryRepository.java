package io.github.sagzv799.timesheet.audit;

import java.util.List;

import org.springframework.data.repository.Repository;

/**
 * Deliberately not a JpaRepository: the audit log is append-only, so there is no update or delete to
 * offer. (The database blocks them too.)
 */
public interface AuditEntryRepository extends Repository<AuditEntry, Long> {

    AuditEntry save(AuditEntry entry);

    long count();

    /** The full history of one row, oldest first. */
    List<AuditEntry> findByEntityAndEntityIdOrderByIdAsc(String entity, Long entityId);
}
