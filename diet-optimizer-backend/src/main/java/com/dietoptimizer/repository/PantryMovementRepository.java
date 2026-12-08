package com.dietoptimizer.repository;

import com.dietoptimizer.model.PantryMovement;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PantryMovementRepository extends JpaRepository<PantryMovement, Long> {

    @EntityGraph(attributePaths = "product")
    List<PantryMovement> findByPlanIdOrderByIdAsc(Long planId);

    List<PantryMovement> findByUserIdOrderByIdAsc(Long userId);
}
