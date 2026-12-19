package com.summitschool.hub.controller;

import com.summitschool.hub.entity.*;
import com.summitschool.hub.repository.*;
import com.summitschool.hub.service.AuditService;
import com.summitschool.hub.service.ClassScopeService;
import com.summitschool.hub.service.PermissionService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Secondary-school departments and the "who teaches what" grid.
 *
 * Departments group subjects, teachers and (optionally) pathway classes, and each can have a
 * Head of Department. Teaching assignments link a teacher to a subject in a SECONDARY class;
 * primary classes don't use them because the class teacher teaches every subject.
 *
 * Managing: departments:manage, or the Head of Department for assignments of their own
 * department's subjects.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Departments")
public class DepartmentController {

    private final DepartmentRepository departmentRepo;
    private final StaffDepartmentRepository memberRepo;
    private final TeacherSubjectRepository assignmentRepo;
    private final SubjectRepository subjectRepo;
    private final SchoolClassRepository classRepo;
    private final StaffRepository staffRepo;
    private final AppUserRepository userRepo;
    private final ClassScopeService scopeService;
    private final PermissionService perm;
    private final AuditService audit;

    // ── Departments ──────────────────────────────────────────────────────────

    @PreAuthorize("@perm.has('departments:view') or @perm.has('departments:manage')")
    @GetMapping("/departments")
    public List<DepartmentSummary> list() {
        List<Subject> subjects = subjectRepo.findAll();
        List<SchoolClass> classes = classRepo.findAll();
        return departmentRepo.findAllByOrderByNameAsc().stream().map(d -> new DepartmentSummary(
                d,
                subjects.stream().filter(s -> s.getDepartment() != null && s.getDepartment().getId().equals(d.getId())).count(),
                memberRepo.findByDepartmentId(d.getId()).size(),
                classes.stream().filter(c -> c.getDepartment() != null && c.getDepartment().getId().equals(d.getId())).count()
        )).toList();
    }

    /** Teachers to pick from (names only), for HODs who can't see the full staff list. */
    @PreAuthorize("@perm.has('departments:view') or @perm.has('departments:manage')")
    @GetMapping("/departments/teachers")
    public List<Member> teachers() {
        return staffRepo.findByIsTeacherTrue().stream()
                .filter(s -> s.getStatus() == null || s.getStatus().name().equals("ACTIVE"))
                .map(s -> new Member(s.getId(), s.getFullName(), s.getStaffNo(), false))
                .sorted(Comparator.comparing(Member::fullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Departments the caller heads (used to show HOD tools). */
    @GetMapping("/departments/mine")
    public List<Department> mine(Authentication auth) {
        Set<UUID> ids = scopeService.headedDepartmentIds(auth);
        return departmentRepo.findAllById(ids);
    }

    @PreAuthorize("@perm.has('departments:view') or @perm.has('departments:manage')")
    @GetMapping("/departments/{id}")
    public DepartmentDetail get(@PathVariable UUID id) {
        Department d = find(id);
        List<Subject> subjects = subjectRepo.findAll().stream()
                .filter(s -> s.getDepartment() != null && s.getDepartment().getId().equals(id))
                .sorted(Comparator.comparing(Subject::getName, String.CASE_INSENSITIVE_ORDER)).toList();
        Map<UUID, Staff> staff = new HashMap<>();
        staffRepo.findAll().forEach(s -> staff.put(s.getId(), s));
        List<Member> members = memberRepo.findByDepartmentId(id).stream()
                .filter(m -> staff.containsKey(m.getStaffId()))
                .map(m -> new Member(m.getStaffId(), staff.get(m.getStaffId()).getFullName(),
                        staff.get(m.getStaffId()).getStaffNo(), m.isPrimary()))
                .sorted(Comparator.comparing(Member::fullName, String.CASE_INSENSITIVE_ORDER)).toList();
        List<SchoolClass> pathway = classRepo.findAllByOrderByLevelOrderAsc().stream()
                .filter(c -> c.getDepartment() != null && c.getDepartment().getId().equals(id)).toList();
        Set<UUID> subjectIds = new HashSet<>();
        subjects.forEach(s -> subjectIds.add(s.getId()));
        List<Assignment> assignments = assignmentRepo.findAllFetched().stream()
                .filter(a -> subjectIds.contains(a.getSubject().getId()))
                .map(Assignment::of).toList();
        return new DepartmentDetail(d, subjects, members, pathway, assignments);
    }

    @PreAuthorize("@perm.has('departments:manage')")
    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Department create(@RequestBody DepartmentRequest req) {
        String name = requireName(req);
        if (departmentRepo.existsByNameIgnoreCase(name))
            throw new IllegalArgumentException("A department called \"" + name + "\" already exists.");
        Department d = Department.builder().name(name).build();
        apply(d, req);
        d = departmentRepo.save(d);
        audit.log("CREATE", "Department", d.getId().toString(), name);
        return d;
    }

    @PreAuthorize("@perm.has('departments:manage')")
    @PutMapping("/departments/{id}")
    @Transactional
    public Department update(@PathVariable UUID id, @RequestBody DepartmentRequest req) {
        Department d = find(id);
        String name = requireName(req);
        if (!name.equalsIgnoreCase(d.getName()) && departmentRepo.existsByNameIgnoreCase(name))
            throw new IllegalArgumentException("A department called \"" + name + "\" already exists.");
        d.setName(name);
        apply(d, req);
        audit.log("UPDATE", "Department", id.toString(), name);
        return departmentRepo.save(d);
    }

    /** Deleting a department keeps its subjects, classes and teachers; they just lose the link. */
    @PreAuthorize("@perm.has('departments:manage')")
    @DeleteMapping("/departments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable UUID id) {
        Department d = find(id);
        for (Subject s : subjectRepo.findAll())
            if (s.getDepartment() != null && s.getDepartment().getId().equals(id)) { s.setDepartment(null); subjectRepo.save(s); }
        for (SchoolClass c : classRepo.findAll())
            if (c.getDepartment() != null && c.getDepartment().getId().equals(id)) { c.setDepartment(null); classRepo.save(c); }
        memberRepo.deleteByDepartmentId(id);
        departmentRepo.delete(d);
        audit.log("DELETE", "Department", id.toString(), d.getName());
    }

    /** Sets exactly which subjects belong to this department (moving them from any other). */
    @PreAuthorize("@perm.has('departments:manage')")
    @PutMapping("/departments/{id}/subjects")
    @Transactional
    public DepartmentDetail setSubjects(@PathVariable UUID id, @RequestBody IdsRequest req) {
        Department d = find(id);
        Set<UUID> wanted = new HashSet<>(req.ids == null ? List.of() : req.ids);
        for (Subject s : subjectRepo.findAll()) {
            boolean inDept = s.getDepartment() != null && s.getDepartment().getId().equals(id);
            if (wanted.contains(s.getId()) && !inDept) { s.setDepartment(d); subjectRepo.save(s); }
            else if (!wanted.contains(s.getId()) && inDept) { s.setDepartment(null); subjectRepo.save(s); }
        }
        audit.log("UPDATE", "Department", id.toString(), "subjects: " + wanted.size());
        return get(id);
    }

    /** Sets the department's teachers. A teacher has at most one main department. */
    @PreAuthorize("@perm.has('departments:manage')")
    @PutMapping("/departments/{id}/members")
    @Transactional
    public DepartmentDetail setMembers(@PathVariable UUID id, @RequestBody MembersRequest req) {
        find(id);
        List<MemberInput> wanted = req.members == null ? List.of() : req.members;
        for (MemberInput m : wanted)
            if (m.staffId == null || !staffRepo.existsById(m.staffId))
                throw new IllegalArgumentException("Unknown staff member.");
        memberRepo.deleteByDepartmentId(id);
        memberRepo.flush();
        for (MemberInput m : wanted) {
            if (m.primary) {
                // Main department moves here: clear the flag on their other memberships.
                for (StaffDepartment other : memberRepo.findByStaffId(m.staffId))
                    if (other.isPrimary()) { other.setPrimary(false); memberRepo.save(other); }
            }
            memberRepo.save(StaffDepartment.builder().staffId(m.staffId).departmentId(id).primary(m.primary).build());
        }
        audit.log("UPDATE", "Department", id.toString(), "teachers: " + wanted.size());
        return get(id);
    }

    // ── Teaching assignments ────────────────────────────────────────────────

    /** Optional filters; teachers and HODs read these to see who teaches what. */
    @PreAuthorize("@perm.has('departments:view') or @perm.has('departments:manage') or @perm.has('classes:view')")
    @GetMapping("/teaching-assignments")
    public List<Assignment> assignments(@RequestParam(required = false) UUID classId,
                                        @RequestParam(required = false) UUID teacherId,
                                        @RequestParam(required = false) UUID subjectId) {
        return assignmentRepo.findAllFetched().stream()
                .filter(a -> classId == null || a.getSchoolClass().getId().equals(classId))
                .filter(a -> teacherId == null || a.getTeacher().getId().equals(teacherId))
                .filter(a -> subjectId == null || a.getSubject().getId().equals(subjectId))
                .map(Assignment::of).toList();
    }

    /** The caller's own assignments (used by the marks page to offer only their subjects). */
    @GetMapping("/teaching-assignments/my")
    public List<Assignment> myAssignments(Authentication auth) {
        UUID userId = auth == null ? null : userIdOf(auth);
        if (userId == null) return List.of();
        return assignmentRepo.findByTeacherUserId(userId).stream().map(Assignment::of).toList();
    }

    /** Assigns one teacher to one subject in one or more secondary classes. */
    @PostMapping("/teaching-assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public List<Assignment> assign(@RequestBody AssignRequest req, Authentication auth) {
        if (req.teacherId == null || req.subjectId == null || req.classIds == null || req.classIds.isEmpty())
            throw new IllegalArgumentException("Choose a teacher, a subject and at least one class.");
        Staff teacher = staffRepo.findById(req.teacherId).orElseThrow(() -> new EntityNotFoundException("Teacher not found"));
        Subject subject = subjectRepo.findById(req.subjectId).orElseThrow(() -> new EntityNotFoundException("Subject not found"));
        assertCanManageSubject(subject, auth);
        if (!teacher.isTeacher())
            throw new IllegalArgumentException(teacher.getFullName() + " isn't marked as a teacher on their staff record.");
        List<Assignment> created = new ArrayList<>();
        for (UUID classId : new LinkedHashSet<>(req.classIds)) {
            SchoolClass c = classRepo.findById(classId).orElseThrow(() -> new EntityNotFoundException("Class not found"));
            if (!c.isSecondary())
                throw new IllegalArgumentException(label(c) + " is a primary class. Its class teacher teaches every subject, so it doesn't use subject assignments.");
            if (assignmentRepo.existsByTeacherIdAndSubjectIdAndSchoolClassId(teacher.getId(), subject.getId(), c.getId()))
                continue;
            TeacherSubject ts = new TeacherSubject();
            ts.setTeacher(teacher);
            ts.setSubject(subject);
            ts.setSchoolClass(c);
            created.add(Assignment.of(assignmentRepo.save(ts)));
        }
        audit.log("CREATE", "TeachingAssignment", teacher.getId().toString(),
                teacher.getFullName() + " → " + subject.getName() + " in " + created.size() + " class(es)");
        return created;
    }

    @DeleteMapping("/teaching-assignments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void unassign(@PathVariable UUID id, Authentication auth) {
        TeacherSubject ts = assignmentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Assignment not found"));
        assertCanManageSubject(ts.getSubject(), auth);
        assignmentRepo.delete(ts);
        audit.log("DELETE", "TeachingAssignment", id.toString(),
                ts.getTeacher().getFullName() + " → " + ts.getSubject().getName() + " in " + label(ts.getSchoolClass()));
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private UUID userIdOf(Authentication auth) {
        return userRepo.findByEmail(auth.getName()).map(AppUser::getId).orElse(null);
    }

    private void assertCanManageSubject(Subject subject, Authentication auth) {
        if (perm.has("departments:manage")) return;
        if (subject.getDepartment() != null
                && scopeService.headedDepartmentIds(auth).contains(subject.getDepartment().getId())) return;
        throw new AccessDeniedException(
                "Only an administrator, or the Head of Department for " + subject.getName() + ", can change who teaches it.");
    }

    private Department find(UUID id) {
        return departmentRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Department not found"));
    }

    private static String requireName(DepartmentRequest req) {
        if (!StringUtils.hasText(req.name)) throw new IllegalArgumentException("Give the department a name.");
        return req.name.trim();
    }

    private void apply(Department d, DepartmentRequest req) {
        d.setCode(StringUtils.hasText(req.code) ? req.code.trim().toUpperCase() : null);
        d.setDescription(StringUtils.hasText(req.description) ? req.description.trim() : null);
        d.setHead(req.headStaffId == null ? null
                : staffRepo.findById(req.headStaffId).orElseThrow(() -> new EntityNotFoundException("Staff member not found")));
    }

    static String label(SchoolClass c) {
        return c.getName() + (StringUtils.hasText(c.getStream()) ? " " + c.getStream() : "");
    }

    // ── DTOs ─────────────────────────────────────────────────────────────────

    public record DepartmentSummary(Department department, long subjects, long teachers, long classes) {}

    public record Member(UUID staffId, String fullName, String staffNo, boolean primary) {}

    public record DepartmentDetail(Department department, List<Subject> subjects, List<Member> members,
                                   List<SchoolClass> classes, List<Assignment> assignments) {}

    public record Assignment(UUID id, UUID teacherId, String teacherName, UUID subjectId, String subjectName,
                             UUID classId, String className, String section) {
        static Assignment of(TeacherSubject ts) {
            return new Assignment(ts.getId(), ts.getTeacher().getId(), ts.getTeacher().getFullName(),
                    ts.getSubject().getId(), ts.getSubject().getName(),
                    ts.getSchoolClass().getId(), label(ts.getSchoolClass()), ts.getSchoolClass().getSection());
        }
    }

    @Data public static class DepartmentRequest { private String name; private String code; private String description; private UUID headStaffId; }
    @Data public static class IdsRequest { private List<UUID> ids; }
    @Data public static class MembersRequest { private List<MemberInput> members; }
    @Data public static class MemberInput { private UUID staffId; private boolean primary; }
    @Data public static class AssignRequest { private UUID teacherId; private UUID subjectId; private List<UUID> classIds; }
}
