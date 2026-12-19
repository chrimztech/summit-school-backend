package com.summitschool.hub.repository;

import com.summitschool.hub.entity.ActivitySession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivitySessionRepository extends JpaRepository<ActivitySession, UUID> {
    List<ActivitySession> findByActivityIdOrderBySessionDateDesc(UUID activityId);
    Optional<ActivitySession> findByActivityIdAndSessionDate(UUID activityId, LocalDate date);
}
