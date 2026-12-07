-- 1. Вага однієї штуки для товарів Сільпо з displayRatio «шт» (SilpoPriceMatcher: «шт» × piece_weight_g,
--    ціна за кг такої пропозиції — не більше 1,8 × каталогу, бо вага штуки — оцінка).
ALTER TABLE products ADD COLUMN piece_weight_g INTEGER CHECK (piece_weight_g IS NULL OR piece_weight_g > 0);

UPDATE products SET piece_weight_g = 200 WHERE name = 'Авокадо Хасс';            -- середній плід Хасс 180–220 г
UPDATE products SET piece_weight_g = 60  WHERE name = 'Яйця курячі С1 (10 шт)';  -- яйце С1 53–63 г (= unit_weight_g)
UPDATE products SET piece_weight_g = 180 WHERE name = 'Перець солодкий';         -- болгарський перець 150–200 г

-- 2. Каталожні ціни (резервна упаковка й опора захисту ціни за кг), що сильно розходилися з магазином:
--    медіана ціни за кг доступних пропозицій Сільпо, Одеса (1edb6b68-3321-6ff6-9ff3-b1c3429a642e), 2026-12-08,
--    × розмір резервної упаковки.
--    Філе лосося, 300 г: «Лосось Norven, філе, порції» 759 ₴ / 450 г = 1686,67 ₴/кг (було 747,30 ₴/кг)
UPDATE products SET price_uah = 506.00, price_updated_at = CURRENT_TIMESTAMP WHERE name = 'Філе лосося охолоджене';
--    Філе хека, 500 г: «Хек Norven, філе без шкіри» 349 ₴ / 600 г = 581,67 ₴/кг (було 189,00 ₴/кг)
UPDATE products SET price_uah = 290.83, price_updated_at = CURRENT_TIMESTAMP WHERE name = 'Філе хека заморожене';
--    Авокадо Хасс, 200 г: «Авокадо Хасс стиглий» 51,49 ₴/шт × 200 г = 257,45 ₴/кг (було 149,95 ₴/кг)
UPDATE products SET price_uah = 51.49, price_updated_at = CURRENT_TIMESTAMP WHERE name = 'Авокадо Хасс';
--    Яловичина нежирна (м'якоть) — без змін (165,00 ₴ / 500 г): сирої яловичини в магазині немає
--    (лише стейки Dry Aged 1349–2069 ₴/кг, тушонка, бастурма, в/к); ціну не підтверджено магазином.
