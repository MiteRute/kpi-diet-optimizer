package com.dietoptimizer.repository;

import com.dietoptimizer.model.MealPlanItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MealPlanItemRepository extends JpaRepository<MealPlanItem, Long> {
    Optional<MealPlanItem> findByIdAndPlanId(Long id, Long planId);
}
