package com.dietoptimizer.repository;

import com.dietoptimizer.model.Recipe;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface RecipeRepository extends JpaRepository<Recipe, Long> {

    @EntityGraph(attributePaths = {"ingredients", "ingredients.product"})
    @Query("SELECT r FROM Recipe r ORDER BY r.id ASC")
    List<Recipe> findAllWithIngredients();

    @EntityGraph(attributePaths = {"ingredients", "ingredients.product"})
    @Query("SELECT r FROM Recipe r WHERE r.id = :id")
    Optional<Recipe> findByIdWithIngredients(Long id);
}
