package com.summitschool.hub.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.util.UUID;

/** A teacher's membership of a department; one membership per teacher can be their main one. */
@Entity
@Table(name = "staff_departments")
@IdClass(StaffDepartment.Key.class)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StaffDepartment {

    @Id
    @Column(name = "staff_id")
    private UUID staffId;

    @Id
    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "is_primary")
    private boolean primary;

    @Data @NoArgsConstructor @AllArgsConstructor
    public static class Key implements Serializable {
        private UUID staffId;
        private UUID departmentId;
    }
}
