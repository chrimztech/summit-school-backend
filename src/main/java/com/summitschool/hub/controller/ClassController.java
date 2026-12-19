package com.summitschool.hub.controller;

import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.entity.SchoolClass;
import com.summitschool.hub.entity.Staff;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.repository.DepartmentRepository;
import com.summitschool.hub.repository.TeacherSubjectRepository;
import com.summitschool.hub.repository.FeeItemRepository;
import com.summitschool.hub.repository.SchoolClassRepository;
import com.summitschool.hub.repository.StaffRepository;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
@RequestMapping("/classes")
@RequiredArgsConstructor
@Tag(name = "Classes")
@PreAuthorize("@perm.has('classes:view')")
public class ClassController {

    private final SchoolClassRepository classRepo;
    private final StaffRepository staffRepo;
    private final AppUserRepository userRepo;
    private final FeeItemRepository feeItemRepo;
    private final DepartmentRepository departmentRepo;
    private final TeacherSubjectRepository teacherSubjectRepo;

    @GetMapping
    public List<SchoolClass> list() {
        return classRepo.findAllByOrderByLevelOrderAsc();
    }

    @GetMapping("/my")
    public List<SchoolClass> myClasses(@AuthenticationPrincipal UserDetails principal) {
        AppUser user = userRepo.findByEmail(principal.getUsername()).orElse(null);
        if (user == null) return List.of();
        // Classes this teacher teaches: their own class(es) as class teacher, plus secondary
        // classes they're assigned to teach a subject in.
        java.util.Map<UUID, SchoolClass> mine = new java.util.LinkedHashMap<>();
        for (SchoolClass c : classRepo.findByClassTeacherUserId(user.getId())) mine.put(c.getId(), c);
        for (var ts : teacherSubjectRepo.findByTeacherUserId(user.getId()))
            mine.putIfAbsent(ts.getSchoolClass().getId(), ts.getSchoolClass());
        return mine.values().stream()
                .sorted(java.util.Comparator.comparingInt(SchoolClass::getLevelOrder).thenComparing(SchoolClass::getName))
                .toList();
    }

    @GetMapping("/{id}")
    public SchoolClass getById(@PathVariable UUID id) {
        return classRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Class not found"));
    }

    @PreAuthorize("@perm.has('classes:manage')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SchoolClass create(@Valid @RequestBody ClassRequest req) {
        SchoolClass sc = SchoolClass.builder()
                .name(req.getName())
                .stream(req.getStream())
                .levelOrder(req.getLevelOrder() != null ? req.getLevelOrder() : 1)
                .capacity(req.getCapacity())
                .section(normaliseSection(req.getSection(), "PRIMARY"))
                .build();
        applyDepartment(sc, req);
        if (req.getClassTeacherId() != null) {
            staffRepo.findById(req.getClassTeacherId()).ifPresent(sc::setClassTeacher);
        }
        return classRepo.save(sc);
    }

    // Not @Valid: the roster page's quick "Assign teacher" dropdown sends only
    // classTeacherId, not the full class record, so every other field here is a
    // partial-merge — applied only when present, never forced back to a default.
    @PreAuthorize("@perm.has('classes:manage')")
    @PutMapping("/{id}")
    public SchoolClass update(@PathVariable UUID id, @RequestBody ClassRequest req) {
        SchoolClass sc = classRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Class not found"));
        if (req.getName() != null) sc.setName(req.getName());
        if (req.getStream() != null) sc.setStream(req.getStream());
        if (req.getLevelOrder() != null) sc.setLevelOrder(req.getLevelOrder());
        if (req.getCapacity() != null) sc.setCapacity(req.getCapacity());
        if (req.getSection() != null) {
            String section = normaliseSection(req.getSection(), sc.getSection());
            // Turning a class back into a primary class hands every subject back to its class
            // teacher, so its subject-teaching assignments and pathway no longer apply.
            if ("PRIMARY".equals(section) && sc.isSecondary())
                teacherSubjectRepo.deleteAll(teacherSubjectRepo.findBySchoolClassIdIn(List.of(sc.getId())));
            sc.setSection(section);
        }
        applyDepartment(sc, req);
        // Both callers (the full class-edit form and the roster's quick reassign dropdown)
        // always send this key explicitly — a real id to set it, or null to clear it — so
        // unlike the fields above, there's no "omitted" case to preserve here.
        sc.setClassTeacher(req.getClassTeacherId() != null
                ? staffRepo.findById(req.getClassTeacherId()).orElse(null)
                : null);
        return classRepo.save(sc);
    }

    @PreAuthorize("@perm.has('classes:manage')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        // fee_items.class_id is ON DELETE SET NULL, and a null schoolClass on a recurring fee
        // item means "applies to every class" (see FeeItemRepository.findRecurringForClass) —
        // so without this, deleting a class would silently turn its fee item(s) universal
        // instead of just orphaning them. Deactivating first preserves the historical row
        // (still referenced by past invoices) without letting it leak onto other classes.
        for (var item : feeItemRepo.findBySchoolClassId(id)) {
            item.setRecurring(false);
            feeItemRepo.save(item);
        }
        classRepo.deleteById(id);
    }

    private static String normaliseSection(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.trim().toUpperCase();
        if (!SchoolClass.SECTIONS.contains(s))
            throw new IllegalArgumentException("Section must be Primary, Junior secondary or Senior secondary.");
        return s;
    }

    // The pathway department only makes sense for a secondary class. "departmentId" absent =
    // leave as is; blank/"none" = clear.
    private void applyDepartment(SchoolClass sc, ClassRequest req) {
        if (!sc.isSecondary()) { sc.setDepartment(null); return; }
        if (req.getDepartmentId() == null) return;
        String d = req.getDepartmentId().trim();
        if (d.isEmpty() || d.equalsIgnoreCase("none")) { sc.setDepartment(null); return; }
        sc.setDepartment(departmentRepo.findById(UUID.fromString(d))
                .orElseThrow(() -> new EntityNotFoundException("Department not found")));
    }

    @Data
    public static class ClassRequest {
        @NotBlank
        private String name;
        private String stream;
        // Boxed (not a primitive with a default) so a partial update payload that omits
        // this field is distinguishable from one that explicitly sets it — see update().
        private Integer levelOrder;
        private Integer capacity;
        private UUID classTeacherId;
        private String section;
        private String departmentId;
    }
}
