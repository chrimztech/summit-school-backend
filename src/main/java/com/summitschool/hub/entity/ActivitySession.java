package com.summitschool.hub.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One meeting of an activity, with its register in activity_attendance. */
@Entity
@Table(name = "activity_sessions")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ActivitySession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "activity_id", nullable = false)
    private Activity activity;

    @Column(name = "session_date", nullable = false)
    private LocalDate sessionDate;

    private String notes;

    @Column(name = "recorded_by")
    private UUID recordedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
