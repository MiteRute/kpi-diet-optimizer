package com.dietoptimizer.repository;

import com.dietoptimizer.model.ProductOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ProductOfferRepository extends JpaRepository<ProductOffer, Long> {

    List<ProductOffer> findByProductIdIn(Collection<Long> productIds);

    List<ProductOffer> findByProductIdInAndIsAvailableTrue(Collection<Long> productIds);

    List<ProductOffer> findByIsAvailableTrue();
}
