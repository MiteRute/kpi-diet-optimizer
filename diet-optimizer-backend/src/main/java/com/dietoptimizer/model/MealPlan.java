package com.dietoptimizer.model;

import com.dietoptimizer.model.enums.PlanStatus;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "meal_plans")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MealPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "total_cost_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalCostUah;

    @Column(name = "avg_calories", nullable = false, precision = 8, scale = 2)
    private BigDecimal avgCalories;

    @Column(name = "avg_protein", nullable = false, precision = 7, scale = 2)
    private BigDecimal avgProtein;

    @Column(name = "avg_fat", nullable = false, precision = 7, scale = 2)
    private BigDecimal avgFat;

    @Column(name = "avg_carbs", nullable = false, precision = 7, scale = 2)
    private BigDecimal avgCarbs;

    @Column(name = "total_cook_time_min", nullable = false)
    private Integer totalCookTimeMin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlanStatus status;

    @Column(name = "warnings_json", columnDefinition = "TEXT")
    private String warningsJson;

    // Колонка leftovers_carried_over лишається в БД (стовпці не видаляємо), але код її не використовує:
    // перенесення залишків тепер робить позначка «Я купив(ла)» через журнал pantry_movements.

    @Column(name = "budget_limit_uah", precision = 10, scale = 2)
    private BigDecimal budgetLimitUah;

    /** Коли користувач позначив кошик як куплений (null: ще не куплено). */
    @Column(name = "purchased_at")
    private LocalDateTime purchasedAt;

    /** Користувач свідомо взяв найдешевший тиждень понад бюджет (V25): «Оновити ціни» не пропонує перерахунок. */
    @Column(name = "accepted_over_budget", nullable = false)
    @Builder.Default
    private boolean acceptedOverBudget = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @OneToMany(mappedBy = "plan", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("dayOfWeek ASC, slotIndex ASC")
    @Builder.Default
    private List<MealPlanItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "plan", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<ShoppingCartItem> cartItems = new ArrayList<>();

    /**
     * Вартість тижня: одне джерело для «Підсумку», «Кошика», історії й перевірки бюджету. Це сума рядків
     * кошика (кожен рядок: сума його упаковок); без рядків (старі або порожні плани): збережене значення.
     */
    public BigDecimal cartTotalUah() {
        if (cartItems == null || cartItems.isEmpty()) {
            return totalCostUah != null ? totalCostUah : BigDecimal.ZERO;
        }
        return cartItems.stream()
                .map(c -> c.getTotalCostUah() != null ? c.getTotalCostUah() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** Записує в план вартість, рівну сумі рядків кошика. */
    public void syncTotalWithCart() {
        totalCostUah = cartTotalUah();
    }
}
