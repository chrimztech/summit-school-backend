package com.summitschool.hub.repository;

import com.summitschool.hub.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    Optional<AppUser> findByEmail(String email);
    // No findByPhone: phone isn't unique (shared household numbers), so an Optional lookup would
    // throw "query did not return a unique result". Use findAllByPhoneDigits.

    /** Accounts whose phone, reduced to digits, equals any of the given digit-only keys. */
    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value =
            "select * from app_users where phone is not null "
            + "and regexp_replace(phone, '[^0-9]', '', 'g') in (:keys)")
    java.util.List<AppUser> findAllByPhoneDigits(
            @org.springframework.data.repository.query.Param("keys") java.util.Collection<String> keys);
    boolean existsByEmail(String email);
    Optional<AppUser> findByResetToken(String resetToken);

    @org.springframework.data.jpa.repository.Query(
            "select count(distinct ur.user.id) from UserRole ur where ur.role = :role")
    long countUsersWithRole(@org.springframework.data.repository.query.Param("role") String role);
}
