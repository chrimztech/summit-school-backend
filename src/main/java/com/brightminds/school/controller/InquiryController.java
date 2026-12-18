package com.brightminds.school.controller;

import com.brightminds.school.entity.AcademicYear;
import com.brightminds.school.entity.Inquiry;
import com.brightminds.school.repository.AcademicYearRepository;
import com.brightminds.school.repository.InquiryRepository;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

// Staff-facing management of inquiries submitted through the public landing page. The
// anonymous submission endpoint itself lives on PublicController (POST /public/inquiries,
// permitAll) — kept separate from this authenticated /inquiries path so the two very
// different trust levels never share a single @PreAuthorize-guarded method.
@RestController
@RequestMapping("/inquiries")
@RequiredArgsConstructor
@Tag(name = "Inquiries")
public class InquiryController {
    private final InquiryRepository repo;
    private final AcademicYearRepository yearRepo;

    @PreAuthorize("@perm.has('inquiries:view') or @perm.has('inquiries:manage')")
    @GetMapping
    public List<Inquiry> list(@RequestParam(required = false) UUID academicYearId) {
        List<Inquiry> all = repo.findAllByOrderByCreatedAtDesc();
        if (academicYearId == null) return all;
        AcademicYear year = yearRepo.findById(academicYearId)
                .orElseThrow(() -> new EntityNotFoundException("Academic year not found"));
        return all.stream().filter(i -> {
            if (i.getCreatedAt() == null) return false;
            var d = i.getCreatedAt().atZone(ZoneOffset.UTC).toLocalDate();
            return !d.isBefore(year.getStartDate()) && !d.isAfter(year.getEndDate());
        }).toList();
    }

    @PreAuthorize("@perm.has('inquiries:manage')")
    @PatchMapping("/{id}/read")
    public Inquiry markRead(@PathVariable UUID id) {
        Inquiry i = repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Inquiry not found"));
        i.setRead(true);
        return repo.save(i);
    }

    @PreAuthorize("@perm.has('inquiries:manage')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        repo.deleteById(id);
    }
}
