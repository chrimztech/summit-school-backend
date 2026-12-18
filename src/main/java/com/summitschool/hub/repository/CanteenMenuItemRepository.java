package com.summitschool.hub.repository;

import com.summitschool.hub.entity.CanteenMenuItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface CanteenMenuItemRepository extends JpaRepository<CanteenMenuItem, UUID> {}
