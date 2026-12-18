package com.summitschool.hub.repository;

import com.summitschool.hub.entity.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {
    List<PurchaseOrder> findAllByOrderByOrderDateDesc();
    boolean existsByPoNo(String poNo);
}
