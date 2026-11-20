package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

public record InfeasibilityReportDto(
        String primaryReason,
        BigDecimal estimatedMinBudgetUah,
        BigDecimal userMaxBudgetUah,
        List<String> secondaryFactors,
        List<String> suggestions
) {}
