package io.github.sagzv799.timesheet.project;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/** A client engagement time is billed to. Archived, never deleted, so old entries stay valid. */
@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Short typeable code, e.g. ACME. Unique. */
    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String client;

    @Column(nullable = false)
    private boolean billable = true;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Project() {
        // for JPA
    }

    public Project(String code, String name, String client, boolean billable) {
        this.code = code;
        this.name = name;
        this.client = client;
        this.billable = billable;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public void rename(String name, String client, boolean billable) {
        this.name = name;
        this.client = client;
        this.billable = billable;
    }

    public void archive(Instant at) {
        if (archivedAt == null) {
            archivedAt = at;
        }
    }

    public void unarchive() {
        archivedAt = null;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    /** What the audit log records about a project. */
    public record Snapshot(Long id, String code, String name, String client, boolean billable, Instant archivedAt) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, code, name, client, billable, archivedAt);
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getClient() {
        return client;
    }

    public boolean isBillable() {
        return billable;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
