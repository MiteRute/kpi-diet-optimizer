package com.dietoptimizer.repository;

import com.dietoptimizer.model.MealPlan;
import com.dietoptimizer.model.enums.PlanStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MealPlanRepository extends JpaRepository<MealPlan, Long> {
    List<MealPlan> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<MealPlan> findByUserIdAndStatusNotOrderByCreatedAtDesc(Long userId, PlanStatus status);
    Optional<MealPlan> findByIdAndUserId(Long id, Long userId);
}
