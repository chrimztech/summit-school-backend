package com.summitschool.hub.controller;

import com.summitschool.hub.entity.SchoolSetting;
import com.summitschool.hub.repository.SchoolSettingRepository;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController @RequestMapping("/settings") @RequiredArgsConstructor @Tag(name = "School Settings")
public class SettingsController {
    private final SchoolSettingRepository repo;
    private final com.summitschool.hub.service.AuditService audit;

    // Left open to all authenticated users: branding/school info is read by printed
    // documents (invoices, report cards) across roles, not just the Settings page.
    @GetMapping
    public SchoolSetting get() {
        return repo.findById(1L).orElseGet(() -> {
            SchoolSetting s = new SchoolSetting();
            s.setId(1L);
            s.setName("Summit Grove Academy");
            return repo.save(s);
        });
    }

    @PutMapping
    @PreAuthorize("@perm.has('settings:edit')")
    public SchoolSetting update(@RequestBody SettingsRequest req) {
        SchoolSetting s = get();
        if (req.name != null) s.setName(req.name);
        if (req.address != null) s.setAddress(req.address);
        if (req.city != null) s.setCity(req.city);
        if (req.district != null) s.setDistrict(req.district);
        if (req.province != null) s.setProvince(req.province);
        if (req.country != null) s.setCountry(req.country);
        if (req.poBox != null) s.setPoBox(req.poBox);
        if (req.postalCode != null) s.setPostalCode(req.postalCode);
        if (req.plotNumber != null) s.setPlotNumber(req.plotNumber);
        if (req.phone != null) s.setPhone(req.phone);
        if (req.email != null) s.setEmail(req.email);
        if (req.website != null) s.setWebsite(req.website);
        if (req.facebookUrl != null) s.setFacebookUrl(req.facebookUrl);
        if (req.motto != null) s.setMotto(req.motto);
        if (req.headTeacher != null) s.setHeadTeacher(req.headTeacher);
        if (req.headTeacherSignatureUrl != null) s.setHeadTeacherSignatureUrl(req.headTeacherSignatureUrl);
        if (req.deputyHead != null) s.setDeputyHead(req.deputyHead);
        if (req.registrationNo != null) s.setRegistrationNo(req.registrationNo);
        if (req.tpin != null) s.setTpin(req.tpin);
        if (req.currency != null) s.setCurrency(req.currency);
        if (req.logoUrl != null) s.setLogoUrl(req.logoUrl);
        if (req.bannerUrl != null) s.setBannerUrl(req.bannerUrl);
        if (req.mapUrl != null) s.setMapUrl(req.mapUrl);
        if (req.gradingScale != null) s.setGradingScale(req.gradingScale);
        // Clearable numeric fields: the settings form omits these from the payload
        // (rather than sending null) when the user blanks the input, so they must
        // be applied unconditionally to let the field actually be cleared.
        s.setEstablishedYear(req.establishedYear);
        s.setLatitude(req.latitude);
        s.setLongitude(req.longitude);
        if (req.currentAcademicYearId != null) s.setCurrentAcademicYearId(req.currentAcademicYearId);
        if (req.currentTermId != null) s.setCurrentTermId(req.currentTermId);
        return repo.save(s);
    }

    // Core screens that can never be hidden: hiding Settings or Users & roles would lock the
    // administrator out of undoing it, and Dashboard / the parent portal are landing pages.
    private static final java.util.Set<String> UNHIDEABLE =
            java.util.Set.of("/dashboard", "/portal", "/settings", "/users", "/change-password", "/profile");

    /** Hide or show modules for everyone. Persists until an administrator changes it again. */
    @PutMapping("/modules")
    @PreAuthorize("@perm.has('settings:edit')")
    public SchoolSetting updateHiddenModules(@RequestBody HiddenModulesRequest req) {
        java.util.LinkedHashSet<String> hidden = new java.util.LinkedHashSet<>();
        for (String raw : req.hidden == null ? java.util.List.<String>of() : req.hidden) {
            if (raw == null || raw.isBlank()) continue;
            String path = raw.trim().toLowerCase(java.util.Locale.ROOT);
            if (!path.matches("/[a-z0-9-]{1,40}")) throw new IllegalArgumentException("Not a module path: " + raw);
            if (UNHIDEABLE.contains(path)) throw new IllegalArgumentException(path + " can't be hidden");
            hidden.add(path);
        }
        SchoolSetting s = get();
        s.setHiddenModulesCsv(hidden.isEmpty() ? null : String.join(",", hidden));
        SchoolSetting saved = repo.save(s);
        audit.log("UPDATE_HIDDEN_MODULES", "SchoolSetting", "1", hidden.isEmpty() ? "(none)" : String.join(",", hidden));
        return saved;
    }

    public static class HiddenModulesRequest { public java.util.List<String> hidden; }

    // Dashboard content (hero image/heading/subtext/button + quick-links) is deliberately
    // hardcoded to SUPER_ADMIN rather than gated by the revocable `settings:edit` permission:
    // the user wants dashboard branding locked to the top role regardless of how a school
    // configures its other roles' permissions, so it can't be delegated away by mistake.
    @PutMapping("/dashboard")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public SchoolSetting updateDashboard(@RequestBody DashboardRequest req) {
        SchoolSetting s = get();
        s.setDashboardHeroHeading(req.heroHeading);
        s.setDashboardHeroSubtext(req.heroSubtext);
        s.setDashboardHeroImageUrl(req.heroImageUrl);
        s.setDashboardButtonLabel(req.buttonLabel);
        s.setDashboardButtonUrl(req.buttonUrl);
        s.setDashboardLinks(req.links != null ? req.links : "[]");
        s.setLoginButtonLabel(req.loginButtonLabel);
        s.setLoginButtonUrl(req.loginButtonUrl);
        return repo.save(s);
    }

    // Public landing page content — same SUPER_ADMIN-only rationale as updateDashboard above,
    // kept as its own endpoint rather than more fields bolted onto /settings/dashboard since
    // it's a genuinely separate page (the pre-login "/") with its own editor surface.
    @PutMapping("/landing")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public SchoolSetting updateLanding(@RequestBody LandingRequest req) {
        SchoolSetting s = get();
        s.setLandingHeroHeading(req.heroHeading);
        s.setLandingHeroSubtext(req.heroSubtext);
        s.setLandingHeroImages(req.heroImages != null ? req.heroImages : "[]");
        s.setLandingAboutTitle(req.aboutTitle);
        s.setLandingAboutBody(req.aboutBody);
        return repo.save(s);
    }

    @Data
    public static class LandingRequest {
        private String heroHeading;
        private String heroSubtext;
        private String heroImages;
        private String aboutTitle;
        private String aboutBody;
    }

    @Data
    public static class DashboardRequest {
        private String heroHeading;
        private String heroSubtext;
        private String heroImageUrl;
        private String buttonLabel;
        private String buttonUrl;
        private String links;
        private String loginButtonLabel;
        private String loginButtonUrl;
    }

    @Data
    public static class SettingsRequest {
        private String name;
        private String address;
        private String city;
        private String district;
        private String province;
        private String country;
        private String poBox;
        private String postalCode;
        private String plotNumber;
        private String phone;
        private String email;
        private String website;
        private String facebookUrl;
        private String motto;
        private String headTeacher;
        private String headTeacherSignatureUrl;
        private String deputyHead;
        private String registrationNo;
        private String tpin;
        private Integer establishedYear;
        private String currency;
        private String logoUrl;
        private String bannerUrl;
        private String mapUrl;
        private Double latitude;
        private Double longitude;
        private String gradingScale;
        private UUID currentAcademicYearId;
        private UUID currentTermId;
    }
}
