package com.summitschool.hub.repository;

import com.summitschool.hub.entity.ActivityAttendance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ActivityAttendanceRepository extends JpaRepository<ActivityAttendance, UUID> {
    List<ActivityAttendance> findBySessionId(UUID sessionId);
    List<ActivityAttendance> findBySessionIdIn(Collection<UUID> sessionIds);
    List<ActivityAttendance> findByPupilId(UUID pupilId);
    List<ActivityAttendance> findByPupilIdIn(Collection<UUID> pupilIds);
}
