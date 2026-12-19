package com.summitschool.hub.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "classes")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SchoolClass {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    private String stream;

    @Column(name = "level_order")
    @Builder.Default
    private int levelOrder = 1;

    private Integer capacity;

    /** PRIMARY, JUNIOR_SECONDARY or SENIOR_SECONDARY. Primary classes are taught entirely by
     *  their class teacher; secondary classes use subject-teaching assignments. */
    @Column(nullable = false)
    @Builder.Default
    private String section = "PRIMARY";

    /** Optional pathway department for a secondary class (e.g. "Grade 11 Sciences"). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "class_teacher_id")
    private Staff classTeacher;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    public static final Set<String> SECTIONS = Set.of("PRIMARY", "JUNIOR_SECONDARY", "SENIOR_SECONDARY");

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isSecondary() { return section != null && !"PRIMARY".equals(section); }
}
