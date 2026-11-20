package com.dietoptimizer.repository;

import com.dietoptimizer.model.PantryItem;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PantryItemRepository extends JpaRepository<PantryItem, Long> {

    @EntityGraph(attributePaths = "product")
    List<PantryItem> findByUserIdOrderByProductNameAsc(Long userId);

    void deleteByUserId(Long userId);
}
