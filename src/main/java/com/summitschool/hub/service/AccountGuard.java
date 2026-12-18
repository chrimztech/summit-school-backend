package com.summitschool.hub.service;

import com.summitschool.hub.entity.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Staff and parent records can (re)provision a login, and when one already exists for that
 * email they overwrite its password. Without a check, anyone with staff:manage or
 * guardians:manage could type a more senior user's email (e.g. the super admin's) into a
 * staff/parent record and take over that account.
 */
@Component
@RequiredArgsConstructor
public class AccountGuard {

    private final PermissionService perm;

    /** Call before changing an existing login (password, email, name, roles) from a staff/parent record. */
    public void assertMayModify(AppUser target) {
        Set<String> callerRoles = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).map(a -> a.replaceFirst("^ROLE_", ""))
                .collect(Collectors.toSet());
        Set<String> targetRoles = target.getRoles().stream().map(r -> r.getRole()).collect(Collectors.toSet());

        if (targetRoles.contains("SUPER_ADMIN") && !callerRoles.contains("SUPER_ADMIN")) {
            throw new AccessDeniedException("Only a super administrator can change a super administrator's account.");
        }
        // "Outranks" = holds any permission the caller doesn't: a deputy may manage a teacher's
        // login, but not the head teacher's.
        boolean targetOutranksCaller = !perm.allPermissions(callerRoles)
                .containsAll(perm.allPermissions(targetRoles));
        if (targetOutranksCaller && !perm.has("users:manage")) {
            throw new AccessDeniedException("That email belongs to an account with roles you don't hold — "
                    + "ask a user administrator to reset its password.");
        }
    }
}
