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
7. `meal_plans`: `id`, `user_id`, `start_date`, `total_cost_uah`, `avg_calories`, `avg_protein`, `avg_fat`, `avg_carbs`, `total_cook_time_min`, `status` (`FEASIBLE`, `INFEASIBLE`), `warnings_json`, `created_at`, `purchased_at` (`V20`, nullable: the «Я купив(ла)» mark)
8. `meal_plan_items`: `id`, `plan_id`, `day_of_week` (1..7), `meal_type`, `recipe_id`
9. `shopping_cart_items`: `id`, `plan_id`, `product_id`, `packages_to_buy` (int), `total_needed_g` (int), `pantry_used_g` (int), `leftover_g` (int), `total_cost_uah`, `is_price_stale` (boolean)
10. `product_offers` (`V15__product_offers.sql`): real store offers of a product (= recipe ingredient), up to `app.silpo.offers-per-product` (5) per product: `id`, `product_id` (FK, `ON DELETE CASCADE`), `silpo_external_id`, `title`, `package_size_g` (for weighted goods — the product step), `price_uah`, `old_price_uah` (price before a promo, if Silpo returns it), `is_weighted`, `is_available`, `source` (`SILPO_MCP`), `price_updated_at`, `slug` (`V21`: product page `https://silpo.ua/product/<slug>`), `stock` (`V21`, numeric: units for packaged goods, kg for weighted, as Silpo reports for the cart's store; `NULL` = not reported → no limit); `UNIQUE (product_id, silpo_external_id)`, index on `product_id`. Offers missing from a new Silpo answer are marked `is_available = false`, never deleted. `products.package_size_g / price_uah` stay as the **catalog fallback offer** (used when a product has no available offers) and as the anchor of the ×4 price sanity check.
11. `shopping_cart_offer_lines` (`V15`): bought offers inside a cart row (one cart row per product, a list of offer lines): `id`, `cart_item_id` (FK, `ON DELETE CASCADE`), `offer_id` (FK, `ON DELETE SET NULL`; `NULL` for the catalog fallback), snapshot `title`, `package_size_g`, `unit_price_uah`, `old_price_uah`, `is_weighted`, `packages_to_buy` (`CHECK >= 0`), `total_cost_uah`, `is_price_stale`. `shopping_cart_items.packages_to_buy` is the sum over its lines. Old plans without lines are shown as one catalog-package line.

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
- `q[i][o]` in `[0 .. min(max(1, ceil(maxNeed_i / size_o) + 1), stock_o)]`: number of packages of offer `o` of product `i`; `stock_o` (packages) = `floor(stock)` for packaged goods, `floor(stock_kg × 1000 / size_o)` for weighted ones, no bound if unknown (stock 0 → the offer is never bought). Offers of `i` = its available `product_offers`, or one synthetic catalog fallback offer (`products.package_size_g / price_uah`). `supply[i] = sum_o(q[i][o] * size_o)`.
- `u[i][o]` in `{0, 1}` (only for products with > 1 offer): offer `o` is bought (`q[i][o] <= M * u[i][o]`).
- `l[i][o] >= 0`: grams of the leftover attributed to offer `o` (`l[i][o] <= q[i][o] * size_o`, `sum_o l[i][o] = leftover[i]`).

### Hard Constraints:
1. **One recipe per slot:** For each `(d, s)`, `sum_r(x[d][s][r]) == 1` (only recipes matching the slot's `meal_type`).
2. **Packaging & Pantry:** For each product `i`:
   `supply[i] + pantry_g[i] >= sum_{d,s,r}(x[d][s][r] * amount_g[r][i])`, `leftover[i] = supply[i] + pantry_g[i] - need[i]` (pantry first).
3. **Weekly Budget:**
   `sum_{i,o}(q[i][o] * price_kop[o]) <= max_weekly_budget_uah * 100`

### Objective Function (Minimize weighted sum of normalized penalties using user priorities 1..5):
- **Cost (`priority_cost`):** minimize total cart cost `sum_{i,o}(q[i][o] * price_kop[o])` (weighted by `priority_cost` via `PriorityWeights`).
- **Leftovers (by the bought offer):** `sum_{i,o}(l[i][o] * price_kop[o] / size_o * waste_share(shelf_life_i))`, waste share SHORT 1.0 / MEDIUM 0.3 / LONG 0.05; SHORT micro-leftovers (<= 50 g and <= 15 % of the purchase, not for `шт`) are free. With one bought offer this is exactly its price per gram; with several, the leftover goes to the cheapest-per-gram bought offer (a linear lower bound of the average price per gram — the exact average is non-linear).
- **Extra offer / brand (`ObjectiveRates.EXTRA_OFFER` = 4 ₴):** `extra[i] >= sum_o u[i][o] - 1`, penalty `extra[i] * 4 ₴` in base cost points, **not** scaled by `priority_cost`. A second brand or size is bought only if it saves more than ~4 ₴ (two items to find on the shelf, two receipts lines; less than a typical 5–10 ₴ promo saving, more than kopeck differences).
- **Calories & Macros (`priority_macros`):** penalize daily deviation from `target_calories` and any violation outside `[min_protein..max_protein]`, `[min_fat..max_fat]`, `[min_carbs..max_carbs]`.
- **Cook time (`priority_time`):** heavily penalize recipes where `cook_time_min > max_cook_time_min` (and gently minimize total cook time). If a dish still exceeds `max_cook_time_min`, add a warning entry to `warnings_json`.
- **Variety (`priority_variety`):** penalize repeating the same recipe more than twice per week.

### Package selection outside the solver (`OfferSelector`)
Swap preview / confirm and price refresh do not re-run CP-SAT; for each product with a known deficit (`need - pantry`) `OfferSelector.selectCheapest(deficit, offers, shelfLife, displayUnit)` minimizes **the same composite criterion as the solver**: `cost + leftover × price per gram of the bought offer × waste share (same SHORT micro-leftover exemption) + 4 ₴ per extra offer`. All offer subsets (<= 5 offers → <= 31) are enumerated, each with an exact DP over grams up to `deficit + max_size`; ties → smaller leftover, then fewer offers. Deficit 0 → nothing bought. Each offer is limited to its stock (bounded DP); the menu is already fixed here, so if the stock of all offers together cannot cover the deficit, the selection is repeated without the stock limit (the line still shows the real product).

### Time Limit & Infeasibility Diagnosis:
- Set solver time limit to **15 seconds** (requirement is <= 30s). If the primary solve ends without a solution, a relaxed solve (no repeat limit) gets the rest of a **28 s total** budget (at least 3 s).
- **Two-phase search whenever the hard repeat limit binds** (any `priority_variety`; the limit binds when for some meal type the effective limit — 2 for variety 4–5, 3 for 3, 4 for 1–2, raised automatically when a type has too few recipes — is below its weekly slot count, i.e. always with 3 meals/day and the current catalog). Phase 1 solves the same hard constraints (budget, calorie corridor, cook time, repeat limit) minimizing **only cart cost** and stops at the **first** feasible solution (up to 10 s); phase 2 (the rest of the 15 s, at least 10 s, within the 28 s total) solves the full objective with the phase 1 solution (`x`, `q`) as `addHint`; if phase 2 finds nothing → the phase 1 solution. **Gradual relaxation:** if phase 1 finds nothing at the base limit, it is retried (4 s each) at limit + 1 and then at 4 repeats (`relaxationLadder`: 2 → 3 → 4, 3 → 4, 4 → 5); the plan gets `VARIETY_RELAXED` («ліміт послаблено до N разів на тиждень»). Only if every step fails is the limit dropped completely (last resort, same warning code). A limit that cannot bind keeps the single primary solve. CP-SAT runs 8 workers (with 4, phase 1 of profile 3/3/3/3 sometimes found nothing in 5 s on the real catalog). Reproduction of the app's generation on the real user profile: `experiments/priority_user1_*.md`.
- **Last resort and honest status.** If no ladder step finds a plan, the solver searches the cheapest week without the repeat limit and without the budget (cost only, ≤ 6 s). If it fits the budget it becomes the plan (hint for the full objective in the remaining time, `VARIETY_RELAXED`). If the cheapest week is proven (OPTIMAL) to exceed the budget — budget diagnosis («навіть найдешевший тиждень … коштує X ₴ — нижня межа без КБЖВ і ліміту повторів»). Otherwise (CP-SAT UNKNOWN) the response is `INFEASIBLE` with `infeasibilityReport.timedOut = true` — «Не встигли знайти план, спробуйте ще раз», never «бюджету недостатньо». Macro corridors (protein/fat/carbs) are soft penalties (6 / 6 / 3 ₴ per g per day), not hard constraints. Budget sweep on real prices: `experiments/budget_sweep_user1.md`.
- **If `INFEASIBLE`:** Run a second fast solve **without the budget hard constraint**, minimizing ONLY total cart cost. Return a structured `INFEASIBLE` response containing:
    - primary reason (e.g., budget too low, estimated minimum budget in UAH);
    - secondary factors (strict cook time / excluded ingredients);
    - actionable suggestions (e.g., increase budget to ~X UAH, allow semi-finished/ready-made food).

## 6. Store Offers & Prices (Silpo MCP with offline fallback)
- **Store context:** the branch, delivery type and timeslot of searches come from the user's Silpo cart (`silpo_get_shopping_cart_by_id` → `cart.shipments[0].branchId`, `cart.deliveryType`); only without a cart branch the first open pickup branch is used (logged as a warning — prices and assortment may differ from the user's store). The context is cached for 1 h and logged as `Resolved Silpo store context: branchId=… (cart | … fallback)`.
- `ProductOfferSyncService.syncOffers(products)`: one batch search in Silpo MCP (`silpo_search_query` or product name), `SilpoPriceMatcher.matchOffers` keeps up to `offers-per-product` relevant offers (head word must match — the first query word that is not generic «філе»/«м'ясо»/«фарш», so «Філе індички» needs «індич…»; meat species must agree: a product naming a species (курка, індичка, свинина, яловичина, телятина, качка, кролик, баранина) accepts only offers of that species and no other; stop-words for processed goods, including preserved «консерв/стерилізован/маринован/марінован» unless the catalog product itself is canned; multipacks; ×4 price-per-kg sanity check against the catalog price, and for weighted catalog products (fresh vegetables and fruit) a stricter upper bound of ×1.8 of the catalog price per kg — real offers stay within 0.64–1.67×, premium outliers such as «Помідор Наомі» are 1.82–2.70×; if nothing passes, the catalog fallback package is used). `V22` hid already stored offers that break these rules (`experiments/matches_review.md` lists every product → offers after the rules), package size from `displayRatio` or the title; weighted goods use the product step and price per kg × step. Upsert by `(product_id, silpo_external_id)` with `slug` and `stock`, missing offers → `is_available = false`, `price_updated_at = now`. Each product's offers are logged (`Silpo offers for product [...]: 'title' N г = P ₴ (X ₴/кг, було Y ₴)`).
- Silpo disabled, no tokens file, an error or an empty answer → nothing is changed; stored offers or the catalog fallback are used (works offline).
- **When:** `refresh-prices` (cart products); `SilpoPriceSyncScheduler` (whole catalog, if enabled); `generatePlan` — only products with no offers or offers older than `offers-max-age-hours` (24 h), at most one attempt per product per that window. During generation the sync has a **total limit of `plan-sync-budget-seconds` = 10 s**; after it generation continues with stored offers / catalog fallback (sync time is logged separately from solver time).
- Staleness: an offer or catalog price older than `app.prices.stale-days-threshold` (7 days) is `is_price_stale`.
- `ProductResponse.referencePricePerKgUah` = the cheapest fresh available offer per kg, else the catalog price per kg; dish cost (`RecipeResponse.estimatedCostUah`, Android estimate) uses it.
- **Nightly sync guarantee:** `SilpoPriceSyncScheduler` only calls `ProductOfferSyncService.syncOffers(catalog)`, which writes **only `product_offers`** (upsert / `is_available = false`, never deletes). Saved plans, cart rows, offer lines and plan totals are not touched: cart offer lines keep their own price snapshot (`shopping_cart_offer_lines.unit_price_uah`, `total_cost_uah`), and `offer_id` is `ON DELETE SET NULL`. Covered by `SilpoPriceSyncSchedulerTest`.
- **Refresh never re-plans silently:** `refresh-prices` re-selects packages with `OfferSelector` for the same menu and lists changes (`Гречка: 1000 г × 2 → 850 г × 2`). If the new total exceeds the weekly budget, the cart is updated with a `BUDGET_EXCEEDED` warning and the response carries `replanProposed = true` and `replanProposal` with the numbers: «Ціни змінилися: було X ₴, стало Y ₴ — понад ліміт L ₴ (найбільше подорожчали: …). Перерахувати меню тижня в межах бюджету? Ручні заміни страв буде скинуто.» The menu is not changed. Android shows the dialog «Перерахувати меню?» with «Так» (→ `POST /api/plans/{id}/replan`, `generatePlan` for the same Monday, **manual dish swaps reset**) and «Залишити» (the plan stays; the red banner offers «Перерахувати» again).
- **Purchased plan:** after «Я купив(ла)» (`purchased_at` set) `refresh-prices` still syncs offers but nothing is saved and the cart stays as bought: «Разом до сплати» and «Підсумок» stay the **paid total**, cart rows keep the bought prices (= the paid total), and each offer line gets `currentPriceUah` — today's price of the same offer (null if it is gone or is the catalog fallback). Today's total of the same packages is only in `newTotalCostUah` and the message («Кошик позначено як куплений: сума покупки X ₴ не змінюється. Ті самі товари сьогодні коштували б Y ₴ (±Δ ₴).»). `purchased = true`, `packageChanges` empty, no re-plan proposal. `replan` on a purchased plan returns 409.
- **Purchased week and «Згенерувати»:** `generate` for a week that has a plan marked purchased is refused **before the solver runs** with `409 {"code": "PLAN_PURCHASED", "error": "Тиждень позначено як куплений. Замінити план?", "planId", "startDate"}`; nothing is synced, solved or deleted. Android shows that question with «Замінити» (repeats the request with `replacePurchased: true`, the purchased plan is replaced as usual) and «Залишити» (nothing changes).

## 7. Core REST Endpoints
- `POST /api/auth/register`, `POST /api/auth/login`
- `GET /api/profile`, `PUT /api/profile`
- `GET /api/pantry`, `PUT /api/pantry`
- `GET /api/products`, `GET /api/recipes`
- `POST /api/plans/generate` — `{ "startDate"?, "replacePurchased"? }`; runs CP-SAT solver, saves plan & cart if feasible, or returns infeasibility diagnostics. If the week has a plan marked «Я купив(ла)» and `replacePurchased` is not `true` → 409 `PLAN_PURCHASED`
- `GET /api/plans`, `GET /api/plans/{id}`, `DELETE /api/plans/{id}`
- `POST /api/plans/{id}/items/{itemId}/swap-preview` — accepts `{ "newRecipeId": ... }`, calculates delta in daily K/P/F/C and weekly cart cost/leftovers WITHOUT saving
- `PUT /api/plans/{id}/items/{itemId}` — confirms meal swap, updates plan & recalculates cart packages/cost/leftovers
- `POST /api/plans/{id}/cart/refresh-prices` — syncs store offers of the cart products, re-selects packages (`OfferSelector`, menu unchanged), returns `packageChanges`, a warning if the new total exceeds the budget, and — when over budget — a re-plan proposal (`replanProposed`, `replanProposal`) instead of re-planning; for a purchased plan only today's prices of the same packages (`purchased = true`, nothing saved). Cart rows carry `purchasedG` and `offers` (`offerId`, `title`, `packageSizeG`, `unitPriceUah`, `oldPriceUah`, `isPromo`, `packagesToBuy`, `totalCostUah`, `isPriceStale`, `isWeighted`, `productUrl` — Silpo product page, the Android row opens it; `currentPriceUah` — only in a purchased-plan refresh); legacy `packageSizeG` / `unitPriceUah` are `null` when several offers are bought.
- `POST /api/plans/{id}/replan` — regenerates the plan's week after the user accepted the proposal (manual dish swaps reset); 409 for a purchased plan
- `PUT /api/plans/{id}/purchased` — `{ "purchased": true|false }` sets or clears `purchased_at`; `MealPlanResponse.purchasedAt`
