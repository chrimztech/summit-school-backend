package com.summitschool.hub.controller;

import com.summitschool.hub.entity.*;
import com.summitschool.hub.repository.*;
import com.summitschool.hub.service.AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * "My profile": every signed-in user (any role, no extra permission) can read their own
 * account and the staff or parent record linked to it, and update their own contact details.
 * Employment and identity fields (name, email, staff no, salary, role) stay admin-managed.
 */
@RestController
@RequestMapping("/profile/me")
@RequiredArgsConstructor
@Tag(name = "My profile")
public class ProfileController {

    private final AppUserRepository userRepo;
    private final StaffRepository staffRepo;
    private final GuardianRepository guardianRepo;
    private final GuardianPupilRepository guardianPupilRepo;
    private final SchoolClassRepository classRepo;
    private final AuditService audit;

    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "The signed-in user's own profile")
    public Map<String, Object> get(@AuthenticationPrincipal UserDetails principal) {
        AppUser user = currentUser(principal);
        Map<String, Object> out = new LinkedHashMap<>();

        Map<String, Object> account = new LinkedHashMap<>();
        account.put("id", user.getId());
        account.put("email", user.getEmail());
        account.put("fullName", user.getFullName());
        account.put("phone", user.getPhone());
        account.put("avatarUrl", user.getAvatarUrl());
        account.put("roles", user.getRoles().stream().map(UserRole::getRole).toList());
        account.put("createdAt", user.getCreatedAt());
        out.put("account", account);

        Staff staff = staffRepo.findByUserId(user.getId()).orElse(null);
        if (staff != null) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", staff.getId());
            s.put("staffNo", staff.getStaffNo());
            s.put("fullName", staff.getFullName());
            s.put("gender", staff.getGender());
            s.put("dob", staff.getDob());
            s.put("phone", staff.getPhone());
            s.put("address", staff.getAddress());
            s.put("nextOfKin", staff.getNextOfKin());
            s.put("photoUrl", staff.getPhotoUrl());
            s.put("roleCategory", staff.getRoleCategory());
            s.put("employmentType", staff.getEmploymentType());
            s.put("dateJoined", staff.getDateJoined());
            s.put("contractEndDate", staff.getContractEndDate());
            s.put("qualifications", staff.getQualifications());
            s.put("isTeacher", staff.isTeacher());
            s.put("status", staff.getStatus());
            s.put("bankName", staff.getBankName());
            s.put("bankAccount", mask(staff.getBankAccount()));
            out.put("staff", s);
        }
        List<Map<String, Object>> classes = new ArrayList<>();
        for (SchoolClass c : classRepo.findByClassTeacherUserId(user.getId())) {
            classes.add(Map.of("id", c.getId(), "name", label(c)));
        }
        out.put("classes", classes);

        Guardian g = guardianRepo.findByUserId(user.getId()).orElse(null);
        if (g != null) {
            Map<String, Object> gm = new LinkedHashMap<>();
            gm.put("id", g.getId());
            gm.put("fullName", g.getFullName());
            gm.put("relationship", g.getRelationship());
            gm.put("phone", g.getPhone());
            gm.put("address", g.getAddress());
            gm.put("occupation", g.getOccupation());
            out.put("guardian", gm);
            List<Map<String, Object>> children = new ArrayList<>();
            for (GuardianPupil gp : guardianPupilRepo.findByGuardianId(g.getId())) {
                Pupil p = gp.getPupil();
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("id", p.getId());
                pm.put("fullName", p.getFullName());
                pm.put("admissionNo", p.getAdmissionNo());
                pm.put("className", p.getSchoolClass() != null ? label(p.getSchoolClass()) : null);
                children.add(pm);
            }
            out.put("children", children);
        }
        return out;
    }

    @PutMapping
    @Transactional
    @Operation(summary = "Update the signed-in user's own contact details")
    public Map<String, Object> update(@AuthenticationPrincipal UserDetails principal, @RequestBody UpdateReq req) {
        AppUser user = currentUser(principal);
        if (req.getPhone() != null) {
            String phone = req.getPhone().trim();
            if (StringUtils.hasText(phone) && !phone.matches("[+0-9 ()-]{6,20}")) {
                throw new IllegalArgumentException("Enter a valid phone number");
            }
            // Phone doubles as a sign-in name but need not be unique: households often share one
            // number, and AuthService.login uses the password to tell those accounts apart.
            user.setPhone(StringUtils.hasText(phone) ? phone : null);
        }
        if (req.getPhotoUrl() != null) user.setAvatarUrl(blankToNull(req.getPhotoUrl()));
        userRepo.save(user);

        staffRepo.findByUserId(user.getId()).ifPresent(st -> {
            if (req.getPhone() != null) st.setPhone(user.getPhone());
            if (req.getAddress() != null) st.setAddress(blankToNull(req.getAddress()));
            if (req.getNextOfKin() != null) st.setNextOfKin(blankToNull(req.getNextOfKin()));
            if (req.getPhotoUrl() != null) st.setPhotoUrl(blankToNull(req.getPhotoUrl()));
            staffRepo.save(st);
        });
        guardianRepo.findByUserId(user.getId()).ifPresent(g -> {
            if (req.getPhone() != null) g.setPhone(user.getPhone());
            if (req.getAddress() != null) g.setAddress(blankToNull(req.getAddress()));
            if (req.getOccupation() != null) g.setOccupation(blankToNull(req.getOccupation()));
            guardianRepo.save(g);
        });
        audit.log("UPDATE_OWN_PROFILE", "AppUser", user.getId().toString(), user.getEmail());
        return get(principal);
    }

    private AppUser currentUser(UserDetails principal) {
        return userRepo.findByEmail(principal.getUsername())
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
    }

    private static String label(SchoolClass c) {
        return c.getName() + (StringUtils.hasText(c.getStream()) ? " " + c.getStream() : "");
    }

    private static String mask(String account) {
        if (!StringUtils.hasText(account)) return null;
        String t = account.trim();
        return t.length() <= 4 ? "****" : "****" + t.substring(t.length() - 4);
    }

    private static String blankToNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    @Data
    public static class UpdateReq {
        private String phone;
        private String address;
        private String nextOfKin;
        private String occupation;
        private String photoUrl;
    }
}
