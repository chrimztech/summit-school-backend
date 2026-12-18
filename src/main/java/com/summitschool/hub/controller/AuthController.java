package com.summitschool.hub.controller;

import com.summitschool.hub.dto.AuthRequest;
import com.summitschool.hub.dto.AuthResponse;
import com.summitschool.hub.dto.RegisterRequest;
import com.summitschool.hub.entity.AcademicYear;
import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.repository.AcademicYearRepository;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.service.AuthService;
import com.summitschool.hub.service.RateLimiterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;
    private final AppUserRepository userRepo;
    private final AcademicYearRepository yearRepo;
    private final PasswordEncoder passwordEncoder;
    private final RateLimiterService rateLimiter;

    private static final int LOGIN_MAX_ATTEMPTS = 5;
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a new user")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return authService.register(req);
    }

    @PostMapping("/login")
    @Operation(summary = "Login and receive JWT token")
    public AuthResponse login(@Valid @RequestBody AuthRequest req, HttpServletRequest httpRequest) {
        // Keyed by IP + identifier together, not IP alone — a whole school behind one NAT
        // gateway shares a single public IP, so an IP-only key would let one person's failed
        // attempts lock every other staff member out of logging in.
        String key = "login:" + RateLimiterService.clientIp(httpRequest) + ":"
                + (req.getIdentifier() == null ? "" : req.getIdentifier().trim().toLowerCase());
        if (!rateLimiter.tryConsume(key, LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many login attempts. Please wait a few minutes and try again.");
        }
        return authService.login(req);
    }

    @GetMapping("/me")
    @Operation(summary = "Current user's roles and permissions (refreshed from the database)")
    public AuthResponse me(@AuthenticationPrincipal UserDetails principal) {
        return authService.me(principal.getUsername());
    }

    @PostMapping("/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Change own password (authenticated)")
    public void changePassword(@AuthenticationPrincipal UserDetails principal,
                               @Valid @RequestBody ChangePasswordReq req) {
        AppUser user = userRepo.findByEmail(principal.getUsername())
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setMustChangePassword(false);
        userRepo.save(user);
    }

    @Data
    public static class ChangePasswordReq {
        @NotBlank
        @Size(min = 8)
        private String password;
    }

    // The app-wide year switcher (dashboard + header) reads/writes this so the choice
    // follows the user across devices and logins instead of resetting every session.
    @PutMapping("/me/selected-year")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Set the academic year this user is currently viewing app-wide")
    public void setSelectedYear(@AuthenticationPrincipal UserDetails principal,
                                @RequestBody SelectedYearReq req) {
        AppUser user = userRepo.findByEmail(principal.getUsername())
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
        if (req.getAcademicYearId() == null) {
            user.setSelectedAcademicYear(null);
        } else {
            AcademicYear year = yearRepo.findById(req.getAcademicYearId())
                    .orElseThrow(() -> new EntityNotFoundException("Academic year not found"));
            user.setSelectedAcademicYear(year);
        }
        userRepo.save(user);
    }

    @Data
    public static class SelectedYearReq {
        private UUID academicYearId;
    }
}
