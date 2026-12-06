-- V13__add_high_carb_low_fat_recipes.sql
-- 1) Add 10 high-carbohydrate, low-fat Ukrainian recipes (IDs 66..75)
--    so the CP-SAT solver can comfortably hit 2600-2700 kcal within an 85-90g fat ceiling
-- 2) Set targeted Silpo MCP search queries for products prone to noisy catalog matches

-- 1. High-carb, low-fat recipes (3 BREAKFAST, 3 SNACK, 2 LUNCH, 2 DINNER)
INSERT INTO recipes (id, name, meal_type, prep_type, cook_time_min, portion_weight_g, tags) VALUES
-- BREAKFAST (66..68): < 8g fat per portion
(66, 'Вівсянка на молоці з бананом та ягодами',                             'BREAKFAST', 'FROM_SCRATCH', 10, 415, 'VEGETARIAN'),
(67, 'Молочна рисова каша з бананом та яблуком',                            'BREAKFAST', 'FROM_SCRATCH', 20, 560, 'VEGETARIAN,GLUTEN_FREE'),
(68, 'Грецький йогурт із бананом, вівсяними пластівцями та ягодами',        'BREAKFAST', 'READY_MADE',    5, 475, 'HIGH_PROTEIN,VEGETARIAN'),

-- SNACK (69..71): < 8g fat per portion
(69, 'Банан та яблуко свіжі',                                               'SNACK',     'READY_MADE',    2, 340, 'VEGETARIAN,GLUTEN_FREE,LACTOSE_FREE'),
(70, 'Грецький йогурт із бананом та ягодами',                               'SNACK',     'READY_MADE',    3, 410, 'HIGH_PROTEIN,VEGETARIAN,GLUTEN_FREE'),
(71, 'Тости з цільнозернового хліба з кисломолочним сиром та овочами',      'SNACK',     'READY_MADE',    5, 320, 'HIGH_PROTEIN,VEGETARIAN'),

-- LUNCH (72..73): < 7g fat per portion, 0g added oil
(72, 'Велика порція рису басматі з курячим філе та свіжими овочами',        'LUNCH',     'FROM_SCRATCH', 25, 600, 'HIGH_PROTEIN,GLUTEN_FREE,LACTOSE_FREE'),
(73, 'Паста з курячим філе, томатами та солодким перцем',                   'LUNCH',     'FROM_SCRATCH', 20, 560, 'HIGH_PROTEIN,LACTOSE_FREE'),

-- DINNER (74..75): < 9g fat per portion, 0g added oil
(74, 'Велика порція гречки з курячим філе та капустяним салатом',           'DINNER',    'FROM_SCRATCH', 25, 580, 'HIGH_PROTEIN,GLUTEN_FREE,LACTOSE_FREE'),
(75, 'Запечена картопля з філе хека та овочами',                            'DINNER',    'FROM_SCRATCH', 30, 900, 'HIGH_PROTEIN,GLUTEN_FREE,LACTOSE_FREE');

INSERT INTO recipe_ingredients (recipe_id, product_id, amount_g) VALUES
-- 66. Вівсянка на молоці з бананом та ягодами (~493 kcal, ~7.9g fat, ~98g carbs)
(66, 14, 75), (66, 9, 100), (66, 29, 180), (66, 31, 60),
-- 67. Молочна рисова каша з бананом та яблуком (~677 kcal, ~5.9g fat, ~145g carbs)
(67, 15, 110), (67, 9, 180), (67, 29, 150), (67, 30, 120),
-- 68. Грецький йогурт із бананом, вівсяними пластівцями та ягодами (~473 kcal, ~7.6g fat, ~83g carbs)
(68, 8, 200), (68, 14, 45), (68, 29, 160), (68, 31, 70),

-- 69. Банан та яблуко свіжі (~245 kcal, ~0.8g fat, ~61g carbs)
(69, 29, 160), (69, 30, 180),
-- 70. Грецький йогурт із бананом та ягодами (~309 kcal, ~4.7g fat, ~52g carbs)
(70, 8, 200), (70, 29, 150), (70, 31, 60),
-- 71. Тости з цільнозернового хліба з кисломолочним сиром та овочами (~327 kcal, ~7.9g fat, ~41g carbs)
(71, 18, 80), (71, 7, 100), (71, 23, 80), (71, 22, 60),

-- 72. Велика порція рису басматі з курячим філе та свіжими овочами (~760 kcal, ~5.1g fat, ~121g carbs)
(72, 15, 140), (72, 1, 200), (72, 22, 100), (72, 23, 100), (72, 27, 60),
-- 73. Паста з курячим філе, томатами та солодким перцем (~735 kcal, ~6.2g fat, ~111g carbs)
(73, 16, 140), (73, 1, 180), (73, 22, 120), (73, 27, 80), (73, 28, 40),

-- 74. Велика порція гречки з курячим філе та капустяним салатом (~735 kcal, ~8.4g fat, ~109g carbs)
(74, 13, 130), (74, 1, 190), (74, 26, 120), (74, 24, 60), (74, 23, 80),
-- 75. Запечена картопля з філе хека та овочами (~582 kcal, ~6.0g fat, ~90g carbs)
(75, 20, 420), (75, 5, 220), (75, 21, 120), (75, 24, 60), (75, 22, 80);

SELECT setval(pg_get_serial_sequence('recipes', 'id'), (SELECT MAX(id) FROM recipes));

-- 2. Refined Silpo MCP search queries for cleaner fresh/unprocessed product matching
UPDATE products SET silpo_search_query = 'Хек філе'                  WHERE id = 5;  -- Філе хека заморожене
UPDATE products SET silpo_search_query = 'Картопля свіжа'            WHERE id = 20; -- Картопля відбірна
UPDATE products SET silpo_search_query = 'Морква свіжа'              WHERE id = 24; -- Морква мита
UPDATE products SET silpo_search_query = 'Капуста білокачанна свіжа' WHERE id = 26; -- Капуста білокачанна
UPDATE products SET silpo_search_query = 'Банан'                     WHERE id = 29; -- Банани
