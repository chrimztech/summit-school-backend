package com.summitschool.hub.service;

import com.summitschool.hub.dto.AuthRequest;
import com.summitschool.hub.dto.AuthResponse;
import com.summitschool.hub.dto.RegisterRequest;
import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.entity.UserRole;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.security.CustomUserDetails;
import com.summitschool.hub.security.JwtUtil;
import com.summitschool.hub.security.PhoneNumbers;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authManager;
    private final JwtUtil jwtUtil;
    private final AuditService auditService;
    private final PermissionService permissionService;
    private final com.summitschool.hub.security.CustomUserDetailsService userDetailsService;

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        if (userRepository.existsByEmail(req.getEmail())) {
            throw new IllegalArgumentException("Email already in use");
        }

        AppUser user = AppUser.builder()
                .email(req.getEmail())
                .passwordHash(passwordEncoder.encode(req.getPassword()))
                .fullName(req.getFullName())
                .phone(req.getPhone())
                .build();

        List<String> roles = req.getRoles() != null && !req.getRoles().isEmpty()
                ? req.getRoles()
                : List.of("ADMIN");

        List<UserRole> userRoles = roles.stream()
                .map(r -> UserRole.builder().user(user).role(r).build())
                .collect(Collectors.toList());
        user.setRoles(userRoles);

        userRepository.save(user);
        CustomUserDetails details = new CustomUserDetails(user);
        return buildResponse(details);
    }

    public AuthResponse login(AuthRequest req) {
        String identifier = req.getIdentifier() == null ? "" : req.getIdentifier().trim();
        if (PhoneNumbers.looksLikePhone(identifier)) identifier = resolvePhone(identifier, req.getPassword());
        Authentication auth = authManager.authenticate(
                new UsernamePasswordAuthenticationToken(identifier, req.getPassword()));
        CustomUserDetails details = (CustomUserDetails) auth.getPrincipal();
        auditService.log("LOGIN", "AppUser", details.getUser().getId().toString(), details.getUsername());
        return buildResponse(details);
    }

    /**
     * Turns a phone-number sign-in into the matching account's email. Formatting is ignored
     * (spaces, +260 / 0 prefix). When several accounts share the number (e.g. two parents on
     * one household phone), the password decides which one is meant.
     */
    private String resolvePhone(String phone, String password) {
        var keys = PhoneNumbers.lookupKeys(phone);
        List<AppUser> candidates = keys.isEmpty() ? List.of() : userRepository.findAllByPhoneDigits(keys);
        if (candidates.size() == 1) return candidates.get(0).getEmail();
        List<AppUser> matching = candidates.stream()
                .filter(u -> u.getPasswordHash() != null && password != null
                        && passwordEncoder.matches(password, u.getPasswordHash()))
                .toList();
        if (matching.size() == 1) return matching.get(0).getEmail();
        if (matching.size() > 1) {
            throw new IllegalArgumentException(
                    "More than one account uses this phone number. Please sign in with your email address.");
        }
        throw new BadCredentialsException("Invalid email or password");
    }

    // Current roles/permissions straight from the DB, so the app can refresh what a user may see
    // (sidebar, buttons) after an admin edits their roles — the login payload is otherwise cached
    // in the browser until the next sign-in.
    @Transactional(readOnly = true)
    public AuthResponse me(String email) {
        return buildResponse((CustomUserDetails) userDetailsService.loadUserByUsername(email));
    }

    private AuthResponse buildResponse(CustomUserDetails details) {
        String token = jwtUtil.generateToken(details);
        List<String> roles = details.getAuthorities().stream()
                .map(a -> a.getAuthority().replace("ROLE_", ""))
                .collect(Collectors.toList());
        // Resolved once here so the frontend can gate its own UI (sidebar nav, action
        // buttons) by actual granted permissions instead of hardcoded role-name lists.
        List<String> permissions = List.copyOf(permissionService.allPermissions(Set.copyOf(roles)));
        return AuthResponse.builder()
                .token(token)
                .email(details.getUsername())
                .fullName(details.getUser().getFullName())
                .userId(details.getUser().getId())
                .roles(roles)
                .permissions(permissions)
                .mustChangePassword(details.getUser().isMustChangePassword())
                .selectedAcademicYearId(details.getUser().getSelectedAcademicYear() != null
                        ? details.getUser().getSelectedAcademicYear().getId() : null)
                .build();
    }
}
