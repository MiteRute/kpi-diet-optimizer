-- V4__loose_produce_package_sizes.sql
-- Adjust loose/by-weight produce (vegetables & fruits) to realistic per-piece / loose purchase steps (100-200g)
-- and scale price_uah proportionally. Packaged goods (meat, fish, dairy, eggs, grains, greens in packs) remain unchanged.

UPDATE products SET package_size_g = 200, price_uah =  5.98 WHERE id = 20; -- Картопля відбірна (was 1000g / 29.90)
UPDATE products SET package_size_g = 150, price_uah = 20.97 WHERE id = 22; -- Помідори свіжі (was 500g / 69.90)
UPDATE products SET package_size_g = 150, price_uah = 14.97 WHERE id = 23; -- Огірки свіжі (was 500g / 49.90)
UPDATE products SET package_size_g = 150, price_uah =  3.74 WHERE id = 24; -- Морква мита (was 1000g / 24.90)
UPDATE products SET package_size_g = 100, price_uah =  2.19 WHERE id = 25; -- Цибуля ріпчаста (was 1000g / 21.90)
UPDATE products SET package_size_g = 200, price_uah =  5.78 WHERE id = 26; -- Капуста білокачанна (was 1000g / 28.90)
UPDATE products SET package_size_g = 150, price_uah = 23.97 WHERE id = 27; -- Перець солодкий (was 500g / 79.90)
UPDATE products SET package_size_g = 150, price_uah = 10.49 WHERE id = 29; -- Банани (was 1000g / 69.90)
UPDATE products SET package_size_g = 150, price_uah =  5.99 WHERE id = 30; -- Яблука Голден (was 1000g / 39.90)
