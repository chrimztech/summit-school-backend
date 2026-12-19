package com.summitschool.hub.repository;

import com.summitschool.hub.entity.ActivityEnrollment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityEnrollmentRepository extends JpaRepository<ActivityEnrollment, UUID> {
    List<ActivityEnrollment> findByActivityIdOrderByStartDateDesc(UUID activityId);
    List<ActivityEnrollment> findByActivityIdAndStatus(UUID activityId, String status);
    List<ActivityEnrollment> findByPupilIdOrderByStartDateDesc(UUID pupilId);
    List<ActivityEnrollment> findByPupilIdInOrderByStartDateDesc(Collection<UUID> pupilIds);
    Optional<ActivityEnrollment> findByActivityIdAndPupilIdAndStatus(UUID activityId, UUID pupilId, String status);
    long countByActivityIdAndStatus(UUID activityId, String status);
}
