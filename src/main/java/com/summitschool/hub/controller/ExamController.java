package com.summitschool.hub.controller;

import com.summitschool.hub.entity.Exam;
import com.summitschool.hub.entity.Mark;
import com.summitschool.hub.entity.Pupil;
import com.summitschool.hub.entity.Subject;
import com.summitschool.hub.entity.enums.AssessmentType;
import com.summitschool.hub.repository.*;
import com.summitschool.hub.service.ClassScopeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/exams")
@RequiredArgsConstructor
@Tag(name = "Exams & Marks")
public class ExamController {

    private final ExamRepository examRepo;
    private final MarkRepository markRepo;
    private final PupilRepository pupilRepo;
    private final SubjectRepository subjectRepo;
    private final TermRepository termRepo;
    private final ClassScopeService scopeService;

    // exams:view alone (without :manage) previously granted no access at all — every
    // endpoint including these GETs was gated behind :manage, so a role deliberately given
    // view-only rights via Roles & Permissions was silently blocked from viewing anything.
    @PreAuthorize("@perm.has('exams:view') or @perm.has('exams:manage')")
    @GetMapping
    public List<Exam> list(@RequestParam(required = false) UUID termId) {
        if (termId != null) return examRepo.findByTerm_IdOrderByExamDateDesc(termId);
        return examRepo.findAllByOrderByExamDateDesc();
    }

    @PreAuthorize("@perm.has('exams:view') or @perm.has('exams:manage')")
    @GetMapping("/{id}")
    public Exam getById(@PathVariable UUID id) {
        return examRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Exam not found"));
    }

    @PreAuthorize("@perm.has('exams:manage')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Exam create(@RequestBody ExamRequest req) {
        Exam exam = Exam.builder()
                .name(req.getName())
                .examDate(req.getExamDate())
                .outOf(req.getOutOf() > 0 ? req.getOutOf() : 100)
                .weight(req.getWeight() > 0 ? req.getWeight() : 1.0)
                .assessmentType(req.getAssessmentType())
                .build();
        if (req.getTermId() != null) {
            termRepo.findById(req.getTermId()).ifPresent(exam::setTerm);
        }
        return examRepo.save(exam);
    }

    @PreAuthorize("@perm.has('exams:manage')")
    @PutMapping("/{id}")
    public Exam update(@PathVariable UUID id, @RequestBody ExamRequest req) {
        Exam exam = examRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Exam not found"));
        exam.setName(req.getName());
        exam.setExamDate(req.getExamDate());
        if (req.getOutOf() > 0) exam.setOutOf(req.getOutOf());
        if (req.getWeight() > 0) exam.setWeight(req.getWeight());
        return examRepo.save(exam);
    }

    @PreAuthorize("@perm.has('exams:manage')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { examRepo.deleteById(id); }

    // Marks endpoints — exams themselves are school-wide, but a restricted teacher may only
    // see/enter marks for pupils in the class(es) they teach.
    @PreAuthorize("@perm.has('exams:view') or @perm.has('exams:manage')")
    @GetMapping("/{examId}/marks")
    public List<Mark> getMarks(@PathVariable UUID examId, Authentication auth) {
        List<Mark> marks = markRepo.findByExamId(examId);
        Set<UUID> scope = scopeService.restrictedClassIds(auth);
        if (scope == null) return marks;
        // Teachers see their classes; a Head of Department also sees their department's
        // subjects in every class.
        Set<UUID> headed = scopeService.headedDepartmentIds(auth);
        return marks.stream().filter(m ->
                (m.getPupil().getSchoolClass() != null && scope.contains(m.getPupil().getSchoolClass().getId()))
                || (m.getSubject().getDepartment() != null && headed.contains(m.getSubject().getDepartment().getId())))
                .toList();
    }

    @PreAuthorize("@perm.has('exams:manage')")
    @PostMapping("/{examId}/marks")
    @ResponseStatus(HttpStatus.CREATED)
    public Mark addMark(@PathVariable UUID examId, @RequestBody MarkRequest req, Authentication auth) {
        Exam exam = examRepo.findById(examId).orElseThrow(() -> new EntityNotFoundException("Exam not found"));
        Pupil pupil = pupilRepo.findById(req.getPupilId()).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        Subject subject = subjectRepo.findById(req.getSubjectId()).orElseThrow(() -> new EntityNotFoundException("Subject not found"));
        // Primary: the class teacher enters every subject. Secondary: only the teacher assigned
        // to this subject in this class (admin-tier always).
        scopeService.assertCanEnterMark(auth, pupil.getSchoolClass(), subject.getId());

        Mark mark = markRepo.findByPupilIdAndExamIdAndSubjectId(pupil.getId(), examId, subject.getId())
                .orElse(new Mark());
        mark.setPupil(pupil);
        mark.setExam(exam);
        mark.setSubject(subject);
        mark.setScore(req.getScore());
        mark.setComment(req.getComment());
        return markRepo.save(mark);
    }

    @Data
    public static class ExamRequest {
        private String name;
        private UUID termId;
        private AssessmentType assessmentType;
        private LocalDate examDate;
        private int outOf;
        private double weight;
    }

    @Data
    public static class MarkRequest {
        private UUID pupilId;
        private UUID subjectId;
        private double score;
        private String comment;
    }
}
