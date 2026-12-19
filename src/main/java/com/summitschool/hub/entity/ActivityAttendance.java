package com.summitschool.hub.entity;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "activity_attendance")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ActivityAttendance {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private ActivitySession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pupil_id", nullable = false)
    private Pupil pupil;

    /** PRESENT, ABSENT or EXCUSED. */
    @Column(nullable = false)
    @Builder.Default
    private String status = "PRESENT";
}
