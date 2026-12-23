package com.fhirplatform.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Application user. Passwords are stored as BCrypt hashes.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "account_locked", nullable = false)
    private boolean accountLocked = false;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount = 0;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private Set<Role> roles = new HashSet<>();

    protected User() {}

    public User(String email, String passwordHash, String firstName, String lastName) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.firstName = firstName;
        this.lastName = lastName;
    }

    // --- Getters ---
    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public boolean isEnabled() { return enabled; }
    public boolean isAccountLocked() { return accountLocked; }
    public int getFailedLoginCount() { return failedLoginCount; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public Instant getLockedUntil() { return lockedUntil; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Set<Role> getRoles() { return roles; }

    // --- Mutators ---
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void setAccountLocked(boolean locked) { this.accountLocked = locked; }
    public void setFailedLoginCount(int count) { this.failedLoginCount = count; }
    public void setLastLoginAt(Instant at) { this.lastLoginAt = at; }
    public void setLockedUntil(Instant until) { this.lockedUntil = until; }
    public void setUpdatedAt(Instant at) { this.updatedAt = at; }
    public void addRole(Role role) { this.roles.add(role); }
    public void replaceRole(Role role) {
        this.roles.clear();
        this.roles.add(role);
    }

    /**
     * @return true if the account is currently locked and the lock has not expired.
     */
    public boolean isCurrentlyLocked() {
        if (!accountLocked) return false;
        if (lockedUntil == null) return true;
        return Instant.now().isBefore(lockedUntil);
    }
}
