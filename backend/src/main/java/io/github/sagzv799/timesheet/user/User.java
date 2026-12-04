package io.github.sagzv799.timesheet.user;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * A person who logs time. Never deleted: deactivate instead, so their entries keep pointing at someone real.
 * Identity comes from the sign-in provider (issuer + subject); the email is for display and admin lists.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role = Role.MEMBER;

    @Column(name = "oidc_issuer", nullable = false, updatable = false)
    private String oidcIssuer;

    @Column(name = "oidc_subject", nullable = false, updatable = false)
    private String oidcSubject;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected User() {
        // for JPA
    }

    public User(String email, String name, String oidcIssuer, String oidcSubject) {
        this.email = email;
        this.name = name;
        this.oidcIssuer = oidcIssuer;
        this.oidcSubject = oidcSubject;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public void changeRole(Role role) {
        this.role = role;
    }

    /** Sign-in profile details can change at the provider; keep ours current. */
    public void updateProfile(String email, String name) {
        this.email = email;
        this.name = name;
    }

    public void deactivate() {
        active = false;
    }

    public void activate() {
        active = true;
    }

    /** What the audit log records about a user. */
    public record Snapshot(Long id, String email, String name, Role role, boolean active) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, email, name, role, active);
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
    }

    public Role getRole() {
        return role;
    }

    public String getOidcIssuer() {
        return oidcIssuer;
    }

    public String getOidcSubject() {
        return oidcSubject;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
