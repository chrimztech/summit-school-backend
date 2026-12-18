package com.brightminds.school.repository;

import com.brightminds.school.entity.AcademicYear;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import java.util.UUID;

public interface AcademicYearRepository extends JpaRepository<AcademicYear, UUID> {
    Optional<AcademicYear> findByIsCurrentTrue();

    // "Current" is a singleton (ParentPortalService and others assume exactly one current year
    // exists) — clear every other row before a controller marks one as current, so two years
    // can never both carry the flag.
    @Modifying
    @Query("update AcademicYear y set y.isCurrent = false where y.id <> :exceptId and y.isCurrent = true")
    void clearCurrentExcept(UUID exceptId);

    @Modifying
    @Query("update AcademicYear y set y.isCurrent = false where y.isCurrent = true")
    void clearAllCurrent();
}
