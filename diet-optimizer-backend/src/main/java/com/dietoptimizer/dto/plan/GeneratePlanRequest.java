package com.dietoptimizer.dto.plan;

import java.time.LocalDate;

/**
 * @param replacePurchased true — користувач підтвердив заміну плану тижня, позначеного «Я купив(ла)»
 *                         (без цього сервер відповідає 409 PLAN_PURCHASED)
 */
public record GeneratePlanRequest(
        LocalDate startDate,
        Boolean replacePurchased
) {
    public GeneratePlanRequest(LocalDate startDate) {
        this(startDate, null);
    }
}
