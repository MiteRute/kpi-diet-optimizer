-- V6__shelf_life_units_and_adjustments.sql
-- 1) Three-tier shelf_life_category (SHORT, MEDIUM, LONG) on products + sync is_perishable = (shelf_life_category = 'SHORT')
-- 2) Display units (display_unit, unit_weight_g) for eggs ('шт', 60g) and liquids ('мл', 1g)
-- 3) adjustments_json on meal_plan_items for micro-leftover auto-absorption

ALTER TABLE products
    ADD COLUMN shelf_life_category VARCHAR(16) NOT NULL DEFAULT 'SHORT',
    ADD COLUMN display_unit VARCHAR(16) NOT NULL DEFAULT 'г',
    ADD COLUMN unit_weight_g INTEGER NOT NULL DEFAULT 1;

-- LONG shelf-life: grains, pasta, oats, oils, canned goods, nuts, peanut butter, all frozen products
UPDATE products
SET shelf_life_category = 'LONG'
WHERE id IN (
    5,  -- Філе хека заморожене
    13, -- Крупа гречана ядриця
    14, -- Вівсяні пластівці
    15, -- Рис басматі
    16, -- Макарони з твердих сортів
    17, -- Булгур
    21, -- Броколі заморожена
    31, -- Ягідна суміш заморожена
    33, -- Олія оливкова Extra Virgin
    34, -- Мигдаль сирий
    35, -- Арахісова паста без цукру
    36, -- Квасоля червона консервована
    37  -- Тунець у власному соку
) OR LOWER(name) LIKE '%заморож%';

-- MEDIUM shelf-life (1-3 weeks): eggs, hard cheese, potatoes, carrots, onions, cabbage, apples, hummus
UPDATE products
SET shelf_life_category = 'MEDIUM'
WHERE id IN (
    6,  -- Яйця курячі С1 (10 шт)
    11, -- Сир твердий Гауда
    20, -- Картопля відбірна
    24, -- Морква мита
    25, -- Цибуля ріпчаста
    26, -- Капуста білокачанна
    30, -- Яблука Голден
    38  -- Хумус класичний
);

-- SHORT shelf-life (2-6 days): chilled meat/poultry/fish, fresh dairy, fresh bread/lavash, greens, tomatoes, cucumbers, peppers, bananas, avocado
UPDATE products
SET shelf_life_category = 'SHORT'
WHERE id IN (
    1,  -- Куряче філе охолоджене
    2,  -- Філе індички охолоджене
    3,  -- Яловичина нежирна
    4,  -- Філе лосося охолоджене
    7,  -- Сир кисломолочний 5%
    8,  -- Йогурт грецький 2%
    9,  -- Молоко 2.5%
    10, -- Кефір 2.5%
    12, -- Моцарела в розсолі
    18, -- Хліб цільнозерновий
    19, -- Лаваш тонкий вірменський
    22, -- Помідори свіжі
    23, -- Огірки свіжі
    27, -- Перець солодкий
    28, -- Шпинат свіжий бебі
    29, -- Банани
    32  -- Авокадо Хасс
);

-- Sync legacy is_perishable flag for backwards compatibility
UPDATE products
SET is_perishable = (shelf_life_category = 'SHORT');

-- Display units: eggs -> pieces (60g per egg), liquids -> ml (1g ~ 1ml)
UPDATE products
SET display_unit = 'шт',
    unit_weight_g = 60
WHERE name LIKE 'Яйця%' OR id = 6;

UPDATE products
SET display_unit = 'мл',
    unit_weight_g = 1
WHERE id IN (9, 10, 33)
   OR LOWER(name) LIKE 'молоко%'
   OR LOWER(name) LIKE 'кефір%'
   OR LOWER(name) LIKE 'олія%';

-- Store per-item micro-leftover absorbed gram adjustments (JSON map: productId -> extraGrams)
ALTER TABLE meal_plan_items
    ADD COLUMN adjustments_json TEXT;
