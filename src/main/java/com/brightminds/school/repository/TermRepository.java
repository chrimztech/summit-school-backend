package com.brightminds.school.repository;

import com.brightminds.school.entity.Term;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TermRepository extends JpaRepository<Term, UUID> {
    Optional<Term> findByIsCurrentTrue();
    List<Term> findByAcademicYearId(UUID academicYearId);

    // "Current" is a school-wide singleton (ParentPortalService and others assume exactly one
    // current term exists) — clear every other row before a controller marks one as current,
    // so two terms can never both carry the flag.
    @Modifying
    @Query("update Term t set t.isCurrent = false where t.id <> :exceptId and t.isCurrent = true")
    void clearCurrentExcept(UUID exceptId);

    @Modifying
    @Query("update Term t set t.isCurrent = false where t.isCurrent = true")
    void clearAllCurrent();
}
