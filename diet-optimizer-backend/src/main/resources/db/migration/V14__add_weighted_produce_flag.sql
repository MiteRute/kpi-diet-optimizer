-- V14__add_weighted_produce_flag.sql
-- 1) Add is_weighted flag to products
-- 2) Switch loose fresh vegetables & fruits to a 50g weighing step with proportionally scaled price_uah
-- 3) Recalculate existing shopping_cart_items rows for weighted produce so historical plans stay valid

ALTER TABLE products
    ADD COLUMN is_weighted BOOLEAN NOT NULL DEFAULT FALSE;

-- Fresh weighted vegetables & fruits only:
-- 20: Картопля відбірна
-- 22: Помідори свіжі
-- 23: Огірки свіжі
-- 24: Морква мита
-- 25: Цибуля ріпчаста
-- 26: Капуста білокачанна
-- 27: Перець солодкий
-- 29: Банани
-- 30: Яблука Голден
UPDATE products
SET is_weighted    = TRUE,
    price_uah      = ROUND(price_uah * 50.0 / package_size_g, 2),
    package_size_g = 50
WHERE id IN (20, 22, 23, 24, 25, 26, 27, 29, 30);

-- Recalculate saved cart lines for weighted products to match the new 50g step
UPDATE shopping_cart_items sci
SET packages_to_buy = CEIL(GREATEST(sci.total_needed_g - sci.pantry_used_g, 0) / 50.0)::INT,
    leftover_g      = (CEIL(GREATEST(sci.total_needed_g - sci.pantry_used_g, 0) / 50.0)::INT * 50)
                      + sci.pantry_used_g - sci.total_needed_g,
    total_cost_uah  = ROUND(
        CEIL(GREATEST(sci.total_needed_g - sci.pantry_used_g, 0) / 50.0)::INT * p.price_uah,
        2
    )
FROM products p
WHERE sci.product_id = p.id
  AND p.is_weighted = TRUE;
