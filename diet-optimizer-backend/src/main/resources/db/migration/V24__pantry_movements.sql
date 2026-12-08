-- Журнал змін домашніх запасів: кожна зміна pantry_items записується рухом із знаком.
-- Позначка «Я купив(ла)» списує грами «з запасів» плану (delta < 0) і додає залишки MEDIUM/LONG (delta > 0);
-- зняття позначки застосовує зворотні рухи, тому грами повертаються точно.
CREATE TABLE pantry_movements (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    plan_id BIGINT REFERENCES meal_plans(id) ON DELETE SET NULL,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    delta_g INT NOT NULL CHECK (delta_g <> 0),
    -- PLAN_USED, PLAN_LEFTOVER, PLAN_REVERT, MANUAL
    reason VARCHAR(24) NOT NULL,
    -- added_at запису до руху: відкат відновлює його точно (запис з 0 г видаляється)
    added_at_before TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_pantry_movements_plan ON pantry_movements(plan_id);
CREATE INDEX idx_pantry_movements_user ON pantry_movements(user_id);

-- Дата додавання запису для терміну придатності (SHORT 3 дні, MEDIUM 14 днів, LONG без терміну);
-- наявним записам ставимо поточну дату
ALTER TABLE pantry_items ADD COLUMN added_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;
