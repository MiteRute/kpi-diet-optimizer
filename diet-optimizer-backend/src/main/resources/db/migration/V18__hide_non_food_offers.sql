-- Нехарчові товари, які потрапили в пропозиції за назвою інгредієнта
-- («Кондиціонер Byphasse для сухого волосся з авокадо» для «Авокадо Хасс»).
-- Нові синхронізації такі товари відкидають (SilpoPriceMatcher.isNonFood); тут ховаємо вже збережені.
UPDATE product_offers
SET is_available = FALSE,
    price_updated_at = NOW()
WHERE is_available
  AND (title ILIKE '%кондиціонер%'
    OR title ILIKE '%шампун%'
    OR title ILIKE '%волосс%'
    OR title ILIKE '%косметик%'
    OR title ILIKE '%для обличчя%'
    OR title ILIKE '%для рук%'
    OR title ILIKE '%для тіла%'
    OR title ILIKE '%для душу%'
    OR title ILIKE '%корм для%');
