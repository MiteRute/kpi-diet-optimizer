-- Можна вимкнути пошук пропозицій Сільпо для продукту, якщо пошук надійно не знаходить сирий інгредієнт:
-- тоді продукт купується упаковкою каталогу (products.package_size_g / price_uah).
ALTER TABLE products ADD COLUMN silpo_match_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- «Яловичина нежирна (м'якоть)»: на запит Сільпо повертає лише готові страви, тушонку, шинку та мітболи
UPDATE products SET silpo_match_enabled = FALSE WHERE id = 3 AND name LIKE 'Яловичина нежирна%';

UPDATE product_offers SET is_available = FALSE
WHERE product_id IN (SELECT id FROM products WHERE silpo_match_enabled = FALSE);
