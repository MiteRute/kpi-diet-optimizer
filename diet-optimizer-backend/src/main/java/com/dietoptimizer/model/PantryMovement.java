package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Рух домашніх запасів (V24): delta_g > 0 додано, < 0 списано. */
@Entity
@Table(name = "pantry_movements")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PantryMovement {

    public static final String PLAN_USED = "PLAN_USED";
    public static final String PLAN_LEFTOVER = "PLAN_LEFTOVER";
    public static final String PLAN_REVERT = "PLAN_REVERT";
    public static final String MANUAL = "MANUAL";
    /** Прострочений запас списано при позначці «Я купив(ла)» (рух плану, відкат його повертає). */
    public static final String EXPIRED = "EXPIRED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "plan_id")
    private Long planId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "delta_g", nullable = false)
    private Integer deltaG;

    @Column(name = "reason", nullable = false, length = 24)
    private String reason;

    /** added_at запису запасів до руху; відкат відновлює його. */
    @Column(name = "added_at_before")
    private LocalDateTime addedAtBefore;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
