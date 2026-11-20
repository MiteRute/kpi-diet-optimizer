package com.dietoptimizer.dto.plan;

import java.time.LocalDate;

public record GeneratePlanRequest(
        LocalDate startDate
) {}
