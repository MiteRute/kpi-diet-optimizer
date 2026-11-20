-- V1__init.sql: Core schema for Diet & Grocery Basket Optimizer

CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE nutrition_profiles (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    target_calories INT NOT NULL CHECK (target_calories > 0),
    min_protein INT NOT NULL CHECK (min_protein >= 0),
    max_protein INT NOT NULL CHECK (max_protein >= min_protein),
    min_fat INT NOT NULL CHECK (min_fat >= 0),
    max_fat INT NOT NULL CHECK (max_fat >= min_fat),
    min_carbs INT NOT NULL CHECK (min_carbs >= 0),
    max_carbs INT NOT NULL CHECK (max_carbs >= min_carbs),
    max_weekly_budget_uah NUMERIC(10, 2) NOT NULL CHECK (max_weekly_budget_uah > 0),
    max_cook_time_min INT NOT NULL CHECK (max_cook_time_min >= 0),
    meals_per_day INT NOT NULL CHECK (meals_per_day BETWEEN 3 AND 5),
    allowed_prep_types TEXT NOT NULL DEFAULT 'READY_MADE,SEMI_FINISHED,FROM_SCRATCH',
    excluded_product_ids TEXT NOT NULL DEFAULT '',
    priority_cost INT NOT NULL CHECK (priority_cost BETWEEN 1 AND 5),
    priority_macros INT NOT NULL CHECK (priority_macros BETWEEN 1 AND 5),
    priority_time INT NOT NULL CHECK (priority_time BETWEEN 1 AND 5),
    priority_variety INT NOT NULL CHECK (priority_variety BETWEEN 1 AND 5)
);

CREATE TABLE products (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    package_size_g INT NOT NULL CHECK (package_size_g > 0),
    price_uah NUMERIC(10, 2) NOT NULL CHECK (price_uah >= 0),
    calories_per_100g NUMERIC(7, 2) NOT NULL CHECK (calories_per_100g >= 0),
    protein_per_100g NUMERIC(6, 2) NOT NULL CHECK (protein_per_100g >= 0),
    fat_per_100g NUMERIC(6, 2) NOT NULL CHECK (fat_per_100g >= 0),
    carbs_per_100g NUMERIC(6, 2) NOT NULL CHECK (carbs_per_100g >= 0),
    price_updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    source VARCHAR(50) NOT NULL DEFAULT 'SILPO_SNAPSHOT'
);

CREATE TABLE pantry_items (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    quantity_g INT NOT NULL CHECK (quantity_g >= 0),
    CONSTRAINT uq_pantry_user_product UNIQUE (user_id, product_id)
);

CREATE TABLE recipes (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    meal_type VARCHAR(20) NOT NULL,
    prep_type VARCHAR(20) NOT NULL,
    cook_time_min INT NOT NULL CHECK (cook_time_min >= 0),
    portion_weight_g INT NOT NULL CHECK (portion_weight_g > 0),
    tags TEXT NOT NULL DEFAULT ''
);

CREATE TABLE recipe_ingredients (
    id BIGSERIAL PRIMARY KEY,
    recipe_id BIGINT NOT NULL REFERENCES recipes(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    amount_g INT NOT NULL CHECK (amount_g > 0),
    CONSTRAINT uq_recipe_ingredient UNIQUE (recipe_id, product_id)
);

CREATE TABLE meal_plans (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    start_date DATE NOT NULL,
    total_cost_uah NUMERIC(10, 2) NOT NULL DEFAULT 0,
    avg_calories NUMERIC(8, 2) NOT NULL DEFAULT 0,
    avg_protein NUMERIC(7, 2) NOT NULL DEFAULT 0,
    avg_fat NUMERIC(7, 2) NOT NULL DEFAULT 0,
    avg_carbs NUMERIC(7, 2) NOT NULL DEFAULT 0,
    total_cook_time_min INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL,
    warnings_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE meal_plan_items (
    id BIGSERIAL PRIMARY KEY,
    plan_id BIGINT NOT NULL REFERENCES meal_plans(id) ON DELETE CASCADE,
    day_of_week INT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    meal_type VARCHAR(20) NOT NULL,
    slot_index INT NOT NULL DEFAULT 0,
    recipe_id BIGINT NOT NULL REFERENCES recipes(id)
);

CREATE TABLE shopping_cart_items (
    id BIGSERIAL PRIMARY KEY,
    plan_id BIGINT NOT NULL REFERENCES meal_plans(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id),
    packages_to_buy INT NOT NULL CHECK (packages_to_buy >= 0),
    total_needed_g INT NOT NULL CHECK (total_needed_g >= 0),
    pantry_used_g INT NOT NULL CHECK (pantry_used_g >= 0),
    leftover_g INT NOT NULL CHECK (leftover_g >= 0),
    total_cost_uah NUMERIC(10, 2) NOT NULL DEFAULT 0,
    is_price_stale BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_pantry_user_id ON pantry_items(user_id);
CREATE INDEX idx_recipe_ingredients_recipe_id ON recipe_ingredients(recipe_id);
CREATE INDEX idx_meal_plans_user_id ON meal_plans(user_id);
CREATE INDEX idx_meal_plan_items_plan_id ON meal_plan_items(plan_id);
CREATE INDEX idx_shopping_cart_items_plan_id ON shopping_cart_items(plan_id);
