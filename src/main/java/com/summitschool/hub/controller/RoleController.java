package com.summitschool.hub.controller;

import com.summitschool.hub.entity.Permission;
import com.summitschool.hub.entity.Role;
import com.summitschool.hub.repository.AppUserRepository;
import com.summitschool.hub.repository.PermissionRepository;
import com.summitschool.hub.repository.RoleRepository;
import com.summitschool.hub.service.AuditService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/admin/roles")
@RequiredArgsConstructor
@Tag(name = "Roles & Permissions")
@PreAuthorize("@perm.has('roles:manage')")
public class RoleController {

    private final RoleRepository roleRepo;
    private final PermissionRepository permRepo;
    private final AuditService audit;
    private final AppUserRepository userRepo;

    // Role names are stored on users as plain strings and matched exactly, so normalise once
    // here ("  gate keeper " -> "GATE_KEEPER") and reject anything that isn't a clean identifier.
    private static String normaliseRoleName(String raw) {
        String name = raw == null ? "" : raw.trim().toUpperCase().replaceAll("\s+", "_");
        if (!name.matches("[A-Z][A-Z0-9_]{1,49}")) {
            throw new IllegalArgumentException("Role names may only use letters, numbers and underscores (2-50 characters).");
        }
        return name;
    }

    // Read-only role list is also needed by user managers (users:manage without roles:manage,
    // e.g. HEAD_TEACHER): the Users page's role picker loads it to offer custom roles.
    @GetMapping
    @PreAuthorize("@perm.has('roles:manage') or @perm.has('users:manage')")
    public List<Role> listRoles() { return roleRepo.findAll(); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Role createRole(@RequestBody RoleRequest req) {
        String name = normaliseRoleName(req.getName());
        if (roleRepo.existsByName(name)) {
            throw new IllegalArgumentException("Role already exists: " + name);
        }
        Role role = Role.builder()
                .name(name)
                .description(req.getDescription())
                .isSystem(false)
                .build();
        Role saved = roleRepo.save(role);
        audit.log("CREATE_ROLE", "Role", saved.getId().toString(), saved.getName());
        return saved;
    }

    @PutMapping("/{id}")
    public Role updateRole(@PathVariable UUID id, @RequestBody RoleRequest req) {
        Role role = roleRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Role not found"));
        if (role.isSystem()) throw new IllegalArgumentException("Cannot edit system roles");
        role.setDescription(req.getDescription());
        return roleRepo.save(role);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRole(@PathVariable UUID id) {
        Role role = roleRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Role not found"));
        if (role.isSystem()) throw new IllegalArgumentException("Cannot delete system roles");
        long holders = userRepo.countUsersWithRole(role.getName());
        if (holders > 0) {
            throw new IllegalArgumentException("Role " + role.getName() + " is still assigned to " + holders
                    + " user(s) — reassign them first.");
        }
        roleRepo.deleteById(id);
        audit.log("DELETE_ROLE", "Role", id.toString(), role.getName());
    }

    @GetMapping("/permissions")
    public List<Permission> listPermissions() { return permRepo.findAll(); }

    @PostMapping("/permissions")
    @ResponseStatus(HttpStatus.CREATED)
    public Permission createPermission(@RequestBody PermReq req) {
        if (req.getName() == null || !req.getName().trim().matches("[a-z_]+:[a-z_]+")) {
            throw new IllegalArgumentException("Permission names look like module:action, e.g. fees:view");
        }
        req.setName(req.getName().trim());
        if (permRepo.findAll().stream().anyMatch(p -> p.getName().equals(req.getName()))) {
            throw new IllegalArgumentException("Permission already exists: " + req.getName());
        }
        return permRepo.save(Permission.builder()
                .name(req.getName())
                .description(req.getDescription())
                .module(req.getModule() != null ? req.getModule() : "GENERAL")
                .build());
    }

    @DeleteMapping("/permissions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deletePermission(@PathVariable UUID id) {
        Permission p = permRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Permission not found"));
        // Detach from every role first, otherwise the role_permissions FK blocks the delete.
        for (Role r : roleRepo.findAll()) {
            if (r.getPermissions().removeIf(x -> x.getId().equals(id))) roleRepo.save(r);
        }
        permRepo.delete(p);
        audit.log("DELETE_PERMISSION", "Permission", id.toString(), p.getName());
    }

    @PutMapping("/{id}/permissions")
    public Role setRolePermissions(@PathVariable UUID id, @RequestBody List<UUID> permissionIds) {
        Role role = roleRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Role not found"));
        // SUPER_ADMIN always has every permission (hard bypass in PermissionService); editing its
        // list would only make the Roles screen lie about what it can do.
        if ("SUPER_ADMIN".equals(role.getName())) {
            throw new IllegalArgumentException("SUPER_ADMIN always has every permission and can't be edited.");
        }
        List<Permission> perms = permRepo.findAllById(permissionIds);
        role.setPermissions(new java.util.ArrayList<>(perms));
        Role saved = roleRepo.save(role);
        audit.log("SET_ROLE_PERMISSIONS", "Role", id.toString(), role.getName() + ": " + perms.size() + " permissions");
        return saved;
    }

    @Data public static class RoleRequest {
        private String name;
        private String description;
    }

    @Data public static class PermReq {
        private String name;
        private String description;
        private String module;
    }
}
