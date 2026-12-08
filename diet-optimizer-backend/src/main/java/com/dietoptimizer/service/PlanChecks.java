package com.dietoptimizer.service;

import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.optimization.VarietyLimits;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Перевірки плану після ручних замін страв: ті самі межі, що тримає решатель (денний коридор ккал ±8 %,
 * середнє за тиждень ±3 %, ліміт часу готування, ліміт повторів), але як попередження — заміна дозволена.
 */
public final class PlanChecks {

    /** Денний коридор калорій, як у решателя: 0.92–1.08 цілі. */
    static final double DAILY_KCAL_TOLERANCE = 0.08;
    /** Середня калорійність тижня, як у решателя: 0.97–1.03 цілі. */
    static final double WEEKLY_KCAL_TOLERANCE = 0.03;

    private static final Pattern RELAXED_LIMIT = Pattern.compile("послаблено до (\\d+)");

    private PlanChecks() {
    }

    /** «День 3: 2380 ккал — поза денним коридором 1840–2160 ккал (±8 %)». */
    public static Optional<PlanWarningDto> dayCalories(int day, double kcal, Integer target) {
        if (target == null || target <= 0) {
            return Optional.empty();
        }
        long min = Math.round(Math.floor(target * (1 - DAILY_KCAL_TOLERANCE)));
        long max = Math.round(Math.ceil(target * (1 + DAILY_KCAL_TOLERANCE)));
        if (kcal >= min && kcal <= max) {
            return Optional.empty();
        }
        return Optional.of(new PlanWarningDto("CALORIES_DAY_OUT_OF_RANGE",
                String.format("День %d: %d ккал — поза денним коридором %d–%d ккал (±8 %%).",
                        day, Math.round(kcal), min, max),
                day, null, null));
    }

    /** «День 3: час готування 62 хв перевищує ліміт 45 хв/день на 17 хв». */
    public static Optional<PlanWarningDto> dayCookTime(int day, int minutes, Integer limit) {
        if (limit == null || limit <= 0 || minutes <= limit) {
            return Optional.empty();
        }
        return Optional.of(new PlanWarningDto("COOK_TIME_EXCEEDED",
                String.format("День %d: час готування %d хв перевищує ліміт %d хв/день на %d хв.",
                        day, minutes, limit, minutes - limit),
                day, null, null));
    }

    /** «Страва «Вівсянка» буде 7 разів на тиждень, ліміт 2». */
    public static Optional<PlanWarningDto> recipeRepeats(Long recipeId, String recipeName, int count, int limit) {
        if (count <= limit) {
            return Optional.empty();
        }
        return Optional.of(new PlanWarningDto("VARIETY_EXCEEDED",
                String.format("Страва «%s» буде %d %s на тиждень, ліміт %d.", recipeName, count, times(count), limit),
                null, recipeId, null));
    }

    /** Усі страви понад ліміт повторів (для «Підсумку» після замін). */
    public static List<PlanWarningDto> varietyExceeded(Map<Long, String> names, Map<Long, Integer> counts, int limit) {
        List<PlanWarningDto> result = new ArrayList<>();
        counts.forEach((recipeId, count) -> {
            if (count > limit) {
                result.add(new PlanWarningDto("VARIETY_EXCEEDED",
                        String.format("Після замін страва «%s» — %d %s на тиждень, ліміт %d.",
                                names.getOrDefault(recipeId, "?"), count, times(count), limit),
                        null, recipeId, null));
            }
        });
        return result;
    }

    /** «Середня калорійність тижня 2240 ккал/день — поза межами 1940–2060 ккал (±3 %)». */
    public static Optional<PlanWarningDto> weeklyCalories(double avgKcal, Integer target) {
        if (target == null || target <= 0) {
            return Optional.empty();
        }
        long min = Math.round(Math.floor(target * (1 - WEEKLY_KCAL_TOLERANCE)));
        long max = Math.round(Math.ceil(target * (1 + WEEKLY_KCAL_TOLERANCE)));
        if (avgKcal >= min && avgKcal <= max) {
            return Optional.empty();
        }
        return Optional.of(new PlanWarningDto("CALORIES_OUT_OF_RANGE",
                String.format("Середня калорійність тижня %d ккал/день — поза межами %d–%d ккал (±3 %% від цілі %d).",
                        Math.round(avgKcal), min, max, target),
                null, null, null));
    }

    /**
     * Ліміт повторів плану: базовий за пріоритетом «Різноманітність», або послаблений, якщо план складено з
     * VARIETY_RELAXED («… послаблено до 3 разів …»).
     */
    public static int repeatLimit(Integer priorityVariety, List<PlanWarningDto> planWarnings) {
        int limit = VarietyLimits.baseLimit(priorityVariety != null ? priorityVariety : 3);
        if (planWarnings != null) {
            for (PlanWarningDto w : planWarnings) {
                if ("VARIETY_RELAXED".equals(w.code()) && w.message() != null) {
                    Matcher m = RELAXED_LIMIT.matcher(w.message());
                    // Без числа — план складено взагалі без ліміту повторів
                    limit = m.find() ? Math.max(limit, Integer.parseInt(m.group(1))) : Integer.MAX_VALUE;
                }
            }
        }
        return limit;
    }

    static String times(int n) {
        int mod100 = n % 100;
        int mod10 = n % 10;
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
            return "рази";
        }
        return "разів";
    }
}
