package com.brightminds.school.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "transport_assignments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TransportAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pupil_id", nullable = false)
    private Pupil pupil;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "route_id", nullable = false)
    private TransportRoute route;

    // Free-text label kept for backward compatibility / display; when pickupPointRef is set,
    // this is auto-filled from its name so existing screens reading this string still work.
    @Column(name = "pickup_point")
    private String pickupPoint;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pickup_point_id")
    private TransportPickupPoint pickupPointRef;

    @Builder.Default
    private boolean active = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYear;

    @Column(name = "started_on")
    @Builder.Default
    private LocalDate startedOn = LocalDate.now();

    // Null means still in effect — set when the pupil is reassigned to a different route or
    // taken off transport, so the row survives as history instead of being hard-deleted.
    @Column(name = "ended_on")
    private LocalDate endedOn;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
