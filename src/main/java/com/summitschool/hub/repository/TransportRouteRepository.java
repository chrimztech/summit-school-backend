package com.summitschool.hub.repository;

import com.summitschool.hub.entity.TransportRoute;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface TransportRouteRepository extends JpaRepository<TransportRoute, UUID> {}
