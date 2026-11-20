package com.dietoptimizer.model;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;
import jakarta.persistence.*;
import lombok.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "recipes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Recipe {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_type", nullable = false, length = 20)
    private MealType mealType;

    @Enumerated(EnumType.STRING)
    @Column(name = "prep_type", nullable = false, length = 20)
    private PrepType prepType;

    @Column(name = "cook_time_min", nullable = false)
    private Integer cookTimeMin;

    @Column(name = "portion_weight_g", nullable = false)
    private Integer portionWeightG;

    @Column(name = "tags", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String tagsRaw = "";

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<RecipeIngredient> ingredients = new ArrayList<>();

    public List<String> getTags() {
        if (tagsRaw == null || tagsRaw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(tagsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
