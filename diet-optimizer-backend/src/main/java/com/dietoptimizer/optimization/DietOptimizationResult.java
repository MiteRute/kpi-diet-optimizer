package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DietOptimizationResult(
        PlanStatus status,
        BigDecimal totalCostUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
        BigDecimal avgDailyFiberG,
        BigDecimal avgDailyTefKcal,
        BigDecimal avgDailyEffectiveKcal,
        int totalCookTimeMin,
        List<SelectedMeal> selectedMeals,
        List<CartLine> cartLines,
        List<PlanWarningDto> warnings,
        InfeasibilityReportDto infeasibilityReport,
        String solverStatus,
        double solveTimeSec,
        DietOptimizationResult cheapestWeek
) {
    /** Результат без найдешевшого тижня понад бюджет. */
    public DietOptimizationResult(
            PlanStatus status, BigDecimal totalCostUah, BigDecimal avgCalories, BigDecimal avgProtein,
            BigDecimal avgFat, BigDecimal avgCarbs, BigDecimal avgDailyFiberG, BigDecimal avgDailyTefKcal,
            BigDecimal avgDailyEffectiveKcal, int totalCookTimeMin, List<SelectedMeal> selectedMeals,
            List<CartLine> cartLines, List<PlanWarningDto> warnings, InfeasibilityReportDto infeasibilityReport,
            String solverStatus, double solveTimeSec) {
        this(status, totalCostUah, avgCalories, avgProtein, avgFat, avgCarbs, avgDailyFiberG, avgDailyTefKcal,
                avgDailyEffectiveKcal, totalCookTimeMin, selectedMeals, cartLines, warnings, infeasibilityReport,
                solverStatus, solveTimeSec, null);
    }

    /** Конструктор без діагностики CP-SAT (статус і час розв'язку не відомі). */
    public DietOptimizationResult(
            PlanStatus status,
            BigDecimal totalCostUah,
            BigDecimal avgCalories,
            BigDecimal avgProtein,
            BigDecimal avgFat,
            BigDecimal avgCarbs,
            BigDecimal avgDailyFiberG,
            BigDecimal avgDailyTefKcal,
            BigDecimal avgDailyEffectiveKcal,
            int totalCookTimeMin,
            List<SelectedMeal> selectedMeals,
            List<CartLine> cartLines,
            List<PlanWarningDto> warnings,
            InfeasibilityReportDto infeasibilityReport
    ) {
        this(status, totalCostUah, avgCalories, avgProtein, avgFat, avgCarbs, avgDailyFiberG, avgDailyTefKcal,
                avgDailyEffectiveKcal, totalCookTimeMin, selectedMeals, cartLines, warnings, infeasibilityReport,
                null, 0.0);
    }

    /** Копія результату з діагностикою CP-SAT (статус останнього розв'язку і сумарний час решателя). */
    public DietOptimizationResult withSolverDiagnostics(String solverStatus, double solveTimeSec) {
        return new DietOptimizationResult(status, totalCostUah, avgCalories, avgProtein, avgFat, avgCarbs,
                avgDailyFiberG, avgDailyTefKcal, avgDailyEffectiveKcal, totalCookTimeMin, selectedMeals, cartLines,
                warnings, infeasibilityReport, solverStatus, solveTimeSec, cheapestWeek);
    }

    /** Копія з додатковим попередженням. */
    public DietOptimizationResult withExtraWarning(PlanWarningDto warning) {
        List<PlanWarningDto> all = new java.util.ArrayList<>(warnings);
        all.add(warning);
        return new DietOptimizationResult(status, totalCostUah, avgCalories, avgProtein, avgFat, avgCarbs,
                avgDailyFiberG, avgDailyTefKcal, avgDailyEffectiveKcal, totalCookTimeMin, selectedMeals, cartLines,
                all, infeasibilityReport, solverStatus, solveTimeSec, cheapestWeek);
    }

    /**
     * Нерозв'язний результат «бюджет замалий» разом із уже знайденим найдешевшим тижнем: його можна взяти
     * як план із попередженням BUDGET_EXCEEDED, не запускаючи решатель знову.
     */
    public DietOptimizationResult withCheapestWeek(DietOptimizationResult week) {
        return new DietOptimizationResult(status, totalCostUah, avgCalories, avgProtein, avgFat, avgCarbs,
                avgDailyFiberG, avgDailyTefKcal, avgDailyEffectiveKcal, totalCookTimeMin, selectedMeals, cartLines,
                warnings, infeasibilityReport != null ? infeasibilityReport.withCheapestWeek(week.totalCostUah()) : null,
                solverStatus, solveTimeSec, week);
    }

    public record SelectedMeal(
            int dayOfWeek,
            MealType mealType,
            int slotIndex,
            Long recipeId,
            Map<Long, Integer> ingredientAdjustments
    ) {
        public SelectedMeal(int dayOfWeek, MealType mealType, int slotIndex, Long recipeId) {
            this(dayOfWeek, mealType, slotIndex, recipeId, Map.of());
        }
    }

    /**
     * Рядок кошика на продукт. {@code packagesToBuy} — сума упаковок усіх куплених пропозицій,
     * {@code purchasedG} — сумарно куплені грами, {@code offers} — вибрані пропозиції.
     */
    public record CartLine(
            Long productId,
            int packagesToBuy,
            int totalNeededG,
            int pantryUsedG,
            int leftoverG,
            BigDecimal totalCostUah,
            boolean isPriceStale,
            boolean isPerishable,
            ShelfLifeCategory shelfLifeCategory,
            int purchasedG,
            List<CartOfferLine> offers
    ) {
        /** Рядок без даних про пропозиції (купівля резервної упаковки каталогу). */
        public CartLine(Long productId, int packagesToBuy, int totalNeededG, int pantryUsedG, int leftoverG,
                        BigDecimal totalCostUah, boolean isPriceStale, boolean isPerishable,
                        ShelfLifeCategory shelfLifeCategory) {
            this(productId, packagesToBuy, totalNeededG, pantryUsedG, leftoverG, totalCostUah, isPriceStale,
                    isPerishable, shelfLifeCategory, Math.max(0, totalNeededG - pantryUsedG + leftoverG), List.of());
        }
    }

    /** Куплена пропозиція: знімок полів пропозиції, кількість упаковок і вартість. */
    public record CartOfferLine(
            Long offerId,
            String title,
            int packageSizeG,
            BigDecimal unitPriceUah,
            BigDecimal oldPriceUah,
            boolean isWeighted,
            int packagesToBuy,
            BigDecimal totalCostUah,
            boolean isPriceStale,
            boolean isCatalogFallback
    ) {}

    public static DietOptimizationResult infeasible(InfeasibilityReportDto report) {
        return new DietOptimizationResult(
                PlanStatus.INFEASIBLE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                0,
                List.of(),
                List.of(),
                List.of(),
                report
        );
    }
}
