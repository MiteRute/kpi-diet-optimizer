-- V7__fiber_allergens_and_archive.sql
-- 1) Add fiber_per_100g and allergen_tags to products
-- 2) Populate realistic fiber values (guaranteed <= carbs_per_100g) and allergen group tags
-- 3) Recalculate calories_per_100g strictly by EU/UA formula: 4*P + 9*F + 4*(C - Fiber) + 2*Fiber
-- 4) Clean up any legacy INFEASIBLE meal_plans records so archive stays clean

ALTER TABLE products
    ADD COLUMN fiber_per_100g NUMERIC(6, 2) NOT NULL DEFAULT 0,
    ADD COLUMN allergen_tags VARCHAR(128) NOT NULL DEFAULT '';

-- Populate realistic fiber_per_100g values (all <= carbs_per_100g)
-- Meat, fish, eggs, dairy, oils = 0.00 (default)
UPDATE products SET fiber_per_100g = 10.00 WHERE id = 13; -- Крупа гречана ядриця (carbs 71.50)
UPDATE products SET fiber_per_100g = 10.60 WHERE id = 14; -- Вівсяні пластівці (carbs 61.80)
UPDATE products SET fiber_per_100g =  1.30 WHERE id = 15; -- Рис басматі (carbs 78.00)
UPDATE products SET fiber_per_100g =  3.20 WHERE id = 16; -- Макарони з твердих сортів (carbs 71.00)
UPDATE products SET fiber_per_100g = 12.50 WHERE id = 17; -- Булгур (carbs 75.90)
UPDATE products SET fiber_per_100g =  7.00 WHERE id = 18; -- Хліб цільнозерновий (carbs 43.00)
UPDATE products SET fiber_per_100g =  2.40 WHERE id = 19; -- Лаваш тонкий вірменський (carbs 56.00)
UPDATE products SET fiber_per_100g =  2.20 WHERE id = 20; -- Картопля відбірна (carbs 17.50)
UPDATE products SET fiber_per_100g =  3.00 WHERE id = 21; -- Броколі заморожена (carbs 6.60)
UPDATE products SET fiber_per_100g =  1.20 WHERE id = 22; -- Помідори свіжі (carbs 3.90)
UPDATE products SET fiber_per_100g =  0.70 WHERE id = 23; -- Огірки свіжі (carbs 3.60)
UPDATE products SET fiber_per_100g =  2.80 WHERE id = 24; -- Морква мита (carbs 9.60)
UPDATE products SET fiber_per_100g =  1.70 WHERE id = 25; -- Цибуля ріпчаста (carbs 9.30)
UPDATE products SET fiber_per_100g =  2.50 WHERE id = 26; -- Капуста білокачанна (carbs 5.80)
UPDATE products SET fiber_per_100g =  2.10 WHERE id = 27; -- Перець солодкий (carbs 6.00)
UPDATE products SET fiber_per_100g =  2.20 WHERE id = 28; -- Шпинат свіжий бебі (carbs 3.60)
UPDATE products SET fiber_per_100g =  2.60 WHERE id = 29; -- Банани (carbs 22.80)
UPDATE products SET fiber_per_100g =  2.40 WHERE id = 30; -- Яблука Голден (carbs 13.80)
UPDATE products SET fiber_per_100g =  3.50 WHERE id = 31; -- Ягідна суміш заморожена (carbs 10.50)
UPDATE products SET fiber_per_100g =  6.70 WHERE id = 32; -- Авокадо Хасс (carbs 8.50)
UPDATE products SET fiber_per_100g = 12.50 WHERE id = 34; -- Мигдаль сирий (carbs 21.60)
UPDATE products SET fiber_per_100g =  6.00 WHERE id = 35; -- Арахісова паста без цукру (carbs 20.00)
UPDATE products SET fiber_per_100g =  7.00 WHERE id = 36; -- Квасоля червона консервована (carbs 16.50)
UPDATE products SET fiber_per_100g =  5.40 WHERE id = 38; -- Хумус класичний (carbs 15.00)

-- Ensure fiber_per_100g <= carbs_per_100g across all rows and enforce via CHECK constraint
UPDATE products
SET fiber_per_100g = LEAST(GREATEST(fiber_per_100g, 0), carbs_per_100g);

ALTER TABLE products
    ADD CONSTRAINT chk_products_fiber_bounds CHECK (fiber_per_100g >= 0 AND fiber_per_100g <= carbs_per_100g);

-- Recalculate calories_per_100g strictly by EU/Ukraine standard:
-- 4 * protein + 9 * fat + 4 * (carbs - fiber) + 2 * fiber
UPDATE products
SET calories_per_100g = ROUND(
    4 * protein_per_100g
    + 9 * fat_per_100g
    + 4 * (carbs_per_100g - fiber_per_100g)
    + 2 * fiber_per_100g,
    2
);

-- Assign allergen group tags (comma-separated): EGGS, DAIRY, MEAT, FISH, NUTS, GLUTEN
UPDATE products SET allergen_tags = 'MEAT'   WHERE id IN (1, 2, 3);
UPDATE products SET allergen_tags = 'FISH'   WHERE id IN (4, 5, 37);
UPDATE products SET allergen_tags = 'EGGS'   WHERE id IN (6);
UPDATE products SET allergen_tags = 'DAIRY'  WHERE id IN (7, 8, 9, 10, 11, 12);
UPDATE products SET allergen_tags = 'GLUTEN' WHERE id IN (14, 16, 17, 18, 19);
UPDATE products SET allergen_tags = 'NUTS'   WHERE id IN (34, 35);

-- Remove any previously persisted INFEASIBLE plans so archive only holds valid plans
DELETE FROM meal_plans WHERE status = 'INFEASIBLE';
