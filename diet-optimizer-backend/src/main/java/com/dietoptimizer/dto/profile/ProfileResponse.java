package com.dietoptimizer.dto.profile;

import com.dietoptimizer.model.enums.PrepType;

import java.math.BigDecimal;
import java.util.Set;

public record ProfileResponse(
        Long id,
        Long userId,
        Integer targetCalories,
        Integer minProtein,
        Integer maxProtein,
        Integer minFat,
        Integer maxFat,
        Integer minCarbs,
        Integer maxCarbs,
        BigDecimal maxWeeklyBudgetUah,
        Integer maxCookTimeMin,
        Integer mealsPerDay,
        Set<PrepType> allowedPrepTypes,
        Set<Long> excludedProductIds,
        Integer priorityCost,
        Integer priorityMacros,
        Integer priorityTime,
        Integer priorityVariety
) {}
