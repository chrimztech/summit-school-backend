package com.summitschool.hub.controller;

import com.summitschool.hub.entity.enums.AssessmentType;
import com.summitschool.hub.repository.MarkRepository;
import com.summitschool.hub.service.ClassScopeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/**
 * Results trends across terms, computed the same way as term report cards: a pupil's subject
 * score for a term is the mean percentage of that term's Test 1 / Test 2 / Mid Term / End of Term
 * marks, the pupil's term average is the mean of their subject scores, and a pupil passes with a
 * term average of 50% or more. Teachers only see the classes they teach.
 */
@RestController
@RequestMapping("/exams/analysis")
@RequiredArgsConstructor
@Tag(name = "Exams & Marks")
public class ResultsAnalysisController {

    static final double PASS_MARK = 50.0;
    private static final List<AssessmentType> TERM_TYPES = List.of(
            AssessmentType.TEST_1, AssessmentType.TEST_2, AssessmentType.MID_TERM, AssessmentType.END_OF_TERM);

    private final MarkRepository markRepo;
    private final ClassScopeService scopeService;
    private final com.summitschool.hub.repository.TeacherSubjectRepository assignmentRepo;
    private final com.summitschool.hub.repository.DepartmentRepository departmentRepo;

    /**
     * Department results for secondary classes, term by term: each department's average and
     * pass rate, each subject's, and each subject-in-a-class with the teacher(s) assigned to it.
     * A pupil's department score for a term is the mean of their subject scores in that
     * department's subjects. Administrators see every department; a Head of Department sees
     * their own; anyone else is refused.
     */
    @PreAuthorize("@perm.has('exams:view') or @perm.has('exams:manage')")
    @GetMapping("/departments")
    public List<DepartmentResult> departments(Authentication auth) {
        Set<UUID> allowed = null; // null = all departments
        if (scopeService.isRestricted(auth)) {
            allowed = scopeService.headedDepartmentIds(auth);
            if (allowed.isEmpty())
                throw new org.springframework.security.access.AccessDeniedException(
                        "Department analysis is for administrators and Heads of Department.");
        }

        // Who teaches each subject in each class.
        Map<String, List<String>> teachers = new HashMap<>();
        for (var ts : assignmentRepo.findAllFetched())
            teachers.computeIfAbsent(ts.getSubject().getId() + ":" + ts.getSchoolClass().getId(), k -> new ArrayList<>())
                    .add(ts.getTeacher().getFullName());

        // department -> term -> accumulated
        Map<UUID, DeptAcc> depts = new LinkedHashMap<>();
        for (Object[] r : markRepo.findDepartmentRows(TERM_TYPES)) {
            UUID deptId = (UUID) r[10];
            if (allowed != null && !allowed.contains(deptId)) continue;
            int outOf = r[14] == null ? 100 : ((Number) r[14]).intValue();
            if (outOf <= 0) outOf = 100;
            double pct = ((Number) r[13]).doubleValue() / outOf * 100.0;
            DeptAcc d = depts.computeIfAbsent(deptId, id -> new DeptAcc(id, (String) r[11]));
            DeptTermAcc t = d.terms.computeIfAbsent((UUID) r[0],
                    id -> new DeptTermAcc(id, (String) r[1], (LocalDate) r[2], (String) r[3]));
            UUID classId = (UUID) r[4];
            UUID subjectId = (UUID) r[8];
            String stream = (String) r[6];
            t.classNames.putIfAbsent(classId, r[5] + (stream != null && !stream.isBlank() ? " " + stream : ""));
            t.classLevels.putIfAbsent(classId, r[7] == null ? 0 : ((Number) r[7]).intValue());
            t.subjectNames.putIfAbsent(subjectId, (String) r[9]);
            UUID pupilId = (UUID) r[12];
            t.pupilClass.put(pupilId, classId);
            t.scores.computeIfAbsent(pupilId, k -> new HashMap<>())
                    .computeIfAbsent(subjectId, k -> new ArrayList<>()).add(pct);
        }

        // Departments with no results yet still appear (so a HOD sees theirs).
        for (var dep : departmentRepo.findAllByOrderByNameAsc())
            if (allowed == null || allowed.contains(dep.getId()))
                depts.putIfAbsent(dep.getId(), new DeptAcc(dep.getId(), dep.getName()));

        return depts.values().stream()
                .sorted(Comparator.comparing((DeptAcc d) -> d.name, String.CASE_INSENSITIVE_ORDER))
                .map(d -> new DepartmentResult(d.id, d.name, d.terms.values().stream()
                        .sorted(Comparator.comparing((DeptTermAcc t) -> t.start))
                        .map(t -> t.summarise(teachers)).toList()))
                .toList();
    }

    private static final class DeptAcc {
        final UUID id; final String name;
        final Map<UUID, DeptTermAcc> terms = new HashMap<>();
        DeptAcc(UUID id, String name) { this.id = id; this.name = name; }
    }

    private static final class DeptTermAcc {
        final UUID id; final String name; final LocalDate start; final String yearName;
        final Map<UUID, Map<UUID, List<Double>>> scores = new HashMap<>(); // pupil -> subject -> pcts
        final Map<UUID, UUID> pupilClass = new HashMap<>();
        final Map<UUID, String> classNames = new HashMap<>();
        final Map<UUID, Integer> classLevels = new HashMap<>();
        final Map<UUID, String> subjectNames = new HashMap<>();

        DeptTermAcc(UUID id, String name, LocalDate start, String yearName) {
            this.id = id; this.name = name; this.start = start; this.yearName = yearName;
        }

        DeptTerm summarise(Map<String, List<String>> teachers) {
            List<Double> pupilAvgs = new ArrayList<>();
            Map<UUID, List<Double>> bySubject = new HashMap<>();
            Map<String, List<Double>> bySubjectClass = new HashMap<>();
            scores.forEach((pupil, subj) -> {
                List<Double> mine = new ArrayList<>();
                subj.forEach((subjectId, pcts) -> {
                    double a = mean(pcts);
                    mine.add(a);
                    bySubject.computeIfAbsent(subjectId, k -> new ArrayList<>()).add(a);
                    bySubjectClass.computeIfAbsent(subjectId + ":" + pupilClass.get(pupil), k -> new ArrayList<>()).add(a);
                });
                pupilAvgs.add(mean(mine));
            });
            List<DeptSubject> subjects = bySubject.entrySet().stream().map(e -> {
                UUID subjectId = e.getKey();
                List<DeptClass> classes = bySubjectClass.entrySet().stream()
                        .filter(x -> x.getKey().startsWith(subjectId + ":"))
                        .map(x -> {
                            UUID classId = UUID.fromString(x.getKey().substring(x.getKey().indexOf(':') + 1));
                            return new DeptClass(classId, classNames.get(classId),
                                    teachers.getOrDefault(subjectId + ":" + classId, List.of()),
                                    x.getValue().size(), round1(mean(x.getValue())), round1(rate(x.getValue())));
                        })
                        .sorted(Comparator.comparing((DeptClass c) -> classLevels.getOrDefault(c.classId(), 0))
                                .thenComparing(DeptClass::className, String.CASE_INSENSITIVE_ORDER))
                        .toList();
                return new DeptSubject(subjectId, subjectNames.get(subjectId), e.getValue().size(),
                        round1(mean(e.getValue())), round1(rate(e.getValue())), classes);
            }).sorted(Comparator.comparing(DeptSubject::name, String.CASE_INSENSITIVE_ORDER)).toList();
            return new DeptTerm(id, name, yearName, start, pupilAvgs.size(),
                    round1(mean(pupilAvgs)), round1(rate(pupilAvgs)), subjects);
        }
    }

    private static double rate(Collection<Double> xs) {
        if (xs.isEmpty()) return 0;
        return xs.stream().filter(x -> x >= PASS_MARK).count() * 100.0 / xs.size();
    }

    public record DepartmentResult(UUID departmentId, String name, List<DeptTerm> terms) {}
    public record DeptTerm(UUID termId, String termName, String yearName, LocalDate startDate,
                           int pupils, double average, double passRate, List<DeptSubject> subjects) {}
    public record DeptSubject(UUID subjectId, String name, int pupils, double average, double passRate,
                              List<DeptClass> classes) {}
    public record DeptClass(UUID classId, String className, List<String> teachers,
                            int pupils, double average, double passRate) {}

    @PreAuthorize("@perm.has('exams:view') or @perm.has('exams:manage')")
    @GetMapping("/trends")
    public List<TermTrend> trends(@RequestParam(required = false) UUID classId,
                                  @RequestParam(required = false) String section,
                                  Authentication auth) {
        // section: PRIMARY or SECONDARY (junior + senior) to compare like with like in a mixed school.
        String sec = section == null || section.isBlank() ? null : section.trim().toUpperCase();
        if (sec != null && !sec.equals("PRIMARY") && !sec.equals("SECONDARY"))
            throw new IllegalArgumentException("section must be PRIMARY or SECONDARY");
        Set<UUID> scope = scopeService.restrictedClassIds(auth);
        if (classId != null) scopeService.assertInScope(scope, classId);

        // term -> accumulated rows
        Map<UUID, TermAcc> terms = new HashMap<>();
        for (Object[] r : markRepo.findTrendRows(TERM_TYPES)) {
            UUID cId = (UUID) r[4];
            if (classId != null && !classId.equals(cId)) continue;
            if (scope != null && (cId == null || !scope.contains(cId))) continue;
            if (sec != null) {
                String cs = (String) r[13];
                boolean primary = cs == null || cs.equals("PRIMARY");
                if (sec.equals("PRIMARY") != primary) continue;
            }
            int outOf = r[12] == null ? 100 : ((Number) r[12]).intValue();
            if (outOf <= 0) outOf = 100;
            double pct = ((Number) r[11]).doubleValue() / outOf * 100.0;

            TermAcc t = terms.computeIfAbsent((UUID) r[0],
                    id -> new TermAcc(id, (String) r[1], (LocalDate) r[2], (String) r[3]));
            UUID pupilId = (UUID) r[10];
            UUID subjectId = (UUID) r[8];
            t.subjectNames.putIfAbsent(subjectId, (String) r[9]);
            if (cId != null) {
                t.pupilClass.put(pupilId, cId);
                String stream = (String) r[6];
                t.classNames.putIfAbsent(cId, r[5] + (stream != null && !stream.isBlank() ? " " + stream : ""));
                t.classLevels.putIfAbsent(cId, r[7] == null ? 0 : ((Number) r[7]).intValue());
            }
            t.scores.computeIfAbsent(pupilId, k -> new HashMap<>())
                    .computeIfAbsent(subjectId, k -> new ArrayList<>()).add(pct);
        }

        return terms.values().stream()
                .sorted(Comparator.comparing((TermAcc t) -> t.start))
                .map(TermAcc::summarise)
                .toList();
    }

    private static double mean(Collection<Double> xs) {
        return xs.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private static double round1(double x) { return Math.round(x * 10) / 10.0; }

    private static final class TermAcc {
        final UUID id; final String name; final LocalDate start; final String yearName;
        final Map<UUID, Map<UUID, List<Double>>> scores = new HashMap<>(); // pupil -> subject -> pcts
        final Map<UUID, String> subjectNames = new HashMap<>();
        final Map<UUID, UUID> pupilClass = new HashMap<>();
        final Map<UUID, String> classNames = new HashMap<>();
        final Map<UUID, Integer> classLevels = new HashMap<>();

        TermAcc(UUID id, String name, LocalDate start, String yearName) {
            this.id = id; this.name = name; this.start = start; this.yearName = yearName;
        }

        TermTrend summarise() {
            Map<UUID, Double> pupilAvg = new HashMap<>();
            Map<UUID, List<Double>> subjectScores = new HashMap<>();
            scores.forEach((pupil, bySubject) -> {
                List<Double> subjectAvgs = new ArrayList<>();
                bySubject.forEach((subject, pcts) -> {
                    double a = mean(pcts);
                    subjectAvgs.add(a);
                    subjectScores.computeIfAbsent(subject, k -> new ArrayList<>()).add(a);
                });
                pupilAvg.put(pupil, mean(subjectAvgs));
            });

            List<SubjectTrend> subjects = subjectScores.entrySet().stream()
                    .map(e -> new SubjectTrend(e.getKey(), subjectNames.get(e.getKey()), e.getValue().size(),
                            round1(mean(e.getValue())), round1(passRate(e.getValue()))))
                    .sorted(Comparator.comparing(SubjectTrend::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();

            Map<UUID, List<Double>> byClass = new HashMap<>();
            pupilAvg.forEach((pupil, avg) -> {
                UUID c = pupilClass.get(pupil);
                if (c != null) byClass.computeIfAbsent(c, k -> new ArrayList<>()).add(avg);
            });
            List<ClassTrend> classes = byClass.entrySet().stream()
                    .map(e -> new ClassTrend(e.getKey(), classNames.get(e.getKey()), e.getValue().size(),
                            round1(mean(e.getValue())), round1(passRate(e.getValue()))))
                    .sorted(Comparator.comparing((ClassTrend c) -> classLevels.getOrDefault(c.classId(), 0))
                            .thenComparing(ClassTrend::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();

            Collection<Double> avgs = pupilAvg.values();
            return new TermTrend(id, name, yearName, start, avgs.size(),
                    round1(mean(avgs)), round1(passRate(avgs)), subjects, classes);
        }

        private static double passRate(Collection<Double> xs) {
            if (xs.isEmpty()) return 0;
            return xs.stream().filter(x -> x >= PASS_MARK).count() * 100.0 / xs.size();
        }
    }

    public record TermTrend(UUID termId, String termName, String yearName, LocalDate startDate,
                            int pupils, double average, double passRate,
                            List<SubjectTrend> subjects, List<ClassTrend> classes) {}

    public record SubjectTrend(UUID subjectId, String name, int pupils, double average, double passRate) {}

    public record ClassTrend(UUID classId, String name, int pupils, double average, double passRate) {}
}
