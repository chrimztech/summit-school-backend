package com.summitschool.hub.controller;

import com.summitschool.hub.entity.Subject;
import com.summitschool.hub.repository.SubjectRepository;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/subjects") @RequiredArgsConstructor @Tag(name = "Subjects")
public class SubjectController {
    private final SubjectRepository repo;
    private final com.summitschool.hub.repository.DepartmentRepository departmentRepo;
    // subjects:view mirrors classes:view — real, grantable/revocable permission (rather than
    // an unconditional bypass) granted broadly by default since subjects are referenced as
    // dropdown data by exams, marks, homework and timetable pages across teaching/admin roles.
    @PreAuthorize("@perm.has('subjects:view') or @perm.has('subjects:manage')")
    @GetMapping public List<Subject> list() { return repo.findAll(); }
    @PreAuthorize("@perm.has('subjects:view') or @perm.has('subjects:manage')")
    @GetMapping("/{id}") public Subject get(@PathVariable UUID id) { return repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Not found")); }
    @PreAuthorize("@perm.has('subjects:manage')")
    @PostMapping @ResponseStatus(HttpStatus.CREATED) public Subject create(@RequestBody SubjectReq req) {
        Subject s = Subject.builder().name(req.getName()).code(req.getCode()).build();
        applyDepartment(s, req);
        return repo.save(s); }
    @PreAuthorize("@perm.has('subjects:manage')")
    @PutMapping("/{id}") public Subject update(@PathVariable UUID id, @RequestBody SubjectReq req) {
        Subject s = get(id); s.setName(req.getName()); s.setCode(req.getCode());
        applyDepartment(s, req);
        return repo.save(s); }
    @PreAuthorize("@perm.has('subjects:manage')")
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable UUID id) { repo.deleteById(id); }
    // departmentId absent = leave as is; blank/"none" = no department.
    private void applyDepartment(Subject s, SubjectReq req) {
        if (req.getDepartmentId() == null) return;
        String d = req.getDepartmentId().trim();
        if (d.isEmpty() || d.equalsIgnoreCase("none")) { s.setDepartment(null); return; }
        s.setDepartment(departmentRepo.findById(UUID.fromString(d))
                .orElseThrow(() -> new EntityNotFoundException("Department not found")));
    }
    @Data public static class SubjectReq { private String name; private String code; private String departmentId; }
}
