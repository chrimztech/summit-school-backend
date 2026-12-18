package com.brightminds.school.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "app_users")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name")
    private String fullName;

    @Column(name = "phone")
    private String phone;

    @Column(name = "avatar_url")
    private String avatarUrl;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "must_change_password")
    @Builder.Default
    private boolean mustChangePassword = false;

    // Self-service "forgot password" — a single-use, time-limited token mailed to the user
    // (see PasswordResetService). Null/expired means no reset is in progress.
    @Column(name = "reset_token")
    private String resetToken;

    @Column(name = "reset_token_expires_at")
    private Instant resetTokenExpiresAt;

    // The academic year this user last chose to view app-wide (dashboard year switcher) —
    // persisted per-account so it follows them across devices/logins instead of resetting
    // every session. Null means no preference saved yet (frontend falls back to the current
    // academic year).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "selected_academic_year_id")
    private AcademicYear selectedAcademicYear;

    // orphanRemoval is required here, not just cascade=ALL: UserManagementController's
    // role-update endpoint does roles.clear() + re-add on an existing user, and UserRole.user
    // is NOT NULL — without orphanRemoval, Hibernate tries to null out the removed rows'
    // user_id instead of deleting them, which violates that constraint and makes every role
    // change (anything but the very first assignment) fail.
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @Builder.Default
    private List<UserRole> roles = new ArrayList<>();
}
