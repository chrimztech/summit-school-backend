package com.summitschool.hub.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** An award or recognition a pupil earned, optionally tied to an activity and a term. */
@Entity
@Table(name = "activity_achievements")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ActivityAchievement {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pupil_id", nullable = false)
    private Pupil pupil;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "activity_id")
    private Activity activity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "term_id")
    private Term term;

    @Column(nullable = false)
    private String title;

    private String award;

    @Column(nullable = false)
    @Builder.Default
    private String level = "SCHOOL";

    @Column(name = "achieved_on")
    private LocalDate achievedOn;

    private String description;

    @Column(name = "certificate_url")
    private String certificateUrl;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
