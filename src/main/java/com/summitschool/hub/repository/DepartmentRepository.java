package com.summitschool.hub.repository;

import com.summitschool.hub.entity.Department;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {
    List<Department> findAllByOrderByNameAsc();
    List<Department> findByHeadUserId(UUID userId);
    boolean existsByNameIgnoreCase(String name);
}
