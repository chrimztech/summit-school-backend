package com.summitschool.hub.repository;

import com.summitschool.hub.entity.GuardianPupil;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GuardianPupilRepository extends JpaRepository<GuardianPupil, UUID> {
    List<GuardianPupil> findByPupilId(UUID pupilId);
    List<GuardianPupil> findByGuardianId(UUID guardianId);
    Optional<GuardianPupil> findByGuardianIdAndPupilId(UUID guardianId, UUID pupilId);
    boolean existsByGuardianIdAndPupilId(UUID guardianId, UUID pupilId);
    // Derived deletes load-then-remove and need a transaction; the controller calls this directly.
    @Transactional
    void deleteByPupilIdAndGuardianId(UUID pupilId, UUID guardianId);
}
