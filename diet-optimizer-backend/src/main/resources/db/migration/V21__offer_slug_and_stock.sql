-- Посилання на сторінку товару Сільпо (https://silpo.ua/product/<slug>) і залишок на складі магазину кошика
-- (для фасованого — штук, для вагового — кг, як у відповіді Сільпо; NULL — Сільпо не повідомив).
ALTER TABLE product_offers ADD COLUMN slug VARCHAR(255) NULL;
ALTER TABLE product_offers ADD COLUMN stock NUMERIC(12, 3) NULL;
