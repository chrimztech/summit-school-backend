package com.summitschool.hub.repository;

import com.summitschool.hub.entity.ActivityAchievement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ActivityAchievementRepository extends JpaRepository<ActivityAchievement, UUID> {
    List<ActivityAchievement> findAllByOrderByAchievedOnDesc();
    List<ActivityAchievement> findByPupilIdOrderByAchievedOnDesc(UUID pupilId);
    List<ActivityAchievement> findByPupilIdInOrderByAchievedOnDesc(Collection<UUID> pupilIds);
    List<ActivityAchievement> findByActivityIdOrderByAchievedOnDesc(UUID activityId);
}
