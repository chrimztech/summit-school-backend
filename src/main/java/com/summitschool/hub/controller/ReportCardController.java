package com.summitschool.hub.controller;

import com.summitschool.hub.entity.Pupil;
import com.summitschool.hub.entity.ReportCardRemark;
import com.summitschool.hub.entity.Term;
import com.summitschool.hub.repository.PupilRepository;
import com.summitschool.hub.repository.ReportCardRemarkRepository;
import com.summitschool.hub.repository.TermRepository;
import com.summitschool.hub.service.ClassScopeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/report-cards/remarks")
@RequiredArgsConstructor
@Tag(name = "Report Card Remarks")
@PreAuthorize("@perm.has('report_cards:view')")
public class ReportCardController {

    private final ReportCardRemarkRepository remarkRepo;
    private final PupilRepository pupilRepo;
    private final TermRepository termRepo;
    private final ClassScopeService scopeService;

    @GetMapping
    public ReportCardRemark get(@RequestParam UUID pupilId, @RequestParam UUID termId, Authentication auth) {
        assertPupilInScope(pupilId, auth);
        return remarkRepo.findByPupilIdAndTermId(pupilId, termId).orElse(null);
    }

    @PutMapping
    public ReportCardRemark save(@RequestBody RemarkRequest req, Authentication auth) {
        // Writing the class-teacher remark belongs to the class teacher, not to every secondary
        // subject teacher who can view the class, so check the narrower "form class" scope.
        Set<UUID> form = scopeService.formClassIds(auth);
        if (form != null) {
            Pupil p = pupilRepo.findById(req.getPupilId()).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
            if (p.getSchoolClass() == null || !form.contains(p.getSchoolClass().getId()))
                throw new org.springframework.security.access.AccessDeniedException(
                        "Only the class teacher can write this pupil's report card remark.");
        }
        ReportCardRemark remark = remarkRepo.findByPupilIdAndTermId(req.getPupilId(), req.getTermId())
                .orElseGet(() -> {
                    Pupil pupil = pupilRepo.findById(req.getPupilId())
                            .orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
                    Term term = termRepo.findById(req.getTermId())
                            .orElseThrow(() -> new EntityNotFoundException("Term not found"));
                    return ReportCardRemark.builder().pupil(pupil).term(term).build();
                });
        // A class-scoped teacher is the "class teacher" for their own class's pupils, so their
        // remark is theirs to set — but nothing stopped them from also overwriting the head
        // teacher's remark, which defeats the point of having two separately-attributed
        // signatures on the report card. Only an unrestricted (admin-tier) caller may set it;
        // a restricted caller's value for that field is silently dropped, not just left blank,
        // so a class teacher can't accidentally clear a head teacher's existing remark either.
        remark.setClassTeacherRemark(req.getClassTeacherRemark());
        if (!scopeService.isRestricted(auth)) {
            remark.setHeadTeacherRemark(req.getHeadTeacherRemark());
        }
        return remarkRepo.save(remark);
    }

    private void assertPupilInScope(UUID pupilId, Authentication auth) {
        Set<UUID> scope = scopeService.restrictedClassIds(auth);
        if (scope == null) return;
        Pupil pupil = pupilRepo.findById(pupilId).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        scopeService.assertInScope(scope, pupil.getSchoolClass() != null ? pupil.getSchoolClass().getId() : null);
    }

    @Data
    public static class RemarkRequest {
        private UUID pupilId;
        private UUID termId;
        private String classTeacherRemark;
        private String headTeacherRemark;
    }
}
