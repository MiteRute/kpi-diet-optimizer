package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
        name = "pantry_items",
        uniqueConstraints = @UniqueConstraint(name = "uq_pantry_user_product", columnNames = {"user_id", "product_id"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PantryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "quantity_g", nullable = false)
    private Integer quantityG;
}
