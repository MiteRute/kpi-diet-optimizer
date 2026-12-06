-- «Хліб цільнозерновий» не замінюється лавашем чи хлібцями; пропозиції, дорожчі за найдешевшу пропозицію
-- того ж продукту більш ніж у 1.8 раза за кг (мультипак «Тунець Rio Mare 160 г» за 414 ₴), не пропонуються.
-- Нові синхронізації відкидають їх у SilpoPriceMatcher; тут ховаємо вже збережені.
UPDATE product_offers o
SET is_available = FALSE,
    price_updated_at = NOW()
FROM products p
WHERE p.id = o.product_id
  AND o.is_available
  AND p.name NOT ILIKE '%лаваш%'
  AND (o.title ILIKE 'Лаваш%' OR o.title ILIKE 'Хлібці%');

UPDATE product_offers o
SET is_available = FALSE,
    price_updated_at = NOW()
FROM (SELECT product_id, MIN(price_uah * 1000 / package_size_g) AS min_per_kg
      FROM product_offers
      WHERE is_available AND package_size_g > 0
      GROUP BY product_id) m
WHERE m.product_id = o.product_id
  AND o.is_available
  AND o.package_size_g > 0
  AND o.price_uah * 1000 / o.package_size_g > m.min_per_kg * 1.8;

-- Готові страви з м'яса замість сирого філе
UPDATE product_offers
SET is_available = FALSE,
    price_updated_at = NOW()
WHERE is_available
  AND (title ILIKE '%гриль%' OR title ILIKE '%сувід%' OR title ILIKE '%по-французьк%');
