-- V8__plan_carry_over_flag.sql
-- 1) Track whether a meal plan's MEDIUM/LONG leftovers have already been carried over to pantry (idempotency)
-- 2) Snapshot the plan's weekly budget limit so Menu/Cart badges never mix limits across plans

ALTER TABLE meal_plans
    ADD COLUMN leftovers_carried_over BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN budget_limit_uah NUMERIC(10, 2);

-- Backfill budget_limit_uah for existing saved plans from the owner's nutrition profile
UPDATE meal_plans mp
SET budget_limit_uah = np.max_weekly_budget_uah
FROM nutrition_profiles np
WHERE mp.user_id = np.user_id
  AND mp.budget_limit_uah IS NULL;
