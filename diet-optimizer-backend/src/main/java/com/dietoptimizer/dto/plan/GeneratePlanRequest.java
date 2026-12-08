package com.dietoptimizer.dto.plan;

import java.time.LocalDate;

/**
 * @param startDate тиждень плану (будь-який день, нормалізується до понеділка); null = тиждень за замовчуванням
 */
public record GeneratePlanRequest(
        LocalDate startDate
) {
}
