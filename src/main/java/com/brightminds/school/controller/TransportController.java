package com.brightminds.school.controller;

import com.brightminds.school.entity.AcademicYear;
import com.brightminds.school.entity.TransportAssignment;
import com.brightminds.school.entity.TransportPickupPoint;
import com.brightminds.school.entity.TransportRoute;
import com.brightminds.school.entity.Vehicle;
import com.brightminds.school.repository.*;
import com.brightminds.school.service.ClassScopeService;
import com.brightminds.school.service.FeeAutoBillingService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController @RequestMapping("/transport") @RequiredArgsConstructor @Tag(name = "Transport")
public class TransportController {
    private final TransportRouteRepository routeRepo;
    private final TransportAssignmentRepository assignRepo;
    private final TransportPickupPointRepository pointRepo;
    private final VehicleRepository vehicleRepo;
    private final PupilRepository pupilRepo;
    private final AcademicYearRepository yearRepo;
    private final ClassScopeService scopeService;
    private final FeeAutoBillingService billingService;

    @PreAuthorize("@perm.has('transport:view')")
    @GetMapping("/vehicles") public List<Vehicle> vehicles() { return vehicleRepo.findAll(); }
    @PreAuthorize("@perm.has('transport:manage')")
    @PostMapping("/vehicles") @ResponseStatus(HttpStatus.CREATED) public Vehicle createVehicle(@RequestBody VehicleReq req) {
        return vehicleRepo.save(Vehicle.builder().regNo(req.getRegNo()).model(req.getModel()).capacity(req.getCapacity())
                .driverName(req.getDriverName()).driverPhone(req.getDriverPhone()).notes(req.getNotes()).build()); }
    @PreAuthorize("@perm.has('transport:manage')")
    @DeleteMapping("/vehicles/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteVehicle(@PathVariable UUID id) { vehicleRepo.deleteById(id); }
    @PreAuthorize("@perm.has('transport:manage')")
    @PutMapping("/vehicles/{id}") public Vehicle updateVehicle(@PathVariable UUID id, @RequestBody VehicleReq req) {
        Vehicle v = vehicleRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Vehicle not found"));
        v.setRegNo(req.getRegNo()); v.setModel(req.getModel()); v.setCapacity(req.getCapacity());
        v.setDriverName(req.getDriverName()); v.setDriverPhone(req.getDriverPhone()); v.setNotes(req.getNotes());
        return vehicleRepo.save(v);
    }

    @PreAuthorize("@perm.has('transport:view')")
    @GetMapping("/routes") public List<TransportRoute> routes() { return routeRepo.findAll(); }
    @PreAuthorize("@perm.has('transport:manage')")
    @PostMapping("/routes") @ResponseStatus(HttpStatus.CREATED) public TransportRoute createRoute(@RequestBody RouteReq req) {
        var route = TransportRoute.builder().name(req.getName()).pickupPoints(req.getPickupPoints()).fee(req.getFee()).build();
        if (req.getVehicleId() != null) vehicleRepo.findById(req.getVehicleId()).ifPresent(route::setVehicle);
        return routeRepo.save(route);
    }
    @PreAuthorize("@perm.has('transport:manage')")
    @DeleteMapping("/routes/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteRoute(@PathVariable UUID id) { routeRepo.deleteById(id); }
    @PreAuthorize("@perm.has('transport:manage')")
    @PutMapping("/routes/{id}") public TransportRoute updateRoute(@PathVariable UUID id, @RequestBody RouteReq req) {
        TransportRoute route = routeRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Route not found"));
        route.setName(req.getName()); route.setPickupPoints(req.getPickupPoints()); route.setFee(req.getFee());
        route.setVehicle(req.getVehicleId() != null ? vehicleRepo.findById(req.getVehicleId()).orElse(null) : null);
        return routeRepo.save(route);
    }

    @PreAuthorize("@perm.has('transport:view')")
    @GetMapping("/routes/{routeId}/points") public List<TransportPickupPoint> points(@PathVariable UUID routeId) { return pointRepo.findByRouteId(routeId); }
    @PreAuthorize("@perm.has('transport:manage')")
    @PostMapping("/routes/{routeId}/points") @ResponseStatus(HttpStatus.CREATED) public TransportPickupPoint addPoint(@PathVariable UUID routeId, @RequestBody PointReq req) {
        var route = routeRepo.findById(routeId).orElseThrow(() -> new EntityNotFoundException("Route not found"));
        return pointRepo.save(TransportPickupPoint.builder().route(route).name(req.getName()).fee(req.getFee() != null ? req.getFee() : BigDecimal.ZERO).build());
    }
    @PreAuthorize("@perm.has('transport:manage')")
    @DeleteMapping("/points/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deletePoint(@PathVariable UUID id) { pointRepo.deleteById(id); }

    @PreAuthorize("@perm.has('transport:view')")
    @GetMapping("/assignments") public List<TransportAssignment> assignments(
            @RequestParam(required = false) UUID routeId,
            @RequestParam(required = false) UUID academicYearId,
            Authentication auth) {
        List<TransportAssignment> result;
        if (academicYearId != null) {
            result = assignmentsForYear(academicYearId);
            if (routeId != null) result = result.stream().filter(a -> routeId.equals(a.getRoute().getId())).toList();
        } else {
            result = routeId != null ? assignRepo.findByRouteIdAndEndedOnIsNull(routeId) : assignRepo.findByEndedOnIsNull();
        }
        Set<UUID> scope = scopeService.restrictedClassIds(auth);
        if (scope == null) return result;
        return result.stream().filter(a -> a.getPupil().getSchoolClass() != null && scope.contains(a.getPupil().getSchoolClass().getId())).toList();
    }

    // "View as of year X" — same pattern as PupilService.classByPupilForYear: resolve each
    // pupil's latest assignment tagged with that year (by startedOn), since a pupil can have
    // more than one row in the same year (e.g. a mid-year route change).
    private List<TransportAssignment> assignmentsForYear(UUID academicYearId) {
        Map<UUID, TransportAssignment> latestByPupil = new HashMap<>();
        for (TransportAssignment a : assignRepo.findByAcademicYearId(academicYearId)) {
            latestByPupil.merge(a.getPupil().getId(), a,
                    (x, y) -> y.getStartedOn().isAfter(x.getStartedOn()) ? y : x);
        }
        return List.copyOf(latestByPupil.values());
    }

    @PreAuthorize("@perm.has('transport:manage')")
    @PostMapping("/assignments") @ResponseStatus(HttpStatus.CREATED) public TransportAssignment assign(@RequestBody AssignReq req, Authentication auth) {
        var pupil = pupilRepo.findById(req.getPupilId()).orElseThrow(() -> new EntityNotFoundException("Pupil not found"));
        scopeService.assertInScope(scopeService.restrictedClassIds(auth), pupil.getSchoolClass() != null ? pupil.getSchoolClass().getId() : null);
        var route = routeRepo.findById(req.getRouteId()).orElseThrow(() -> new EntityNotFoundException("Route not found"));
        TransportPickupPoint point = req.getPickupPointId() != null
                ? pointRepo.findById(req.getPickupPointId()).orElseThrow(() -> new EntityNotFoundException("Pickup point not found"))
                : null;
        // Close out any existing live assignment for this pupil first — a pupil is only ever
        // on one route at a time, and this keeps the old row as history instead of leaving two
        // "current" rows around.
        assignRepo.findFirstByPupilIdAndEndedOnIsNullOrderByStartedOnDesc(pupil.getId())
                .ifPresent(prev -> { prev.setEndedOn(LocalDate.now()); assignRepo.save(prev); });
        var saved = assignRepo.save(TransportAssignment.builder().pupil(pupil).route(route)
                .pickupPointRef(point)
                .pickupPoint(point != null ? point.getName() : req.getPickupPoint())
                .academicYear(yearRepo.findByIsCurrentTrue().orElse(null))
                .startedOn(LocalDate.now())
                .build());
        billingService.billTransportFee(saved);
        return saved;
    }
    @PreAuthorize("@perm.has('transport:manage')")
    @DeleteMapping("/assignments/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteAssign(@PathVariable UUID id, Authentication auth) {
        TransportAssignment a = assignRepo.findById(id).orElseThrow(() -> new EntityNotFoundException("Assignment not found"));
        scopeService.assertInScope(scopeService.restrictedClassIds(auth), a.getPupil().getSchoolClass() != null ? a.getPupil().getSchoolClass().getId() : null);
        // Soft-close rather than delete, so this assignment still shows up when viewing a past
        // year's history — same reasoning as PupilService's class-change handling.
        a.setEndedOn(LocalDate.now());
        assignRepo.save(a);
    }

    @Data public static class VehicleReq { private String regNo; private String model; private Integer capacity; private String driverName; private String driverPhone; private String notes; }
    @Data public static class RouteReq { private String name; private String pickupPoints; private BigDecimal fee; private UUID vehicleId; }
    @Data public static class PointReq { private String name; private BigDecimal fee; }
    @Data public static class AssignReq { private UUID pupilId; private UUID routeId; private UUID pickupPointId; private String pickupPoint; }
}
