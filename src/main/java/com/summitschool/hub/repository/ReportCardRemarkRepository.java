package com.summitschool.hub.repository;

import com.summitschool.hub.entity.ReportCardRemark;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface ReportCardRemarkRepository extends JpaRepository<ReportCardRemark, UUID> {
    Optional<ReportCardRemark> findByPupilIdAndTermId(UUID pupilId, UUID termId);
}
