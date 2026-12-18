package com.summitschool.hub.repository;

import com.summitschool.hub.entity.TransportPickupPoint;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface TransportPickupPointRepository extends JpaRepository<TransportPickupPoint, UUID> {
    List<TransportPickupPoint> findByRouteId(UUID routeId);
}
