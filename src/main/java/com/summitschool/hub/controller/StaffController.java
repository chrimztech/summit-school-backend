package com.summitschool.hub.controller;

import com.summitschool.hub.dto.PageResponse;
import com.summitschool.hub.dto.StaffRequest;
import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.entity.Staff;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.repository.StaffRepository;
import com.summitschool.hub.service.StaffAccountService;
import com.summitschool.hub.service.StaffService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/staff")
@RequiredArgsConstructor
@Tag(name = "Staff")
@PreAuthorize("@perm.has('staff:view')")
public class StaffController {

    private final StaffService staffService;
    private final StaffRepository staffRepo;
    private final AppUserRepository userRepo;
    private final StaffAccountService staffAccountService;

    @GetMapping
    public PageResponse<Staff> list(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return staffService.search(q, page, size);
    }

    @GetMapping("/all")
    public List<Staff> all() { return staffService.getAll(); }

    @GetMapping("/teachers")
    public List<Staff> teachers() { return staffService.getTeachers(); }

    @GetMapping("/me")
    public Staff me(@AuthenticationPrincipal UserDetails principal) {
        AppUser user = userRepo.findByEmail(principal.getUsername()).orElse(null);
        if (user == null) return null;
        return staffRepo.findByUserId(user.getId()).orElse(null);
    }

    @GetMapping("/{id}")
    public Staff getById(@PathVariable UUID id) { return staffService.getById(id); }

    @PreAuthorize("@perm.has('staff:manage')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Staff create(@Valid @RequestBody StaffRequest req) { return staffService.create(req); }

    @PreAuthorize("@perm.has('staff:manage')")
    @PutMapping("/{id}")
    public Staff update(@PathVariable UUID id, @Valid @RequestBody StaffRequest req) {
        return staffService.update(id, req);
    }

    @PreAuthorize("@perm.has('staff:manage')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { staffService.delete(id); }

    @PreAuthorize("@perm.has('staff:manage')")
    @PostMapping("/{id}/account")
    public Staff provisionAccount(@PathVariable UUID id, @RequestBody AccountRequest req) {
        return staffAccountService.provision(id, req.getTemporaryPassword());
    }

    @Data
    public static class AccountRequest {
        private String temporaryPassword;
    }
}
