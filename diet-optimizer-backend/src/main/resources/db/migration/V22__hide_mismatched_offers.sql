-- Ховає вже збережені пропозиції Сільпо, які нові правила SilpoPriceMatcher більше не підбирають.
-- Рядки не видаляються: синк сам оновить is_available, коли товар знову пройде правила.

-- 1. Вид м'яса: індичка ≠ курка (і навпаки)
UPDATE product_offers o SET is_available = FALSE
FROM products p
WHERE p.id = o.product_id AND o.is_available
  AND ((p.name ~* '(індич|індик)' AND o.title ~* '(куряч|курк|курят|курин|курей|курча)')
    OR (p.name ~* '(куряч|курк|курят|курин|курей|курча)' AND o.title ~* '(індич|індик|індюш)'));

-- 2. Консервація для свіжого продукту («Перець … стерилізований с/б»); консервованим продуктам дозволено
UPDATE product_offers o SET is_available = FALSE
FROM products p
WHERE p.id = o.product_id AND o.is_available
  AND o.title ~* '(консерв|стерилізован|маринован|марінован)'
  AND p.name !~* '(консерв|стерилізован|маринован|марінован)';

-- 3. Свіжі овочі й фрукти (вагові продукти каталогу): ціна за кг понад 1.8 × каталогу («Помідор Наомі» 348 ₴/кг)
UPDATE product_offers o SET is_available = FALSE
FROM products p
WHERE p.id = o.product_id AND o.is_available AND p.is_weighted
  AND p.package_size_g > 0 AND o.package_size_g > 0
  AND o.price_uah * 1000 / o.package_size_g > 1.8 * p.price_uah * 1000 / p.package_size_g;
