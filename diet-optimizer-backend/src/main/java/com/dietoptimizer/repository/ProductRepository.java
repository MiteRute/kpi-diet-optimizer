package com.dietoptimizer.repository;

import com.dietoptimizer.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findAllByOrderByIdAsc();
    List<Product> findByNameContainingIgnoreCaseOrderByNameAsc(String query);
}
