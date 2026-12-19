package com.summitschool.hub.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/** A secondary-school department (e.g. Sciences), grouping subjects, teachers and pathway classes. */
@Entity
@Table(name = "departments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    private String code;

    @Column(columnDefinition = "TEXT")
    private String description;

    // Serialised as headStaffId/headName only, so the head's personal and bank details never
    // travel inside every subject and class that references this department.
    @JsonIgnore
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "head_staff_id")
    private Staff head;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @JsonProperty("headStaffId")
    public UUID getHeadStaffId() { return head != null ? head.getId() : null; }

    @JsonProperty("headName")
    public String getHeadName() { return head != null ? head.getFullName() : null; }
}
