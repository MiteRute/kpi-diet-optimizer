package com.dietoptimizer.dto.user;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.plan.MealPlanResponse;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.model.enums.Role;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public record UserDataExportResponse(
        Instant exportedAt,
        AccountInfo account,
        ProfileResponse profile,
        List<PantryItemResponse> pantryItems,
        List<MealPlanResponse> mealPlans
) {
    public record AccountInfo(
            Long id,
            String email,
            Role role,
            boolean emailVerified,
            LocalDateTime createdAt
    ) {}
}
