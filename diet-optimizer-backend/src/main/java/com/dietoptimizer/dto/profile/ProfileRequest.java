package com.dietoptimizer.dto.profile;

import com.dietoptimizer.model.enums.PrepType;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.Set;

public record ProfileRequest(
        @NotNull @Min(800) @Max(6000) Integer targetCalories,
        @NotNull @Min(0) Integer minProtein,
        @NotNull @Min(0) Integer maxProtein,
        @NotNull @Min(0) Integer minFat,
        @NotNull @Min(0) Integer maxFat,
        @NotNull @Min(0) Integer minCarbs,
        @NotNull @Min(0) Integer maxCarbs,
        @NotNull
        @DecimalMin(value = "100.00", message = "Тижневий бюджет має бути щонайменше 100 ₴")
        @DecimalMax(value = "50000.00", message = "Тижневий бюджет не може перевищувати 50 000 ₴")
        BigDecimal maxWeeklyBudgetUah,
        @NotNull @Min(0) @Max(300) Integer maxCookTimeMin,
        @NotNull @Min(3) @Max(5) Integer mealsPerDay,
        @NotEmpty Set<PrepType> allowedPrepTypes,
        Set<Long> excludedProductIds,
        @NotNull @Min(1) @Max(5) Integer priorityCost,
        @NotNull @Min(1) @Max(5) Integer priorityMacros,
        @NotNull @Min(1) @Max(5) Integer priorityTime,
        @NotNull @Min(1) @Max(5) Integer priorityVariety
) {}
