package com.summitschool.hub.service;

import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.entity.Department;
import com.summitschool.hub.entity.SchoolClass;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.repository.DepartmentRepository;
import com.summitschool.hub.repository.SchoolClassRepository;
import com.summitschool.hub.repository.TeacherSubjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// A teacher (TEACHER/CLASS_TEACHER, and not also holding an admin-tier role) is restricted to
// the classes they teach across every class-scoped resource: homework, pupil records,
// attendance registers, timetable and marks. "Classes they teach" means:
//   * classes they are the class teacher of. In a PRIMARY class the class teacher teaches
//     every subject, so this is all a primary teacher ever needs;
//   * SECONDARY classes they hold a subject-teaching assignment in (teacher_subjects).
// A few things stay with the class teacher alone (formClassIds), such as the class-teacher
// remark on report cards. Admin-tier roles and any other role (accountant, librarian, etc.)
// are unrestricted here; their own module permission is what gates them via @PreAuthorize.
@Component
@RequiredArgsConstructor
public class ClassScopeService {

    private static final Set<String> ADMIN_TIER = Set.of(
            "ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_HEAD_TEACHER", "ROLE_DEPUTY_HEAD");
    private static final Set<String> TEACHER_TIER = Set.of("ROLE_TEACHER", "ROLE_CLASS_TEACHER");

    private final AppUserRepository userRepo;
    private final SchoolClassRepository classRepo;
    private final TeacherSubjectRepository teacherSubjectRepo;
    private final DepartmentRepository departmentRepo;

    private boolean unrestricted(Authentication auth) {
        Set<String> authorities = auth.getAuthorities().stream()
                .map(a -> a.getAuthority()).collect(Collectors.toSet());
        if (authorities.stream().anyMatch(ADMIN_TIER::contains)) return true;
        return authorities.stream().noneMatch(TEACHER_TIER::contains);
    }

    private AppUser user(Authentication auth) {
        return userRepo.findByEmail(auth.getName()).orElse(null);
    }

    /**
     * Null means "unrestricted" (admin-tier, or a role this scoping doesn't apply to).
     * A non-null (possibly empty) set means the caller must filter results to these class IDs.
     */
    public Set<UUID> restrictedClassIds(Authentication auth) {
        if (auth == null) return Set.of();
        if (unrestricted(auth)) return null;
        AppUser user = user(auth);
        if (user == null) return Set.of();
        Set<UUID> ids = classRepo.findByClassTeacherUserId(user.getId()).stream()
                .map(SchoolClass::getId)
                .collect(Collectors.toCollection(HashSet::new));
        ids.addAll(teacherSubjectRepo.findClassIdsByTeacherUserId(user.getId()));
        return ids;
    }

    /** Like restrictedClassIds, but only the classes the caller is class teacher of. */
    public Set<UUID> formClassIds(Authentication auth) {
        if (auth == null) return Set.of();
        if (unrestricted(auth)) return null;
        AppUser user = user(auth);
        if (user == null) return Set.of();
        return classRepo.findByClassTeacherUserId(user.getId()).stream()
                .map(SchoolClass::getId).collect(Collectors.toSet());
    }

    /** Departments the caller is Head of Department of (empty for everyone else). */
    public Set<UUID> headedDepartmentIds(Authentication auth) {
        if (auth == null) return Set.of();
        AppUser user = user(auth);
        if (user == null) return Set.of();
        return departmentRepo.findByHeadUserId(user.getId()).stream()
                .map(Department::getId).collect(Collectors.toSet());
    }

    public boolean isRestricted(Authentication auth) {
        return restrictedClassIds(auth) != null;
    }

    /**
     * May the caller enter a mark in this subject for a pupil in this class?
     * Primary class: its class teacher (they teach every subject). Secondary class: a teacher
     * assigned to teach that subject in that class. Admin-tier: always.
     */
    public void assertCanEnterMark(Authentication auth, SchoolClass cls, UUID subjectId) {
        if (auth != null && unrestricted(auth)) return;
        AppUser user = auth == null ? null : user(auth);
        boolean ok = false;
        if (user != null && cls != null) {
            if (cls.isSecondary()) {
                ok = teacherSubjectRepo.existsByTeacherUserIdAndSubjectIdAndSchoolClassId(
                        user.getId(), subjectId, cls.getId());
            } else {
                ok = cls.getClassTeacher() != null && user.getId().equals(cls.getClassTeacher().getUserId());
            }
        }
        if (!ok) {
            throw new org.springframework.security.access.AccessDeniedException(cls != null && cls.isSecondary()
                    ? "You can only enter marks for subjects you're assigned to teach in this class."
                    : "You're only permitted to act on classes you teach.");
        }
    }

    /** Throws if the caller is restricted and classId isn't (or is null and so can't be) in their scope. */
    public void assertInScope(Set<UUID> scope, UUID classId) {
        if (scope == null) return; // unrestricted
        if (classId == null || !scope.contains(classId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "You're only permitted to act on classes you teach.");
        }
    }
}
