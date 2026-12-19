package com.summitschool.hub.repository;

import com.summitschool.hub.entity.StaffDepartment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface StaffDepartmentRepository extends JpaRepository<StaffDepartment, StaffDepartment.Key> {
    List<StaffDepartment> findByDepartmentId(UUID departmentId);
    List<StaffDepartment> findByStaffId(UUID staffId);

    @Modifying
    @Query("delete from StaffDepartment s where s.departmentId = :departmentId")
    void deleteByDepartmentId(UUID departmentId);
}
