package com.brightminds.school.repository;

import com.brightminds.school.entity.TransportAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransportAssignmentRepository extends JpaRepository<TransportAssignment, UUID> {
    List<TransportAssignment> findByRouteId(UUID routeId);
    Optional<TransportAssignment> findByPupilIdAndActiveTrue(UUID pupilId);
    List<TransportAssignment> findByEndedOnIsNull();
    List<TransportAssignment> findByRouteIdAndEndedOnIsNull(UUID routeId);
    Optional<TransportAssignment> findFirstByPupilIdAndEndedOnIsNullOrderByStartedOnDesc(UUID pupilId);
    // Backs the "view transport assignments as of year X" history view, same shape as
    // PupilEnrollmentRepository.findByAcademicYearId.
    List<TransportAssignment> findByAcademicYearId(UUID academicYearId);
}
