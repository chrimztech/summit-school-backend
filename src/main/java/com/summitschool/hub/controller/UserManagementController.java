package com.summitschool.hub.controller;

import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.entity.UserRole;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.repository.GuardianRepository;
import com.summitschool.hub.repository.StaffRepository;
import com.summitschool.hub.repository.RoleRepository;
import com.summitschool.hub.service.AuditService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/admin/users")
@RequiredArgsConstructor
@Tag(name = "User Management")
@PreAuthorize("@perm.has('users:manage')")
public class UserManagementController {

    private final AppUserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final StaffRepository staffRepo;
    private final GuardianRepository guardianRepo;

    private static final String SUPER_ADMIN = "SUPER_ADMIN";
    private static final int MIN_PASSWORD = 8;

    // users:manage is held by HEAD_TEACHER and ADMIN too. Without these guards any of them could
    // mint a SUPER_ADMIN, promote themselves, or reset/demote/delete the real super admin —
    // i.e. take over the whole system. Only a SUPER_ADMIN may touch SUPER_ADMIN accounts.
    private boolean callerIsSuperAdmin() {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + SUPER_ADMIN));
    }

    private boolean isSuperAdmin(AppUser u) {
        return u.getRoles().stream().anyMatch(r -> SUPER_ADMIN.equals(r.getRole()));
    }

    private void requireSuperAdminToTouch(AppUser target) {
        if (isSuperAdmin(target) && !callerIsSuperAdmin()) {
            throw new AccessDeniedException("Only a super administrator can change a super administrator's account.");
        }
    }

    private void requireSuperAdminToGrant(Collection<String> roles) {
        if (roles.contains(SUPER_ADMIN) && !callerIsSuperAdmin()) {
            throw new AccessDeniedException("Only a super administrator can grant the SUPER_ADMIN role.");
        }
    }

    private boolean isSelf(AppUser target) {
        return target.getEmail().equalsIgnoreCase(SecurityContextHolder.getContext().getAuthentication().getName());
    }

    private static void requireStrongEnough(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("Password must be at least " + MIN_PASSWORD + " characters");
        }
    }

    @GetMapping
    public List<UserDto> list() {
        return userRepo.findAll().stream().map(this::toDto).collect(Collectors.toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserDto create(@RequestBody CreateUserReq req) {
        if (req.getEmail() == null || req.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (userRepo.existsByEmail(req.getEmail().trim())) {
            throw new IllegalArgumentException("Email already in use");
        }
        requireStrongEnough(req.getPassword());
        AppUser user = AppUser.builder()
                .email(req.getEmail().trim())
                .passwordHash(passwordEncoder.encode(req.getPassword()))
                .fullName(req.getFullName())
                .mustChangePassword(true)
                .build();
        List<String> roles = req.getRoles() != null && !req.getRoles().isEmpty()
                ? req.getRoles()
                : List.of("TEACHER");
        List<String> resolved = roles.stream().map(this::resolveRoleName).distinct().toList();
        requireSuperAdminToGrant(resolved);
        List<UserRole> userRoles = resolved.stream()
                .map(r -> UserRole.builder().user(user).role(r).build())
                .collect(Collectors.toList());
        user.setRoles(userRoles);
        AppUser saved = userRepo.save(user);
        audit.log("CREATE_USER", "AppUser", saved.getId().toString(), saved.getEmail());
        return toDto(saved);
    }

    @PutMapping("/{id}/roles")
    public UserDto updateRoles(@PathVariable UUID id, @RequestBody RolesReq req) {
        AppUser user = userRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("User not found"));
        List<String> resolved = req.getRoles() == null ? List.of()
                : req.getRoles().stream().map(this::resolveRoleName).distinct().toList();
        requireSuperAdminToTouch(user);
        requireSuperAdminToGrant(resolved);
        if (isSuperAdmin(user) && !resolved.contains(SUPER_ADMIN) && userRepo.countUsersWithRole(SUPER_ADMIN) <= 1) {
            throw new IllegalArgumentException("This is the only super administrator — make someone else a super administrator first.");
        }
        user.getRoles().clear();
        for (String r : resolved) {
            user.getRoles().add(UserRole.builder().user(user).role(r).build());
        }
        UserDto dto = toDto(userRepo.save(user));
        audit.log("UPDATE_ROLES", "AppUser", id.toString(), null);
        return dto;
    }

    // Any role — system or admin-created custom — can be assigned to a user as long as
    // it exists in the roles table; that table is what access checks now consult (see
    // PermissionService), so a custom role like "MANAGER" gets real access once it has
    // permissions configured, instead of failing to assign at all.
    private String resolveRoleName(String requested) {
        String normalized = requested.trim().toUpperCase().replaceAll("\\s+", "_");
        if (!roleRepo.existsByName(normalized)) {
            throw new IllegalArgumentException("\"" + requested + "\" is not a known role. " +
                    "Create it first under Users & Roles → Roles & Permissions.");
        }
        return normalized;
    }

    @PostMapping("/{id}/reset-password")
    public void resetPassword(@PathVariable UUID id, @RequestBody ResetPasswordReq req) {
        AppUser user = userRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("User not found"));
        requireSuperAdminToTouch(user);
        requireStrongEnough(req.getPassword());
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        // The reset-password dialog's own copy tells the admin "the user will be prompted to
        // change this password on their next login" — this flag is what actually makes that
        // true. Staff/Guardian account resets (StaffAccountService, GuardianAccountService)
        // already set it; this generic AppUser path was the one that didn't.
        user.setMustChangePassword(true);
        userRepo.save(user);
        audit.log("RESET_PASSWORD", "AppUser", id.toString(), null);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable UUID id) {
        AppUser user = userRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("User not found"));
        if (isSelf(user)) throw new IllegalArgumentException("You can't delete your own account.");
        requireSuperAdminToTouch(user);
        if (isSuperAdmin(user) && userRepo.countUsersWithRole(SUPER_ADMIN) <= 1) {
            throw new IllegalArgumentException("This is the only super administrator and can't be deleted.");
        }
        // Staff/guardian records keep a plain user_id (no FK) — unlink so they don't point at a
        // deleted login, and so a fresh login can be provisioned for them later.
        staffRepo.findByUserId(id).ifPresent(st -> { st.setUserId(null); staffRepo.save(st); });
        guardianRepo.findByUserId(id).ifPresent(g -> { g.setUserId(null); guardianRepo.save(g); });
        userRepo.delete(user);
        audit.log("DELETE_USER", "AppUser", id.toString(), null);
    }

    private UserDto toDto(AppUser u) {
        UserDto dto = new UserDto();
        dto.setId(u.getId().toString());
        dto.setEmail(u.getEmail());
        dto.setFullName(u.getFullName());
        dto.setCreatedAt(u.getCreatedAt() != null ? u.getCreatedAt().toString() : null);
        dto.setRoles(u.getRoles().stream().map(UserRole::getRole).collect(Collectors.toList()));
        dto.setMustChangePassword(u.isMustChangePassword());
        return dto;
    }

    @Data public static class UserDto {
        private String id, email, fullName, createdAt;
        private List<String> roles;
        private boolean mustChangePassword;
    }

    @Data public static class CreateUserReq {
        private String email, password, fullName;
        private List<String> roles;
    }

    @Data public static class RolesReq {
        private List<String> roles;
    }

    @Data public static class ResetPasswordReq {
        private String password;
    }
}
