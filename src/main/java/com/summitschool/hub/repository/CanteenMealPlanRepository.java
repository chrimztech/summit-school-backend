package com.summitschool.hub.repository;

import com.summitschool.hub.entity.CanteenMealPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface CanteenMealPlanRepository extends JpaRepository<CanteenMealPlan, UUID> {}
