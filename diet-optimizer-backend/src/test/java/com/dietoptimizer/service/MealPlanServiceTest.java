package com.dietoptimizer.service;

import com.dietoptimizer.config.ApiException;
import com.dietoptimizer.dto.plan.CartOfferLineResponse;
import com.dietoptimizer.dto.plan.ShoppingCartItemResponse;
import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.MealPlanResponse;
import com.dietoptimizer.dto.plan.MealPlanSummaryResponse;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.dto.plan.RefreshPricesResponse;
import com.dietoptimizer.dto.profile.ProfileRequest;
import com.dietoptimizer.model.*;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationResult;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.dietoptimizer.optimization.DietOptimizationSolver;
import com.dietoptimizer.optimization.NutritionCalculator;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.price.ProductOfferSyncService;
import com.dietoptimizer.price.ProductOfferSyncService.OfferSyncResult;
import com.dietoptimizer.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.dietoptimizer.optimization.DietOptimizationInput;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MealPlanServiceTest {

    @Mock private MealPlanRepository mealPlanRepository;
    @Mock private MealPlanItemRepository mealPlanItemRepository;
    @Mock private NutritionProfileRepository profileRepository;
    @Mock private PantryItemRepository pantryItemRepository;
    @Mock private ProductRepository productRepository;
    @Mock private RecipeRepository recipeRepository;
    @Mock private UserRepository userRepository;
    @Mock private DietOptimizationSolver solver;
    @Mock private PriceProvider priceProvider;
    @Mock private ProductOfferRepository productOfferRepository;
    @Mock private ProductOfferSyncService offerSyncService;
    @Mock private PantryMovementRepository pantryMovementRepository;

    private CatalogService catalogService;
    private MealPlanService mealPlanService;

    private User user;
    private NutritionProfile profile;
    private Product oats;
    private Product eggs;
    private Product chicken;
    private Recipe breakfastRecipe;

    @BeforeEach
    void setUp() {
        catalogService = new CatalogService(productRepository, recipeRepository, priceProvider, productOfferRepository);
        mealPlanService = new MealPlanService(
                mealPlanRepository,
                mealPlanItemRepository,
                profileRepository,
                pantryItemRepository,
                productRepository,
                recipeRepository,
                userRepository,
                solver,
                priceProvider,
                catalogService,
                new ObjectMapper(),
                productOfferRepository,
                offerSyncService,
                pantryMovementRepository
        );

        user = User.builder().id(1L).email("test@kpi.ua").passwordHash("hash").build();
        profile = NutritionProfile.builder()
                .id(1L)
                .user(user)
                .targetCalories(2000)
                .minProtein(100).maxProtein(160)
                .minFat(50).maxFat(80)
                .minCarbs(150).maxCarbs(260)
                .maxWeeklyBudgetUah(new BigDecimal("1800.00"))
                .maxCookTimeMin(30)
                .mealsPerDay(3)
                .allowedPrepTypesRaw("READY_MADE,SEMI_FINISHED,FROM_SCRATCH")
                .excludedProductIdsRaw("")
                .priorityCost(3).priorityMacros(3).priorityTime(3).priorityVariety(3)
                .build();

        oats = Product.builder()
                .id(14L).name("Вівсяні пластівці").packageSizeG(800).priceUah(new BigDecimal("39.90"))
                .caloriesPer100g(new BigDecimal("331.00"))
                .proteinPer100g(new BigDecimal("12.30"))
                .fatPer100g(new BigDecimal("6.20"))
                .carbsPer100g(new BigDecimal("61.80"))
                .fiberPer100g(new BigDecimal("10.60"))
                .allergenTagsRaw("GLUTEN")
                .shelfLifeCategory(ShelfLifeCategory.LONG)
                .isPerishable(false)
                .displayUnit("г").unitWeightG(1)
                .priceUpdatedAt(LocalDateTime.now())
                .build();

        eggs = Product.builder()
                .id(6L).name("Яйця курячі С1").packageSizeG(600).priceUah(new BigDecimal("64.90"))
                .caloriesPer100g(new BigDecimal("150.20"))
                .proteinPer100g(new BigDecimal("12.60"))
                .fatPer100g(new BigDecimal("10.60"))
                .carbsPer100g(new BigDecimal("1.10"))
                .fiberPer100g(BigDecimal.ZERO)
                .allergenTagsRaw("EGGS")
                .shelfLifeCategory(ShelfLifeCategory.MEDIUM)
                .isPerishable(false)
                .displayUnit("шт").unitWeightG(60)
                .priceUpdatedAt(LocalDateTime.now())
                .build();

        chicken = Product.builder()
                .id(1L).name("Куряче філе").packageSizeG(700).priceUah(new BigDecimal("139.00"))
                .caloriesPer100g(new BigDecimal("113.10"))
                .proteinPer100g(new BigDecimal("23.60"))
                .fatPer100g(new BigDecimal("1.90"))
                .carbsPer100g(new BigDecimal("0.40"))
                .fiberPer100g(BigDecimal.ZERO)
                .allergenTagsRaw("MEAT")
                .shelfLifeCategory(ShelfLifeCategory.SHORT)
                .isPerishable(true)
                .displayUnit("г").unitWeightG(1)
                .priceUpdatedAt(LocalDateTime.now())
                .build();

        breakfastRecipe = Recipe.builder()
                .id(1L).name("Вівсянка").mealType(MealType.BREAKFAST).prepType(PrepType.FROM_SCRATCH)
                .cookTimeMin(10).portionWeightG(100).tagsRaw("VEGETARIAN")
                .ingredients(new ArrayList<>())
                .build();
        breakfastRecipe.getIngredients().add(
                RecipeIngredient.builder().id(1L).recipe(breakfastRecipe).product(oats).amountG(100).build()
        );
    }

    @Test
    @DisplayName("NutritionCalculator uses exact 4-9-4 formula with 2 kcal/g fiber and computes reference TEF")
    void shouldComputeExactFiberCaloriesAndReferenceTef() {
        // 100g oats: 4*12.3 + 9*6.2 + 4*(61.8 - 10.6) + 2*10.6 = 49.2 + 55.8 + 204.8 + 21.2 = 331.00
        BigDecimal oatsKcal = NutritionCalculator.calculateCalories(
                new BigDecimal("12.30"), new BigDecimal("6.20"), new BigDecimal("61.80"), new BigDecimal("10.60")
        );
        assertThat(oatsKcal).isEqualByComparingTo("331.00");

        // Reference TEF: round(140*4*0.25 + (220-30)*4*0.07 + 65*9*0.02) = round(140 + 53.2 + 11.7) = 205
        BigDecimal avgCal = NutritionCalculator.calculateCalories(
                new BigDecimal("140"), new BigDecimal("65"), new BigDecimal("220"), new BigDecimal("30")
        );
        assertThat(avgCal).isEqualByComparingTo("1965.00");

        BigDecimal tef = NutritionCalculator.calculateTefKcal(
                new BigDecimal("140"), new BigDecimal("65"), new BigDecimal("220"), new BigDecimal("30")
        );
        assertThat(tef).isEqualByComparingTo("205");

        BigDecimal effective = NutritionCalculator.calculateEffectiveKcal(avgCal, tef);
        assertThat(effective).isEqualByComparingTo("1760.00");
    }

    @Test
    @DisplayName("Does NOT persist INFEASIBLE plans and does NOT delete previous valid plans")
    void shouldNotPersistInfeasiblePlanOrDeletePreviousValidPlan() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());

        InfeasibilityReportDto report = new InfeasibilityReportDto(
                "Бюджету недостатньо",
                new BigDecimal("1200.00"),
                new BigDecimal("500.00"),
                List.of("Фактор 1"),
                List.of("Збільште бюджет")
        );
        when(solver.solve(any())).thenReturn(DietOptimizationResult.infeasible(report));

        MealPlanResponse response = mealPlanService.generatePlan(1L, LocalDate.now());

        assertThat(response.id()).isNull();
        assertThat(response.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(response.infeasibilityReport()).isEqualTo(report);
        verify(mealPlanRepository, never()).save(any());
        verify(mealPlanRepository, never()).deleteAll(any());
        verify(mealPlanRepository, never()).delete(any());
    }

    @Test
    @DisplayName("«Бюджет замалий»: the cheapest week is saved hidden (INFEASIBLE) and its id is in the report")
    void budgetTooSmallSavesCheapestWeekHidden() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());
        MealPlan oldCandidate = MealPlan.builder().id(70L).user(user).startDate(LocalDate.now())
                .status(PlanStatus.INFEASIBLE).build();
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(oldCandidate));

        List<SelectedMeal> meals = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            meals.add(new SelectedMeal(d, MealType.BREAKFAST, 0, 1L, Map.of()));
        }
        DietOptimizationResult week = new DietOptimizationResult(
                PlanStatus.FEASIBLE, new BigDecimal("2432.00"), new BigDecimal("2100"), BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("2100"), 70, meals,
                List.of(new CartLine(14L, 1, 700, 0, 100, new BigDecimal("2432.00"), false, false, ShelfLifeCategory.LONG)),
                List.of(new PlanWarningDto("BUDGET_EXCEEDED", "понад бюджет", null, null, null)), null);
        InfeasibilityReportDto report = new InfeasibilityReportDto("Бюджет замалий", new BigDecimal("2432.00"),
                new BigDecimal("2000.00"), List.of(), List.of());
        when(solver.solve(any())).thenReturn(DietOptimizationResult.infeasible(report).withCheapestWeek(week));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(71L);
            return p;
        });

        MealPlanResponse response = mealPlanService.generatePlan(1L, LocalDate.now());

        assertThat(response.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(response.id()).isNull();
        assertThat(response.infeasibilityReport().budgetTooSmall()).isTrue();
        assertThat(response.infeasibilityReport().cheapestPlanId()).isEqualTo(71L);
        assertThat(response.infeasibilityReport().cheapestWeekCostUah()).isEqualByComparingTo("2432.00");
        assertThat(response.infeasibilityReport().suggestedBudgetUah()).isEqualByComparingTo("2800");
        ArgumentCaptor<MealPlan> saved = ArgumentCaptor.forClass(MealPlan.class);
        verify(mealPlanRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(saved.getValue().getItems()).hasSize(7);
        verify(mealPlanRepository).deleteAll(List.of(oldCandidate));
    }

    @Test
    @DisplayName("«Взяти найдешевший тиждень» turns the hidden plan into the week's plan and replaces that week's other plans")
    void acceptCheapestMakesHiddenPlanTheWeeksPlan() {
        LocalDate monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY);
        MealPlan candidate = MealPlan.builder().id(71L).user(user).startDate(monday).status(PlanStatus.INFEASIBLE)
                .totalCostUah(new BigDecimal("2432.00")).budgetLimitUah(new BigDecimal("2000.00"))
                .warningsJson("[]").items(new ArrayList<>()).cartItems(new ArrayList<>()).build();
        candidate.getItems().add(MealPlanItem.builder().plan(candidate).dayOfWeek(1).mealType(MealType.BREAKFAST)
                .slotIndex(0).recipe(breakfastRecipe).build());
        MealPlan sameWeek = MealPlan.builder().id(60L).user(user).startDate(monday).status(PlanStatus.FEASIBLE).build();
        MealPlan otherWeek = MealPlan.builder().id(61L).user(user).startDate(monday.plusWeeks(1))
                .status(PlanStatus.FEASIBLE).build();
        when(mealPlanRepository.findByIdAndUserId(71L, 1L)).thenReturn(Optional.of(candidate));
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(candidate, sameWeek, otherWeek));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        MealPlanResponse response = mealPlanService.acceptCheapest(1L, 71L);

        assertThat(candidate.getStatus()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(response.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(candidate.isAcceptedOverBudget()).isTrue();
        assertThat(response.acceptedOverBudget()).isTrue();
        verify(mealPlanRepository).deleteAll(List.of(sameWeek));
    }

    @Test
    @DisplayName("«Взяти найдешевший тиждень» for a plan that is no longer hidden answers 409")
    void acceptCheapestRefusesNormalPlan() {
        MealPlan plan = MealPlan.builder().id(72L).user(user).startDate(LocalDate.now()).status(PlanStatus.FEASIBLE)
                .items(new ArrayList<>()).build();
        when(mealPlanRepository.findByIdAndUserId(72L, 1L)).thenReturn(Optional.of(plan));
        assertThatThrownBy(() -> mealPlanService.acceptCheapest(1L, 72L))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Найдешевший тиждень уже недоступний");
    }

    @Test
    @DisplayName("Overwrites existing plan from the same calendar day while preserving past-week archive plans")
    void shouldOverwriteSameDayPlanAndPreservePastArchivePlans() {
        LocalDate today = LocalDate.now();
        MealPlan sameDayPlan = MealPlan.builder()
                .id(10L).user(user).startDate(today).status(PlanStatus.FEASIBLE)
                .createdAt(today.atTime(9, 0))
                .build();
        MealPlan lastWeekPlan = MealPlan.builder()
                .id(9L).user(user).startDate(today.minusDays(7)).status(PlanStatus.FEASIBLE)
                .createdAt(today.minusDays(7).atTime(12, 0))
                .build();

        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(sameDayPlan, lastWeekPlan));

        List<SelectedMeal> meals = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            meals.add(new SelectedMeal(d, MealType.BREAKFAST, 0, 1L, Map.of()));
        }
        DietOptimizationResult feasibleResult = new DietOptimizationResult(
                PlanStatus.FEASIBLE,
                new BigDecimal("39.90"),
                new BigDecimal("331.00"),
                new BigDecimal("12.30"),
                new BigDecimal("6.20"),
                new BigDecimal("61.80"),
                new BigDecimal("10.60"),
                new BigDecimal("28"),
                new BigDecimal("303.00"),
                70,
                meals,
                List.of(new CartLine(14L, 1, 700, 0, 100, new BigDecimal("39.90"), false, false, ShelfLifeCategory.LONG)),
                List.of(),
                null
        );
        when(solver.solve(any())).thenReturn(feasibleResult);
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(11L);
            return p;
        });

        MealPlanResponse response = mealPlanService.generatePlan(1L, today);

        assertThat(response.id()).isEqualTo(11L);
        assertThat(response.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(response.avgDailyFiberG()).isEqualByComparingTo("10.60");
        assertThat(response.avgCalories()).isEqualByComparingTo("331.00");
        assertThat(response.days()).hasSize(7);
        assertThat(response.days().getFirst().fiberG()).isEqualByComparingTo("10.60");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MealPlan>> deletedCaptor = ArgumentCaptor.forClass(List.class);
        verify(mealPlanRepository).deleteAll(deletedCaptor.capture());
        assertThat(deletedCaptor.getValue())
                .extracting(MealPlan::getId)
                .containsExactly(10L);
        verify(mealPlanRepository).save(any(MealPlan.class));
    }

    @Test
    @DisplayName("Preserves plan for another startDate created on the same day and only replaces matching startDate")
    void shouldPreserveDifferentStartDateCreatedSameDayAndReplaceMatchingStartDate() {
        LocalDate today = LocalDate.now();
        LocalDate week1Start = LocalDate.of(2026, 11, 30);
        LocalDate week2Start = LocalDate.of(2026, 12, 7);

        MealPlan week1Plan = MealPlan.builder()
                .id(20L).user(user).startDate(week1Start).status(PlanStatus.FEASIBLE)
                .createdAt(today.atTime(9, 0))
                .build();

        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());

        List<SelectedMeal> meals = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            meals.add(new SelectedMeal(d, MealType.BREAKFAST, 0, 1L, Map.of()));
        }
        DietOptimizationResult feasibleResult = new DietOptimizationResult(
                PlanStatus.FEASIBLE,
                new BigDecimal("39.90"),
                new BigDecimal("331.00"),
                new BigDecimal("12.30"),
                new BigDecimal("6.20"),
                new BigDecimal("61.80"),
                new BigDecimal("10.60"),
                new BigDecimal("28"),
                new BigDecimal("303.00"),
                70,
                meals,
                List.of(new CartLine(14L, 1, 700, 0, 100, new BigDecimal("39.90"), false, false, ShelfLifeCategory.LONG)),
                List.of(),
                null
        );
        when(solver.solve(any())).thenReturn(feasibleResult);

        // 1) Generating for a different startDate (2026-12-07) must NOT delete week1Plan (2026-11-30) even though created today
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(week1Plan));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(21L);
            return p;
        });

        MealPlanResponse week2Response = mealPlanService.generatePlan(1L, week2Start);

        assertThat(week2Response.id()).isEqualTo(21L);
        assertThat(week2Response.startDate()).isEqualTo(week2Start);
        verify(mealPlanRepository, never()).deleteAll(any());
        verify(mealPlanRepository).save(any(MealPlan.class));

        // 2) Regenerating for week2Start (2026-12-07) replaces ONLY week2Plan and keeps week1Plan intact
        MealPlan week2Plan = MealPlan.builder()
                .id(21L).user(user).startDate(week2Start).status(PlanStatus.FEASIBLE)
                .createdAt(today.atTime(10, 0))
                .build();
        reset(mealPlanRepository);
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(week2Plan, week1Plan));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(22L);
            return p;
        });

        MealPlanResponse regeneratedWeek2 = mealPlanService.generatePlan(1L, week2Start);

        assertThat(regeneratedWeek2.id()).isEqualTo(22L);
        assertThat(regeneratedWeek2.startDate()).isEqualTo(week2Start);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MealPlan>> deletedCaptor = ArgumentCaptor.forClass(List.class);
        verify(mealPlanRepository).deleteAll(deletedCaptor.capture());
        assertThat(deletedCaptor.getValue())
                .extracting(MealPlan::getId)
                .containsExactly(21L);
        verify(mealPlanRepository).save(any(MealPlan.class));
    }

    @Test
    @DisplayName("Normalizes requested date to Monday and replaces only plans of the same week (incl. legacy mid-week plans)")
    void shouldNormalizeToMondayAndReplaceOnlySameWeekPlans() {
        // Наступний тиждень відносно сьогодні: минулі тижні вже не приймаються (PlanWeek.isAllowedStart)
        LocalDate monday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE)).plusWeeks(1);
        MealPlan mondayPlan = MealPlan.builder()
                .id(30L).user(user).startDate(monday).status(PlanStatus.FEASIBLE)
                .createdAt(monday.atTime(9, 0)).build();
        MealPlan legacySundayPlan = MealPlan.builder()
                .id(31L).user(user).startDate(monday.plusDays(6)).status(PlanStatus.FEASIBLE)
                .createdAt(monday.plusDays(6).atTime(14, 0)).build();
        MealPlan nextWeekPlan = MealPlan.builder()
                .id(32L).user(user).startDate(monday.plusDays(7)).status(PlanStatus.FEASIBLE)
                .createdAt(monday.atTime(10, 0)).build();

        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(legacySundayPlan, nextWeekPlan, mondayPlan));

        List<SelectedMeal> meals = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            meals.add(new SelectedMeal(d, MealType.BREAKFAST, 0, 1L, Map.of()));
        }
        when(solver.solve(any())).thenReturn(new DietOptimizationResult(
                PlanStatus.FEASIBLE,
                new BigDecimal("39.90"), new BigDecimal("331.00"), new BigDecimal("12.30"), new BigDecimal("6.20"),
                new BigDecimal("61.80"), new BigDecimal("10.60"), new BigDecimal("28"), new BigDecimal("303.00"),
                70, meals,
                List.of(new CartLine(14L, 1, 700, 0, 100, new BigDecimal("39.90"), false, false, ShelfLifeCategory.LONG)),
                List.of(), null
        ));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(33L);
            return p;
        });

        // Середа тижня -> план починається з понеділка
        MealPlanResponse response = mealPlanService.generatePlan(1L, monday.plusDays(2));

        assertThat(response.startDate()).isEqualTo(monday);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MealPlan>> deletedCaptor = ArgumentCaptor.forClass(List.class);
        verify(mealPlanRepository).deleteAll(deletedCaptor.capture());
        assertThat(deletedCaptor.getValue())
                .extracting(MealPlan::getId)
                .containsExactlyInAnyOrder(30L, 31L);
    }

    @Test
    @DisplayName("Week range: a past week and more than two weeks ahead are refused with 400 before the solver runs")
    void generateRefusesWeeksOutOfRange() {
        LocalDate currentMonday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        for (LocalDate requested : List.of(currentMonday.minusDays(1), currentMonday.plusWeeks(3))) {
            assertThatThrownBy(() -> mealPlanService.generatePlan(1L, requested))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(400);
                        assertThat(e.getCode()).isEqualTo(MealPlanService.ERROR_CODE_WEEK_OUT_OF_RANGE);
                        assertThat(e.getExtra()).containsEntry("maxStartDate", currentMonday.plusWeeks(2).toString());
                    });
        }
        verify(solver, never()).solve(any());
    }

    @Test
    @DisplayName("Week range: the current week (any day) and two weeks ahead are accepted and normalized to Monday")
    void generateAcceptsCurrentAndTwoWeeksAhead() {
        LocalDate currentMonday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of());
        when(solver.solve(any())).thenReturn(new DietOptimizationResult(
                PlanStatus.INFEASIBLE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0,
                List.of(), List.of(), List.of(), null));

        assertThat(mealPlanService.generatePlan(1L, currentMonday.plusDays(6)).startDate()).isEqualTo(currentMonday);
        assertThat(mealPlanService.generatePlan(1L, currentMonday.plusWeeks(2).plusDays(3)).startDate())
                .isEqualTo(currentMonday.plusWeeks(2));
        verify(solver, times(2)).solve(any());
    }

    @Test
    @DisplayName("Plan by week: purchased plan wins over a newer one; a week without plans is empty")
    void planForWeekPrefersPurchased() {
        LocalDate monday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE)).plusWeeks(1);
        MealPlan newer = MealPlan.builder().id(41L).user(user).startDate(monday).status(PlanStatus.FEASIBLE)
                .createdAt(LocalDateTime.now()).build();
        MealPlan purchased = MealPlan.builder().id(40L).user(user).startDate(monday).status(PlanStatus.FEASIBLE)
                .purchasedAt(LocalDateTime.now().minusDays(1)).createdAt(LocalDateTime.now().minusDays(2)).build();
        MealPlan otherWeek = MealPlan.builder().id(39L).user(user).startDate(monday.minusWeeks(1)).status(PlanStatus.FEASIBLE)
                .createdAt(LocalDateTime.now()).build();
        when(mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(1L, PlanStatus.INFEASIBLE))
                .thenReturn(List.of(newer, otherWeek, purchased));
        lenient().when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

        assertThat(mealPlanService.getPlanForWeek(1L, monday.plusDays(4))).get()
                .extracting(MealPlanResponse::id).isEqualTo(40L);
        assertThat(mealPlanService.getPlanForWeek(1L, monday.plusWeeks(1))).isEmpty();
    }

    /**
     * Приклад: хумус 180 г придатний до 22.12, план 21-27.12. Тиждень беремо відносно сьогодні
     * (понеділок через два тижні = «21.12», вівторок = «22.12»), щоб тест не застарів.
     */
    private int hummusPantryUsedWhenEatenOnDay(int dayOfWeek) {
        LocalDate monday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE)).plusWeeks(2);
        LocalDate expiryDay = monday.plusDays(1);
        Product hummus = Product.builder()
                .id(40L).name("Хумус").packageSizeG(200).priceUah(new BigDecimal("60.00"))
                .caloriesPer100g(new BigDecimal("250")).proteinPer100g(new BigDecimal("7"))
                .fatPer100g(new BigDecimal("18")).carbsPer100g(new BigDecimal("14")).fiberPer100g(new BigDecimal("6"))
                .shelfLifeCategory(ShelfLifeCategory.SHORT).isPerishable(true)
                .displayUnit("г").unitWeightG(1).priceUpdatedAt(LocalDateTime.now())
                .build();
        Recipe hummusRecipe = Recipe.builder()
                .id(7L).name("Хумус з хлібцями").mealType(MealType.BREAKFAST).prepType(PrepType.READY_MADE)
                .cookTimeMin(5).portionWeightG(180).tagsRaw("")
                .ingredients(new ArrayList<>())
                .build();
        hummusRecipe.getIngredients().add(
                RecipeIngredient.builder().id(7L).recipe(hummusRecipe).product(hummus).amountG(180).build());

        MealPlan plan = oatsPlan();
        plan.setStartDate(monday);
        plan.getItems().get(dayOfWeek - 1).setRecipe(hummusRecipe);
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(mealPlanItemRepository.findByIdAndPlanId(107L, 20L)).thenReturn(Optional.of(plan.getItems().get(6)));
        when(recipeRepository.findByIdWithIngredients(1L)).thenReturn(Optional.of(breakfastRecipe));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        // SHORT: 3 дні від додавання, тож термін закінчується у вівторок плану
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of(
                PantryItem.builder().id(9L).user(user).product(hummus).quantityG(180)
                        .addedAt(expiryDay.minusDays(3).atTime(10, 0)).build()));

        var preview = mealPlanService.previewSwap(1L, 20L, 107L, 1L);
        return preview.projectedCart().stream()
                .filter(line -> line.productId().equals(40L))
                .findFirst().orElseThrow()
                .pantryUsedG();
    }

    @Test
    @DisplayName("Pantry expiry by day of use: hummus good till 22.12 is not taken for a dish on 23.12")
    void expiredBeforeDayOfUseIsNotTaken() {
        assertThat(hummusPantryUsedWhenEatenOnDay(3)).isZero();
    }

    @Test
    @DisplayName("Pantry expiry by day of use: hummus good till 22.12 is taken for a dish on 22.12")
    void usableOnDayOfUseIsTaken() {
        assertThat(hummusPantryUsedWhenEatenOnDay(2)).isEqualTo(180);
    }

    @Test
    @DisplayName("Usable days in the plan: expiry on day 2 gives 2, before the plan 0, LONG 7")
    void usableDaysInPlan() {
        LocalDate monday = LocalDate.of(2026, 12, 21);
        PantryItem hummus = PantryItem.builder().product(chicken).quantityG(180)
                .addedAt(LocalDate.of(2026, 12, 19).atTime(10, 0)).build();
        assertThat(PantryShelfLife.usableDaysInPlan(hummus, monday)).isEqualTo(2);
        hummus.setAddedAt(LocalDate.of(2026, 12, 10).atTime(10, 0));
        assertThat(PantryShelfLife.usableDaysInPlan(hummus, monday)).isZero();
        PantryItem oatsRow = PantryItem.builder().product(oats).quantityG(100)
                .addedAt(LocalDate.of(2020, 1, 1).atStartOfDay()).build();
        assertThat(PantryShelfLife.usableDaysInPlan(oatsRow, monday)).isEqualTo(7);
    }

    /** Запаси й журнал у пам'яті: репозиторії-моки поводяться як JPA (ті самі об'єкти, id при збереженні). */
    private List<PantryItem> pantryRows;
    private List<PantryMovement> journal;

    private void fakePantryStore(List<PantryItem> initial) {
        pantryRows = new ArrayList<>(initial);
        journal = new ArrayList<>();
        long[] nextId = {500L};
        lenient().when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L))
                .thenAnswer(inv -> new ArrayList<>(pantryRows));
        lenient().when(pantryItemRepository.saveAll(any())).thenAnswer(inv -> {
            Iterable<PantryItem> rows = inv.getArgument(0);
            for (PantryItem row : rows) {
                if (row.getId() == null) {
                    row.setId(nextId[0]++);
                }
                if (!pantryRows.contains(row)) {
                    pantryRows.add(row);
                }
            }
            return rows;
        });
        lenient().doAnswer(inv -> {
            Iterable<PantryItem> rows = inv.getArgument(0);
            rows.forEach(pantryRows::remove);
            return null;
        }).when(pantryItemRepository).deleteAll(any());
        lenient().when(pantryMovementRepository.saveAll(any())).thenAnswer(inv -> {
            Iterable<PantryMovement> moves = inv.getArgument(0);
            moves.forEach(journal::add);
            return moves;
        });
        lenient().when(pantryMovementRepository.findByPlanIdOrderByIdAsc(any())).thenAnswer(inv -> {
            Long planId = inv.getArgument(0);
            return journal.stream().filter(m -> planId.equals(m.getPlanId())).toList();
        });
    }

    private Optional<PantryItem> pantryRow(Long productId) {
        return pantryRows.stream().filter(pi -> pi.getProduct().getId().equals(productId)).findFirst();
    }

    private MealPlan leftoverPlan() {
        MealPlan plan = MealPlan.builder()
                .id(55L).user(user).startDate(LocalDate.now()).status(PlanStatus.FEASIBLE)
                .cartItems(new ArrayList<>())
                .build();
        // LONG: 80 г із запасів, залишок 250 г
        plan.getCartItems().add(ShoppingCartItem.builder()
                .id(1L).plan(plan).product(oats).packagesToBuy(1).totalNeededG(550).pantryUsedG(80).leftoverG(250)
                .totalCostUah(new BigDecimal("39.90")).build());
        // MEDIUM: залишок 180 г, у запасах ще немає
        plan.getCartItems().add(ShoppingCartItem.builder()
                .id(2L).plan(plan).product(eggs).packagesToBuy(1).totalNeededG(420).pantryUsedG(0).leftoverG(180)
                .totalCostUah(new BigDecimal("64.90")).build());
        // SHORT: увесь запас 50 г використано, залишок 120 г не переноситься
        plan.getCartItems().add(ShoppingCartItem.builder()
                .id(3L).plan(plan).product(chicken).packagesToBuy(1).totalNeededG(580).pantryUsedG(50).leftoverG(120)
                .totalCostUah(new BigDecimal("139.00")).build());
        return plan;
    }

    @Test
    @DisplayName("«Я купив(ла)» writes off pantry grams and adds MEDIUM/LONG leftovers; unmarking returns grams and dates exactly")
    void purchaseAndRevertMovePantryExactly() {
        LocalDateTime oatsAdded = LocalDateTime.of(2026, 11, 1, 9, 0);
        LocalDateTime chickenAdded = LocalDateTime.of(2026, 12, 6, 18, 0);
        fakePantryStore(List.of(
                PantryItem.builder().id(100L).user(user).product(oats).quantityG(100).addedAt(oatsAdded).build(),
                PantryItem.builder().id(101L).user(user).product(chicken).quantityG(50).addedAt(chickenAdded).build()
        ));
        MealPlan plan = leftoverPlan();
        when(mealPlanRepository.findByIdAndUserId(55L, 1L)).thenReturn(Optional.of(plan));

        for (int cycle = 0; cycle < 2; cycle++) {
            mealPlanService.setPurchased(1L, 55L, true);

            assertThat(pantryRow(14L)).get().extracting(PantryItem::getQuantityG).isEqualTo(270);
            assertThat(pantryRow(6L)).get().extracting(PantryItem::getQuantityG).isEqualTo(180);
            assertThat(pantryRow(1L)).isEmpty();

            mealPlanService.setPurchased(1L, 55L, false);

            assertThat(pantryRows).hasSize(2);
            assertThat(pantryRow(14L)).get().satisfies(pi -> {
                assertThat(pi.getQuantityG()).isEqualTo(100);
                assertThat(pi.getAddedAt()).isEqualTo(oatsAdded);
            });
            assertThat(pantryRow(1L)).get().satisfies(pi -> {
                assertThat(pi.getQuantityG()).isEqualTo(50);
                assertThat(pi.getAddedAt()).isEqualTo(chickenAdded);
            });
            assertThat(pantryRow(6L)).isEmpty();
        }

        assertThat(journal).extracting(PantryMovement::getReason).containsSequence(
                PantryMovement.PLAN_USED, PantryMovement.PLAN_LEFTOVER, PantryMovement.PLAN_LEFTOVER,
                PantryMovement.PLAN_USED);
        assertThat(journal.stream().mapToInt(PantryMovement::getDeltaG).sum()).isZero();
        assertThat(journal).allSatisfy(m -> assertThat(m.getPlanId()).isEqualTo(55L));
    }

    /**
     * Два тижні поспіль, як у користувача: тиждень 1 бере 20 г вівсянки з запасів і лишає 180 г, тиждень 2
     * використовує всі 180 г і лишає 180 г з нової пачки; яйця тиждень 1 лишає 60 г, тиждень 2 з'їдає їх повністю.
     */
    private MealPlan[] twoWeeks() {
        MealPlan week1 = MealPlan.builder().id(61L).user(user).startDate(LocalDate.now()).status(PlanStatus.FEASIBLE)
                .cartItems(new ArrayList<>()).build();
        week1.getCartItems().add(ShoppingCartItem.builder().id(11L).plan(week1).product(oats).packagesToBuy(1)
                .totalNeededG(320).pantryUsedG(20).leftoverG(180).totalCostUah(BigDecimal.TEN).build());
        week1.getCartItems().add(ShoppingCartItem.builder().id(12L).plan(week1).product(eggs).packagesToBuy(1)
                .totalNeededG(240).pantryUsedG(0).leftoverG(60).totalCostUah(BigDecimal.TEN).build());
        MealPlan week2 = MealPlan.builder().id(62L).user(user).startDate(LocalDate.now().plusWeeks(1))
                .status(PlanStatus.FEASIBLE).cartItems(new ArrayList<>()).build();
        week2.getCartItems().add(ShoppingCartItem.builder().id(21L).plan(week2).product(oats).packagesToBuy(1)
                .totalNeededG(480).pantryUsedG(180).leftoverG(180).totalCostUah(BigDecimal.TEN).build());
        week2.getCartItems().add(ShoppingCartItem.builder().id(22L).plan(week2).product(eggs).packagesToBuy(0)
                .totalNeededG(60).pantryUsedG(60).leftoverG(0).totalCostUah(BigDecimal.ZERO).build());
        when(mealPlanRepository.findByIdAndUserId(61L, 1L)).thenReturn(Optional.of(week1));
        when(mealPlanRepository.findByIdAndUserId(62L, 1L)).thenReturn(Optional.of(week2));
        lenient().when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(week2, week1));
        return new MealPlan[]{week1, week2};
    }

    @Test
    @DisplayName("Leftovers under 20 g are not written to the pantry; 20 g and more are; the cart keeps its leftover")
    void smallLeftoversStayOutOfPantry() {
        fakePantryStore(List.of());
        MealPlan plan = leftoverPlan();
        plan.getCartItems().removeIf(ci -> ci.getProduct().getId().equals(1L));
        plan.getCartItems().get(0).setLeftoverG(10);   // вівсянка: 10 г, як морква «на вагу» 2 × 50 г при потребі 90 г
        plan.getCartItems().get(0).setPantryUsedG(0);
        plan.getCartItems().get(1).setLeftoverG(20);   // яйця: рівно поріг
        when(mealPlanRepository.findByIdAndUserId(55L, 1L)).thenReturn(Optional.of(plan));

        mealPlanService.setPurchased(1L, 55L, true);

        assertThat(pantryRow(14L)).isEmpty();
        assertThat(pantryRow(6L)).get().extracting(PantryItem::getQuantityG).isEqualTo(20);
        assertThat(journal).extracting(PantryMovement::getDeltaG).containsExactly(20);
        assertThat(plan.getCartItems().get(0).getLeftoverG()).isEqualTo(10);

        mealPlanService.setPurchased(1L, 55L, false);
        assertThat(pantryRows).isEmpty();
    }

    @Test
    @DisplayName("Two weeks: purchase both, unmark week 2 then week 1; grams and dates come back exactly")
    void twoWeeksRevertInReverseOrder() throws InterruptedException {
        twoWeeksPurchaseAndRevert(false);
    }

    @Test
    @DisplayName("Two weeks: week 2 used week 1 leftovers, so week 1 cannot be unmarked or deleted first; "
            + "after week 2 everything comes back exactly")
    void twoWeeksRevertInForwardOrder() throws InterruptedException {
        twoWeeksPurchaseAndRevert(true);
    }

    private void twoWeeksPurchaseAndRevert(boolean forward) throws InterruptedException {
        {
            LocalDateTime oatsAdded = LocalDateTime.of(2026, 11, 1, 9, 0);
            fakePantryStore(List.of(
                    PantryItem.builder().id(100L).user(user).product(oats).quantityG(20).addedAt(oatsAdded).build()));
            twoWeeks();

            mealPlanService.setPurchased(1L, 61L, true);
            LocalDateTime week1Added = pantryRow(14L).orElseThrow().getAddedAt();
            assertThat(pantryRow(14L).orElseThrow().getQuantityG()).isEqualTo(180);
            assertThat(pantryRow(6L).orElseThrow().getQuantityG()).isEqualTo(60);
            Thread.sleep(5);
            mealPlanService.setPurchased(1L, 62L, true);
            LocalDateTime week2Added = pantryRow(14L).orElseThrow().getAddedAt();
            assertThat(week2Added).isAfter(week1Added);
            assertThat(pantryRow(14L).orElseThrow().getQuantityG()).isEqualTo(180);
            assertThat(pantryRow(6L)).isEmpty();

            if (forward) {
                // Тиждень 2 узяв залишки тижня 1 (вівсянка, яйця): зняти позначку з тижня 1 першим не можна
                for (Runnable attempt : List.<Runnable>of(
                        () -> mealPlanService.setPurchased(1L, 61L, false),
                        () -> mealPlanService.deletePlan(1L, 61L))) {
                    assertThatThrownBy(attempt::run).isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus().value()).isEqualTo(409);
                        assertThat(e.getCode()).isEqualTo(MealPlanService.ERROR_CODE_LATER_WEEK_PURCHASED);
                        assertThat(e.getMessage()).isEqualTo("Спочатку зніміть позначку з наступних тижнів");
                    });
                }
                assertThat(pantryRow(14L)).get().satisfies(pi -> {
                    assertThat(pi.getQuantityG()).isEqualTo(180);
                    assertThat(pi.getAddedAt()).isEqualTo(week2Added);
                });
                assertThat(pantryRow(6L)).isEmpty();
                mealPlanService.setPurchased(1L, 62L, false);
                mealPlanService.setPurchased(1L, 61L, false);
            } else {
                mealPlanService.setPurchased(1L, 62L, false);
                assertThat(pantryRow(14L)).get().satisfies(pi -> {
                    assertThat(pi.getQuantityG()).isEqualTo(180);
                    assertThat(pi.getAddedAt()).isEqualTo(week1Added);
                });
                assertThat(pantryRow(6L).orElseThrow().getQuantityG()).isEqualTo(60);
                mealPlanService.setPurchased(1L, 61L, false);
            }

            assertThat(pantryRows).as("order forward=%s", forward).hasSize(1);
            assertThat(pantryRow(14L)).get().satisfies(pi -> {
                assertThat(pi.getQuantityG()).isEqualTo(20);
                assertThat(pi.getAddedAt()).isEqualTo(oatsAdded);
            });
            assertThat(journal.stream().mapToInt(PantryMovement::getDeltaG).sum()).isZero();
        }
    }

    /**
     * Сценарій користувача: тиждень 07-13 куплено, його залишок ягід (170 г) потрапив у запаси, тиждень 14-20
     * складено «з запасів 170 г», потім з тижня 07-13 знято «Я купив(ла)». Кошик 14-20 має купити ягоди.
     */
    @Test
    @DisplayName("Unmarking an earlier week recalculates the next unpurchased week's cart: berries no longer from the pantry")
    void unmarkingEarlierWeekRecalculatesNextCart() {
        LocalDate monday = PlanWeek.mondayOf(LocalDate.now(PlanWeek.PLAN_ZONE));
        Product berries = Product.builder().id(50L).name("Ягідна суміш заморожена").packageSizeG(300)
                .priceUah(new BigDecimal("89.99")).caloriesPer100g(new BigDecimal("45"))
                .proteinPer100g(BigDecimal.ONE).fatPer100g(BigDecimal.ZERO).carbsPer100g(BigDecimal.TEN)
                .fiberPer100g(BigDecimal.ONE).shelfLifeCategory(ShelfLifeCategory.LONG).isPerishable(false)
                .displayUnit("г").unitWeightG(1).priceUpdatedAt(LocalDateTime.now()).build();
        Recipe smoothie = Recipe.builder().id(9L).name("Смузі").mealType(MealType.BREAKFAST)
                .prepType(PrepType.FROM_SCRATCH).cookTimeMin(5).portionWeightG(300).ingredients(new ArrayList<>()).build();
        smoothie.getIngredients().add(RecipeIngredient.builder().id(9L).recipe(smoothie).product(berries).amountG(170).build());

        fakePantryStore(List.of());
        MealPlan week1 = MealPlan.builder().id(98L).user(user).startDate(monday).status(PlanStatus.FEASIBLE)
                .cartItems(new ArrayList<>()).build();
        week1.getCartItems().add(ShoppingCartItem.builder().id(81L).plan(week1).product(berries).packagesToBuy(1)
                .totalNeededG(130).pantryUsedG(0).leftoverG(170).totalCostUah(new BigDecimal("89.99")).build());
        MealPlan week2 = MealPlan.builder().id(99L).user(user).startDate(monday.plusWeeks(1))
                .status(PlanStatus.FEASIBLE).totalCostUah(BigDecimal.ZERO).build();
        week2.getItems().add(MealPlanItem.builder().id(91L).plan(week2).dayOfWeek(1)
                .mealType(MealType.BREAKFAST).slotIndex(0).recipe(smoothie).build());
        week2.getCartItems().add(ShoppingCartItem.builder().id(92L).plan(week2).product(berries).packagesToBuy(0)
                .totalNeededG(170).pantryUsedG(170).leftoverG(0).totalCostUah(BigDecimal.ZERO).build());
        when(mealPlanRepository.findByIdAndUserId(98L, 1L)).thenReturn(Optional.of(week1));
        lenient().when(mealPlanRepository.findByIdAndUserId(99L, 1L)).thenReturn(Optional.of(week2));
        lenient().when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(week2, week1));
        lenient().when(mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(1L, PlanStatus.INFEASIBLE))
                .thenReturn(List.of(week2, week1));
        lenient().when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

        mealPlanService.setPurchased(1L, 98L, true);
        assertThat(pantryRow(50L)).get().extracting(PantryItem::getQuantityG).isEqualTo(170);
        assertThat(week2.getCartItems().get(0).getPantryUsedG()).isEqualTo(170);

        mealPlanService.setPurchased(1L, 98L, false);

        assertThat(pantryRow(50L)).isEmpty();
        MealPlanResponse reopened = mealPlanService.getPlan(1L, 99L);
        assertThat(reopened.shoppingCart()).singleElement().satisfies(line -> {
            assertThat(line.pantryUsedG()).isZero();
            assertThat(line.packagesToBuy()).isEqualTo(1);
            assertThat(line.totalCostUah()).isEqualByComparingTo("89.99");
        });
        assertThat(reopened.totalCostUah()).isEqualByComparingTo("89.99");
        assertThat(reopened.warnings()).filteredOn(w -> MealPlanService.PANTRY_RECALCULATED.equals(w.code()))
                .singleElement().extracting(w -> w.message())
                .isEqualTo("Запаси змінилися: кошик перераховано (було 0.00 ₴, стало 89.99 ₴)");
        // Страви не змінилися
        assertThat(reopened.items()).hasSize(1);

        // Позначку знову поставлено: ягоди знову «з запасів», кошик тижня 14-20 знову 0 ₴
        mealPlanService.setPurchased(1L, 98L, true);
        assertThat(week2.getCartItems().get(0).getPantryUsedG()).isEqualTo(170);
        assertThat(week2.cartTotalUah()).isEqualByComparingTo("0");
        // Куплений план не перераховується
        assertThat(week1.getCartItems().get(0).getTotalCostUah()).isEqualByComparingTo("89.99");
    }

    @Test
    @DisplayName("Generation ignores expired pantry: MEDIUM after 14 days and SHORT after 3 days; LONG never expires")
    void generateIgnoresExpiredPantry() {
        LocalDateTime now = LocalDateTime.now();
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats, eggs, chicken));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of());
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of(
                PantryItem.builder().id(1L).user(user).product(oats).quantityG(100).addedAt(now.minusYears(2)).build(),
                PantryItem.builder().id(2L).user(user).product(eggs).quantityG(120).addedAt(now.minusDays(15)).build(),
                PantryItem.builder().id(3L).user(user).product(chicken).quantityG(50).addedAt(now.minusDays(2)).build(),
                PantryItem.builder().id(4L).user(user).product(chicken).quantityG(0).addedAt(now.minusDays(9)).build()
        ));
        when(solver.solve(any())).thenReturn(new DietOptimizationResult(
                PlanStatus.INFEASIBLE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0,
                List.of(), List.of(), List.of(), null));

        mealPlanService.generatePlan(1L, null);

        ArgumentCaptor<DietOptimizationInput> input = ArgumentCaptor.forClass(DietOptimizationInput.class);
        verify(solver).solve(input.capture());
        assertThat(input.getValue().pantryGramsByProductId()).containsOnly(Map.entry(14L, 100), Map.entry(1L, 50));
    }

    @Test
    @DisplayName("Purchase writes off an expired pantry row before adding fresh leftovers; unmarking restores it")
    void purchaseWritesOffExpiredRowAndRevertRestoresIt() {
        LocalDateTime oldDate = LocalDateTime.now().minusDays(20);
        fakePantryStore(List.of(
                PantryItem.builder().id(100L).user(user).product(eggs).quantityG(30).addedAt(oldDate).build()));
        MealPlan plan = leftoverPlan();
        plan.getCartItems().removeIf(ci -> !ci.getProduct().getId().equals(6L));
        when(mealPlanRepository.findByIdAndUserId(55L, 1L)).thenReturn(Optional.of(plan));

        mealPlanService.setPurchased(1L, 55L, true);
        assertThat(pantryRow(6L)).get().satisfies(pi -> {
            assertThat(pi.getQuantityG()).isEqualTo(180);
            assertThat(pi.getAddedAt()).isAfter(oldDate.plusDays(19));
        });
        assertThat(journal).extracting(PantryMovement::getReason)
                .containsExactly(PantryMovement.EXPIRED, PantryMovement.PLAN_LEFTOVER);

        mealPlanService.setPurchased(1L, 55L, false);
        assertThat(pantryRow(6L)).get().satisfies(pi -> {
            assertThat(pi.getQuantityG()).isEqualTo(30);
            assertThat(pi.getAddedAt()).isEqualTo(oldDate);
        });
    }

    @Test
    @DisplayName("Unmarking never drives pantry below zero when the user already used the leftovers")
    void revertClampsAtZero() {
        fakePantryStore(List.of());
        MealPlan plan = leftoverPlan();
        plan.getCartItems().removeIf(ci -> !ci.getProduct().getId().equals(6L));
        when(mealPlanRepository.findByIdAndUserId(55L, 1L)).thenReturn(Optional.of(plan));

        mealPlanService.setPurchased(1L, 55L, true);
        pantryRow(6L).orElseThrow().setQuantityG(100);
        mealPlanService.setPurchased(1L, 55L, false);

        assertThat(pantryRow(6L)).isEmpty();
        assertThat(journal).extracting(PantryMovement::getDeltaG).containsExactly(180, -100);
    }

    @Test
    @DisplayName("Deleting a purchased plan reverts its pantry movements first")
    void deletePurchasedPlanRevertsPantry() {
        fakePantryStore(List.of(
                PantryItem.builder().id(100L).user(user).product(oats).quantityG(100).build()));
        MealPlan plan = leftoverPlan();
        when(mealPlanRepository.findByIdAndUserId(55L, 1L)).thenReturn(Optional.of(plan));

        mealPlanService.setPurchased(1L, 55L, true);
        mealPlanService.deletePlan(1L, 55L);

        assertThat(pantryRows).singleElement().satisfies(pi -> {
            assertThat(pi.getProduct().getId()).isEqualTo(14L);
            assertThat(pi.getQuantityG()).isEqualTo(100);
        });
        verify(mealPlanRepository).delete(plan);
    }

    @Test
    @DisplayName("ProfileService rejects weekly budgets outside 100..50000 UAH and PantryService clears all pantry items")
    void shouldValidateProfileBudgetBoundsAndClearPantry() {
        ProfileService profileService = new ProfileService(profileRepository, userRepository);
        ProfileRequest tooLow = new ProfileRequest(
                2000, 100, 160, 50, 80, 150, 260,
                new BigDecimal("5.00"), 30, 3,
                EnumSet.of(PrepType.FROM_SCRATCH), Set.of(),
                3, 3, 3, 3
        );
        ProfileRequest tooHigh = new ProfileRequest(
                2000, 100, 160, 50, 80, 150, 260,
                new BigDecimal("60000.00"), 30, 3,
                EnumSet.of(PrepType.FROM_SCRATCH), Set.of(),
                3, 3, 3, 3
        );

        assertThatThrownBy(() -> profileService.updateProfile(1L, tooLow))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("100");
        assertThatThrownBy(() -> profileService.updateProfile(1L, tooHigh))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("50 000");

        PantryService pantryService = new PantryService(pantryItemRepository, productRepository, userRepository, pantryMovementRepository);
        pantryService.clearPantry(1L);
        verify(pantryItemRepository).deleteByUserId(1L);
    }

    // ---------- Оновлення цін: підбір пропозицій і автоперерахунок ----------

    /** План: вівсянка щодня (7 × 100 г = 700 г), у кошику 1 упаковка каталогу 800 г за 39.90 ₴. */
    private MealPlan oatsPlan() {
        MealPlan plan = MealPlan.builder()
                .id(20L).user(user).startDate(PlanWeek.resolveStart(LocalDate.now(), LocalDate.now()))
                .status(PlanStatus.FEASIBLE).totalCostUah(new BigDecimal("39.90"))
                .budgetLimitUah(profile.getMaxWeeklyBudgetUah())
                .build();
        for (int d = 1; d <= 7; d++) {
            plan.getItems().add(MealPlanItem.builder().id(100L + d).plan(plan).dayOfWeek(d)
                    .mealType(MealType.BREAKFAST).slotIndex(0).recipe(breakfastRecipe).build());
        }
        plan.getCartItems().add(ShoppingCartItem.builder().id(30L).plan(plan).product(oats)
                .packagesToBuy(1).totalNeededG(700).pantryUsedG(0).leftoverG(100)
                .totalCostUah(new BigDecimal("39.90")).isPriceStale(false).build());
        return plan;
    }

    @Test
    @DisplayName("Week total has one source: the cart rows; «Підсумок», «Кошик» and history show the same sum")
    void weekTotalIsTheSumOfCartRows() {
        // Розбіжність як у звіті: збережено 1956.23 ₴, а рядки кошика дають 1962.03 ₴
        MealPlan plan = oatsPlan();
        plan.setTotalCostUah(new BigDecimal("1956.23"));
        plan.getCartItems().get(0).setTotalCostUah(new BigDecimal("1900.00"));
        plan.getCartItems().add(ShoppingCartItem.builder().id(31L).plan(plan).product(oats)
                .packagesToBuy(1).totalNeededG(0).pantryUsedG(0).leftoverG(0)
                .totalCostUah(new BigDecimal("62.03")).isPriceStale(false).build());
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(1L, PlanStatus.INFEASIBLE))
                .thenReturn(List.of(plan));
        lenient().when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

        MealPlanResponse response = mealPlanService.getPlan(1L, 20L);
        BigDecimal rows = response.shoppingCart().stream().map(ShoppingCartItemResponse::totalCostUah)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(response.totalCostUah()).isEqualByComparingTo("1962.03").isEqualByComparingTo(rows);
        assertThat(mealPlanService.listPlans(1L)).singleElement()
                .extracting(MealPlanSummaryResponse::totalCostUah).satisfies(t -> assertThat(t).isEqualByComparingTo("1962.03"));
        // Збережене значення вирівнюється за рядками
        plan.syncTotalWithCart();
        assertThat(plan.getTotalCostUah()).isEqualByComparingTo("1962.03");
    }

    private ProductOffer oatsOffer(long id, String title, int size, String price) {
        return ProductOffer.builder().id(id).product(oats).silpoExternalId(id).title(title)
                .packageSizeG(size).priceUah(new BigDecimal(price)).isAvailable(true)
                .priceUpdatedAt(LocalDateTime.now()).build();
    }

    @Test
    @DisplayName("Refresh: offers are re-selected for the same needs, menu stays, package changes are listed")
    void refreshReselectsPackagesWithoutChangingMenu() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(1, false, "ok"));
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any()))
                .thenReturn(List.of(oatsOffer(501L, "Пластівці вівсяні Х 400 г", 400, "15.00")));

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.replanProposed()).isFalse();
        assertThat(r.replanProposal()).isNull();
        assertThat(r.purchased()).isFalse();
        assertThat(r.newTotalCostUah()).isEqualByComparingTo("30.00");
        assertThat(r.packageChanges()).containsExactly("Вівсяні пластівці: 800 г × 1 → 400 г × 2");
        assertThat(r.shoppingCart()).hasSize(1);
        var line = r.shoppingCart().get(0);
        assertThat(line.purchasedG()).isEqualTo(800);
        assertThat(line.leftoverG()).isEqualTo(100);
        assertThat(line.offers()).hasSize(1);
        assertThat(line.offers().get(0).title()).isEqualTo("Пластівці вівсяні Х 400 г");
        assertThat(line.offers().get(0).packagesToBuy()).isEqualTo(2);
        assertThat(line.offers().get(0).isCatalogFallback()).isFalse();
        // Меню не змінено, решатель не викликався
        assertThat(plan.getItems()).allMatch(i -> i.getRecipe() == breakfastRecipe);
        assertThat(plan.getCartItems().get(0).getOfferLines()).hasSize(1);
        verify(solver, never()).solve(any());
        verify(mealPlanRepository).save(plan);
        // «Підсумок» і кошик показують одну суму: план = Σ рядків кошика = Σ упаковок пропозицій
        assertThat(plan.getTotalCostUah()).isEqualByComparingTo(r.newTotalCostUah());
        assertThat(r.shoppingCart().stream().map(ShoppingCartItemResponse::totalCostUah)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(r.newTotalCostUah());
        assertThat(r.shoppingCart().stream().flatMap(i -> i.offers().stream())
                .map(CartOfferLineResponse::totalCostUah)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(r.newTotalCostUah());
    }

    @Test
    @DisplayName("Refresh of the cheapest week taken over budget: prices only, no re-plan proposal, raise the budget instead")
    void refreshOfPlanTakenOverBudgetSuggestsBudgetNotReplan() {
        MealPlan plan = oatsPlan();
        plan.setAcceptedOverBudget(true);
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(1, false, "ok"));
        // 2 × 400 г по 950 ₴ = 1900 ₴ > бюджету 1800 ₴
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any()))
                .thenReturn(List.of(oatsOffer(501L, "Пластівці вівсяні Х 400 г", 400, "950.00")));

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.replanProposed()).isFalse();
        assertThat(r.replanProposal()).isNull();
        assertThat(r.exceedsBudget()).isTrue();
        assertThat(r.newTotalCostUah()).isEqualByComparingTo("1900.00");
        // 1900 × 1,15 = 2185 → 2200
        assertThat(r.suggestedBudgetUah()).isEqualByComparingTo("2200");
        assertThat(r.warning()).contains("найдешевший тиждень тепер коштує 1900.00 ₴").contains("до 2200 ₴");
        assertThat(plan.getTotalCostUah()).isEqualByComparingTo("1900.00");
        assertThat(plan.getWarningsJson()).contains("BUDGET_EXCEEDED");
        verify(solver, never()).solve(any());
    }

    @Test
    @DisplayName("No store offer: the line is the catalog price, marked as catalog fallback and without a Silpo link")
    void catalogFallbackLineIsMarked() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(0, false, "ok"));
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any())).thenReturn(List.of());

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.shoppingCart()).singleElement().satisfies(line -> assertThat(line.offers()).singleElement()
                .satisfies(o -> {
                    assertThat(o.isCatalogFallback()).isTrue();
                    assertThat(o.offerId()).isNull();
                    assertThat(o.productUrl()).isNull();
                    assertThat(o.title()).isEqualTo("Вівсяні пластівці");
                }));
    }

    @Test
    @DisplayName("Silpo on, product not found in the store: an old catalog price is an estimate, not «stale», after refresh")
    void catalogFallbackIsNotStaleWhenSilpoIsOn() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.isEnabled()).thenReturn(true);
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(0, false, "ok"));
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any())).thenReturn(List.of());
        lenient().when(priceProvider.isPriceStale(any())).thenReturn(true);

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.shoppingCart()).singleElement().satisfies(line -> {
            assertThat(line.isPriceStale()).isFalse();
            assertThat(line.offers()).singleElement().satisfies(o -> {
                assertThat(o.isCatalogFallback()).isTrue();
                assertThat(o.isPriceStale()).isFalse();
            });
        });
        assertThat(plan.getWarningsJson()).doesNotContain("STALE_PRICE");
    }

    @Test
    @DisplayName("Silpo off: the catalog is the only price source, so an old catalog price stays «stale»")
    void catalogFallbackIsStaleWhenSilpoIsOff() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.isEnabled()).thenReturn(false);
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(0, true, "off"));
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any())).thenReturn(List.of());
        when(priceProvider.isPriceStale(any())).thenReturn(true);

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.shoppingCart()).singleElement().satisfies(line -> assertThat(line.isPriceStale()).isTrue());
        assertThat(plan.getWarningsJson()).contains("STALE_PRICE");
    }

    @Test
    @DisplayName("Refresh: prices above budget -> no silent re-plan, a proposal with numbers is returned")
    void refreshOverBudgetProposesReplan() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(1, false, "ok"));
        // Ціна зросла: 2 × 400 г по 950 ₴ = 1900 ₴ > бюджету 1800 ₴
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any()))
                .thenReturn(List.of(oatsOffer(501L, "Пластівці вівсяні Х 400 г", 400, "950.00")));

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.replanProposed()).isTrue();
        assertThat(r.suggestedBudgetUah()).isNull();
        assertThat(r.replanProposal())
                .contains("було 39.90 ₴, стало 1900.00 ₴")
                .contains("ліміт 1800.00 ₴")
                .contains("Вівсяні пластівці +")
                .contains("Перерахувати меню тижня в межах бюджету?")
                .contains("Ручні заміни страв буде скинуто");
        assertThat(r.planId()).isEqualTo(20L);
        assertThat(r.exceedsBudget()).isTrue();
        assertThat(r.newTotalCostUah()).isEqualByComparingTo("1900.00");
        assertThat(r.warning()).contains("понад бюджет 1800.00 ₴");
        assertThat(plan.getWarningsJson()).contains("BUDGET_EXCEEDED");
        // Меню не змінено: решатель не викликався, план не видалявся
        assertThat(plan.getItems()).allMatch(i -> i.getRecipe() == breakfastRecipe);
        verify(solver, never()).solve(any());
        verify(mealPlanRepository, never()).deleteAll(any());
        verify(offerSyncService, times(1)).syncOffers(any());
        assertThat(r.unchanged()).isFalse();

        // Повторне «Оновити ціни» без змін: було = стало, діалог не потрібен, банер з «Перерахувати» лишається
        RefreshPricesResponse again = mealPlanService.refreshCartPrices(1L, 20L);
        assertThat(again.unchanged()).isTrue();
        assertThat(again.replanProposed()).isTrue();
        assertThat(again.exceedsBudget()).isTrue();
        assertThat(again.warning()).isEqualTo("Ціни не змінилися: кошик 1900.00 ₴, понад бюджет 1800.00 ₴ на 100.00 ₴.");
    }

    @Test
    @DisplayName("Refresh over budget lists the biggest changes by size with their sign, price drops included")
    void refreshListsBiggestChangesWithSign() {
        MealPlan plan = oatsPlan();
        plan.getCartItems().get(0).setTotalCostUah(new BigDecimal("1930.00"));
        plan.getCartItems().add(ShoppingCartItem.builder().id(31L).plan(plan).product(eggs)
                .packagesToBuy(1).totalNeededG(0).pantryUsedG(0).leftoverG(0)
                .totalCostUah(new BigDecimal("40.00")).isPriceStale(false).build());
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(1, false, "ok"));
        // Вівсянка 1930 → 1900 (-30), яйця 40 → 0 (потреба 0): обидві зміни зі знаком мінус
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any()))
                .thenReturn(List.of(oatsOffer(501L, "Пластівці вівсяні Х 400 г", 400, "950.00")));

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.warning()).contains("Найбільші зміни: Яйця курячі С1 -40.00 ₴, Вівсяні пластівці -30.00 ₴.")
                .doesNotContain("подорожчали");
        assertThat(r.replanProposal()).contains("найбільші зміни: Яйця курячі С1 -40.00 ₴");
    }

    @Test
    @DisplayName("Replan after the user said «Так»: the same week is regenerated once")
    void replanWeekRegeneratesSameWeek() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(List.of(oats));
        when(recipeRepository.findAllWithIngredients()).thenReturn(List.of(breakfastRecipe));
        when(pantryItemRepository.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of());
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(plan));
        List<SelectedMeal> meals = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            meals.add(new SelectedMeal(d, MealType.BREAKFAST, 0, 1L, Map.of()));
        }
        when(solver.solve(any())).thenReturn(new DietOptimizationResult(
                PlanStatus.FEASIBLE, new BigDecimal("1500.00"), new BigDecimal("331.00"), new BigDecimal("12.30"),
                new BigDecimal("6.20"), new BigDecimal("61.80"), new BigDecimal("10.60"), new BigDecimal("28"),
                new BigDecimal("303.00"), 70, meals,
                List.of(new CartLine(14L, 1, 700, 0, 100, new BigDecimal("1500.00"), false, false, ShelfLifeCategory.LONG)),
                List.of(), null));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> {
            MealPlan p = inv.getArgument(0);
            p.setId(21L);
            return p;
        });

        MealPlanResponse r = mealPlanService.replanWeek(1L, 20L);

        assertThat(r.id()).isEqualTo(21L);
        assertThat(r.startDate()).isEqualTo(plan.getStartDate());
        assertThat(r.totalCostUah()).isEqualByComparingTo("1500.00");
        verify(mealPlanRepository).deleteAll(List.of(plan));
        verify(solver, times(1)).solve(any());
    }

    @Test
    @DisplayName("Replan of a purchased plan is refused with 409 and the solver is not called")
    void replanWeekRefusesPurchasedPlan() {
        MealPlan plan = oatsPlan();
        plan.setPurchasedAt(LocalDateTime.now());
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));

        assertThatThrownBy(() -> mealPlanService.replanWeek(1L, 20L))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo(MealPlanService.ERROR_CODE_PLAN_PURCHASED);
                    assertThat(e.getMessage()).isEqualTo("Зніміть позначку «Я купив(ла)», щоб змінити меню");
                });
        verify(solver, never()).solve(any());
        verify(mealPlanRepository, never()).deleteAll(any());
    }

    @Test
    @DisplayName("Refresh of a purchased plan keeps the paid total in the cart; today's prices only per line and in the message")
    void refreshPurchasedPlanUpdatesDisplayedPricesOnly() {
        MealPlan plan = oatsPlan();
        plan.setPurchasedAt(LocalDateTime.now().minusDays(1));
        ProductOffer bought = oatsOffer(501L, "Пластівці вівсяні Х 800 г", 800, "45.50");
        ShoppingCartItem cartItem = plan.getCartItems().get(0);
        cartItem.getOfferLines().add(ShoppingCartOfferLine.builder().id(40L).cartItem(cartItem).offer(bought)
                .title("Пластівці вівсяні Х 800 г").packageSizeG(800).unitPriceUah(new BigDecimal("39.90"))
                .packagesToBuy(1).totalCostUah(new BigDecimal("39.90")).build());
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(offerSyncService.syncOffers(any())).thenReturn(new OfferSyncResult(1, false, "ok"));
        // Сьогодні той самий товар дорожчий, а дешевша пачка 400 г, яку підбір узяв би, ігнорується
        when(productOfferRepository.findByProductIdInAndIsAvailableTrue(any()))
                .thenReturn(List.of(bought, oatsOffer(502L, "Пластівці вівсяні Y 400 г", 400, "5.00")));

        RefreshPricesResponse r = mealPlanService.refreshCartPrices(1L, 20L);

        assertThat(r.purchased()).isTrue();
        assertThat(r.replanProposed()).isFalse();
        assertThat(r.packageChanges()).isEmpty();
        assertThat(r.previousTotalCostUah()).isEqualByComparingTo("39.90");
        assertThat(r.newTotalCostUah()).isEqualByComparingTo("45.50");
        // Сьогоднішня сума тих самих упаковок: лише в повідомленні
        assertThat(r.warning()).contains("сума покупки 39.90 ₴").contains("сьогодні коштували б 45.50 ₴").contains("+5.60 ₴");
        var line = r.shoppingCart().get(0);
        assertThat(line.offers()).hasSize(1);
        assertThat(line.offers().get(0).offerId()).isEqualTo(501L);
        assertThat(line.offers().get(0).packagesToBuy()).isEqualTo(1);
        // Рядок кошика й «Разом до сплати» = ціни покупки; сьогоднішня ціна: окремим полем
        assertThat(line.offers().get(0).unitPriceUah()).isEqualByComparingTo("39.90");
        assertThat(line.offers().get(0).currentPriceUah()).isEqualByComparingTo("45.50");
        assertThat(line.totalCostUah()).isEqualByComparingTo("39.90");
        assertThat(r.shoppingCart().stream().map(ShoppingCartItemResponse::totalCostUah)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(r.previousTotalCostUah());
        // У БД нічого не змінилося
        assertThat(plan.getTotalCostUah()).isEqualByComparingTo("39.90");
        assertThat(cartItem.getOfferLines()).hasSize(1);
        assertThat(cartItem.getOfferLines().get(0).getUnitPriceUah()).isEqualByComparingTo("39.90");
        assertThat(plan.getWarningsJson()).isNull();
        verify(mealPlanRepository, never()).save(any());
        verify(solver, never()).solve(any());
    }

    @Test
    @DisplayName("«Я купив(ла)» sets and clears purchased_at and is returned in the plan")
    void setPurchasedTogglesMark() {
        MealPlan plan = oatsPlan();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));

        MealPlanResponse marked = mealPlanService.setPurchased(1L, 20L, true);
        assertThat(plan.getPurchasedAt()).isNotNull();
        assertThat(marked.purchasedAt()).isEqualTo(plan.getPurchasedAt());

        MealPlanResponse cleared = mealPlanService.setPurchased(1L, 20L, false);
        assertThat(plan.getPurchasedAt()).isNull();
        assertThat(cleared.purchasedAt()).isNull();
        verify(mealPlanRepository, times(2)).save(plan);
    }

    @Test
    @DisplayName("«Згенерувати» for a week marked purchased is refused until the mark is removed")
    void generateRefusesPurchasedWeek() {
        MealPlan plan = oatsPlan();
        plan.setPurchasedAt(LocalDateTime.now());
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(plan));

        assertThatThrownBy(() -> mealPlanService.generatePlan(1L, plan.getStartDate()))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo(MealPlanService.ERROR_CODE_PLAN_PURCHASED);
                    assertThat(e.getMessage()).isEqualTo("Зніміть позначку «Я купив(ла)», щоб змінити меню");
                    assertThat(e.getExtra()).containsEntry("planId", 20L);
                });
        // Рішення не запускалося, план не видалено
        verify(solver, never()).solve(any());
        verify(offerSyncService, never()).syncOffers(any());
        verify(mealPlanRepository, never()).deleteAll(any());
        assertThat(plan.getPurchasedAt()).isNotNull();
    }

    @Test
    @DisplayName("Dish swap preview and confirm of a purchased plan are refused with 409 PLAN_PURCHASED")
    void swapRefusedForPurchasedPlan() {
        MealPlan plan = oatsPlan();
        plan.setPurchasedAt(LocalDateTime.now());
        Long itemId = plan.getItems().get(0).getId();
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));

        for (var call : List.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(
                () -> mealPlanService.previewSwap(1L, 20L, itemId, 1L),
                () -> mealPlanService.confirmSwap(1L, 20L, itemId, 1L))) {
            assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> {
                assertThat(e.getStatus().value()).isEqualTo(409);
                assertThat(e.getCode()).isEqualTo(MealPlanService.ERROR_CODE_PLAN_PURCHASED);
                assertThat(e.getMessage()).isEqualTo("Зніміть позначку «Я купив(ла)», щоб змінити меню");
            });
        }
        verify(mealPlanItemRepository, never()).findByIdAndPlanId(any(), any());
        verify(mealPlanRepository, never()).save(any());
    }

    /** День 1: «Курка з рисом» (обід, 45 хв), дні 2-7: «Вівсянка»; пріоритет різноманітності 5 → ліміт 2. */
    private MealPlan mixedPlan(Recipe chickenRecipe) {
        MealPlan plan = oatsPlan();
        plan.getItems().get(0).setRecipe(chickenRecipe);
        return plan;
    }

    private Recipe chickenRecipe() {
        Recipe r = Recipe.builder()
                .id(2L).name("Курка з рисом").mealType(MealType.BREAKFAST).prepType(PrepType.FROM_SCRATCH)
                .cookTimeMin(45).portionWeightG(300).tagsRaw("")
                .ingredients(new ArrayList<>())
                .build();
        r.getIngredients().add(RecipeIngredient.builder().id(2L).recipe(r).product(chicken).amountG(300).build());
        return r;
    }

    @Test
    @DisplayName("Swap preview lists violations: day kcal outside ±8 %, cook time over the limit, repeats over the limit")
    void swapPreviewListsViolations() {
        profile.setPriorityVariety(5);
        Recipe chickenRecipe = chickenRecipe();
        MealPlan plan = mixedPlan(chickenRecipe);
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(mealPlanItemRepository.findByIdAndPlanId(102L, 20L)).thenReturn(Optional.of(plan.getItems().get(1)));
        when(recipeRepository.findByIdWithIngredients(1L)).thenReturn(Optional.of(breakfastRecipe));
        when(recipeRepository.findByIdWithIngredients(2L)).thenReturn(Optional.of(chickenRecipe));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

        // День 2: «Вівсянка» → «Курка з рисом»: 45 хв при ліміті 30, 339 ккал при цілі 2000
        var toChicken = mealPlanService.previewSwap(1L, 20L, 102L, 2L);
        assertThat(toChicken.violations()).extracting(w -> w.code())
                .containsExactly("CALORIES_DAY_OUT_OF_RANGE", "COOK_TIME_EXCEEDED");
        assertThat(toChicken.violations().get(1).message())
                .isEqualTo("День 2: час готування 45 хв перевищує ліміт 30 хв/день на 15 хв.");

        // День 1: «Курка з рисом» → «Вівсянка»: вівсянка буде 7 разів при ліміті 2
        when(mealPlanItemRepository.findByIdAndPlanId(101L, 20L)).thenReturn(Optional.of(plan.getItems().get(0)));
        var toOats = mealPlanService.previewSwap(1L, 20L, 101L, 1L);
        assertThat(toOats.violations()).extracting(w -> w.message())
                .contains("Страва «Вівсянка» буде 7 разів на тиждень, ліміт 2.");
    }

    @Test
    @DisplayName("Confirmed swap: summary gets VARIETY_EXCEEDED and CALORIES_OUT_OF_RANGE warnings")
    void confirmSwapAddsSummaryWarnings() {
        profile.setPriorityVariety(5);
        Recipe chickenRecipe = chickenRecipe();
        MealPlan plan = mixedPlan(chickenRecipe);
        when(mealPlanRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(plan));
        when(mealPlanItemRepository.findByIdAndPlanId(101L, 20L)).thenReturn(Optional.of(plan.getItems().get(0)));
        when(recipeRepository.findByIdWithIngredients(1L)).thenReturn(Optional.of(breakfastRecipe));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = mealPlanService.confirmSwap(1L, 20L, 101L, 1L);

        assertThat(response.warnings()).extracting(w -> w.code())
                .contains("VARIETY_EXCEEDED", "CALORIES_OUT_OF_RANGE");
        assertThat(response.warnings()).extracting(w -> w.message())
                .contains("Після замін страва «Вівсянка» буде 7 разів на тиждень, ліміт 2.");
    }
}
