# SPEC: Diet & Grocery Basket Optimizer (Backend)

## 1. Overview & Architecture
Monolithic REST API backend in `diet-optimizer-backend/` for a mobile app that generates a 7-day meal plan and an optimized grocery shopping cart based on user nutrition targets, weekly budget, packaging sizes, and home pantry items.

**Keep it simple and pragmatic:** clean layered architecture (`controller` -> `service` -> `repository`), minimal boilerplate, zero overengineering.

## 2. Tech Stack
- **Language & Framework:** Java 21, Spring Boot 3.4+ (Gradle Groovy DSL)
- **Database:** PostgreSQL 16 + Spring Data JPA + Flyway migrations
- **Optimization Engine:** Google OR-Tools (`com.google.ortools:ortools-java`) using **CP-SAT Solver**
- **Auth:** Spring Security + stateless JWT (email + password, min 8 chars with letters & digits). No Google OAuth or admin UI required for MVP.
- **API Docs:** Springdoc OpenAPI (Swagger UI at `/swagger-ui.html`)
- **Deployment:** `Dockerfile` + `docker-compose.yml` (PostgreSQL + Backend)

## 3. Database Schema (Flyway `V1__init.sql`)
1. `users`: `id`, `email` (unique), `password_hash`, `role` (`USER`/`ADMIN`), `created_at`
2. `nutrition_profiles`: `id`, `user_id`, `target_calories`, `min_protein`, `max_protein`, `min_fat`, `max_fat`, `min_carbs`, `max_carbs`, `max_weekly_budget_uah`, `max_cook_time_min`, `meals_per_day` (3..5), `allowed_prep_types` (text/array: `READY_MADE`, `SEMI_FINISHED`, `FROM_SCRATCH`), `excluded_product_ids` (text/array), `priority_cost` (1..5), `priority_macros` (1..5), `priority_time` (1..5), `priority_variety` (1..5)
3. `products`: `id`, `name`, `package_size_g` (int), `price_uah` (numeric(10,2)), `calories_per_100g`, `protein_per_100g`, `fat_per_100g`, `carbs_per_100g`, `price_updated_at` (timestamp), `source` (`SILPO_SNAPSHOT`)
4. `pantry_items`: `id`, `user_id`, `product_id`, `quantity_g` (int)
5. `recipes`: `id`, `name`, `meal_type` (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`), `prep_type` (`READY_MADE`, `SEMI_FINISHED`, `FROM_SCRATCH`), `cook_time_min` (int), `portion_weight_g` (int), `tags` (e.g. `HIGH_PROTEIN`, `VEGETARIAN`, `GLUTEN_FREE`, `LACTOSE_FREE`)
6. `recipe_ingredients`: `id`, `recipe_id`, `product_id`, `amount_g` (int)
7. `meal_plans`: `id`, `user_id`, `start_date`, `total_cost_uah`, `avg_calories`, `avg_protein`, `avg_fat`, `avg_carbs`, `total_cook_time_min`, `status` (`FEASIBLE`, `INFEASIBLE`), `warnings_json`, `created_at`
8. `meal_plan_items`: `id`, `plan_id`, `day_of_week` (1..7), `meal_type`, `recipe_id`
9. `shopping_cart_items`: `id`, `plan_id`, `product_id`, `packages_to_buy` (int), `total_needed_g` (int), `pantry_used_g` (int), `leftover_g` (int), `total_cost_uah`, `is_price_stale` (boolean)

## 4. Seed Data (Flyway `V2__seed_data.sql`)
- Add **35–40 realistic Ukrainian supermarket products** (Silpo-like prices in UAH, realistic package sizes in grams, accurate K/P/F/C per 100g). Set `price_updated_at` to 10 days ago for 3 products so stale-price warnings can be demonstrated.
- Add **30 realistic Ukrainian recipes** distributed across `BREAKFAST`, `LUNCH`, `DINNER`, `SNACK` and across `READY_MADE`, `SEMI_FINISHED`, `FROM_SCRATCH`, actively reusing the same core products (chicken fillet, buckwheat, oats, eggs, Greek yogurt, broccoli, rice, turkey, potatoes, etc.).

## 5. Mathematical Optimization Model (Google OR-Tools CP-SAT)
Remember: **CP-SAT works strictly with integers (`long`)**. Scale prices to kopiyky (`price_uah * 100`) and macros/grams to integers.

### Pre-filtering (Hard):
Before building the model, exclude recipes that:
- contain any product from `excluded_product_ids` (allergens/exclusions are strict hard constraints);
- have a `prep_type` not in `allowed_prep_types`.

### Decision Variables:
- `x[d][s][r]` in `{0, 1}`: recipe `r` chosen for day `d` (`0..6`), meal slot `s` (`0..meals_per_day-1`).
    - Slot mapping: 3 meals = `[BREAKFAST, LUNCH, DINNER]`; 4 meals = `[BREAKFAST, LUNCH, SNACK, DINNER]`; 5 meals = `[BREAKFAST, SNACK, LUNCH, SNACK, DINNER]`.
- `p[i]` in `[0..50]`: integer number of packages of product `i` to buy.

### Hard Constraints:
1. **One recipe per slot:** For each `(d, s)`, `sum_r(x[d][s][r]) == 1` (only recipes matching the slot's `meal_type`).
2. **Packaging & Pantry:** For each product `i`:
   `p[i] * package_size_g[i] + pantry_g[i] >= sum_{d,s,r}(x[d][s][r] * amount_g[r][i])`
3. **Weekly Budget:**
   `sum_i(p[i] * price_kop[i]) <= max_weekly_budget_uah * 100`

### Objective Function (Minimize weighted sum of normalized penalties using user priorities 1..5):
- **Cost (`priority_cost`):** minimize total cart cost `sum_i(p[i] * price_kop[i])`.
- **Calories & Macros (`priority_macros`):** penalize daily deviation from `target_calories` and any violation outside `[min_protein..max_protein]`, `[min_fat..max_fat]`, `[min_carbs..max_carbs]`.
- **Cook time (`priority_time`):** heavily penalize recipes where `cook_time_min > max_cook_time_min` (and gently minimize total cook time). If a dish still exceeds `max_cook_time_min`, add a warning entry to `warnings_json`.
- **Variety (`priority_variety`):** penalize repeating the same recipe more than twice per week.

### Time Limit & Infeasibility Diagnosis:
- Set solver time limit to **15 seconds** (requirement is <= 30s).
- **If `INFEASIBLE`:** Run a second fast solve **without the budget hard constraint**, minimizing ONLY total cart cost. Return a structured `INFEASIBLE` response containing:
    - primary reason (e.g., budget too low, estimated minimum budget in UAH);
    - secondary factors (strict cook time / excluded ingredients);
    - actionable suggestions (e.g., increase budget to ~X UAH, allow semi-finished/ready-made food).

## 6. Price Provider Abstraction (Silpo MCP Fallback)
Create a `PriceProvider` interface (`refreshPrices(List<Product> products)`).
Implement `LocalSnapshotPriceProvider` as the active bean: simulates fetching live prices from Silpo MCP, updates `price_updated_at` (with optional small realistic price delta), and supports graceful fallback to the local DB snapshot with `is_price_stale = true` if a product price is older than 7 days.

## 7. Core REST Endpoints
- `POST /api/auth/register`, `POST /api/auth/login`
- `GET /api/profile`, `PUT /api/profile`
- `GET /api/pantry`, `PUT /api/pantry`
- `GET /api/products`, `GET /api/recipes`
- `POST /api/plans/generate` — runs CP-SAT solver, saves plan & cart if feasible, or returns infeasibility diagnostics
- `GET /api/plans`, `GET /api/plans/{id}`, `DELETE /api/plans/{id}`
- `POST /api/plans/{id}/items/{itemId}/swap-preview` — accepts `{ "newRecipeId": ... }`, calculates delta in daily K/P/F/C and weekly cart cost/leftovers WITHOUT saving
- `PUT /api/plans/{id}/items/{itemId}` — confirms meal swap, updates plan & recalculates cart packages/cost/leftovers
- `POST /api/plans/{id}/cart/refresh-prices` — calls `PriceProvider`, recalculates cart total, returns warning if new total exceeds budget