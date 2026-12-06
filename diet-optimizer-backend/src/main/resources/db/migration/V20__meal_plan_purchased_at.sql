-- Позначка «Я купив(ла)»: після неї «Оновити ціни» не змінює збережений кошик і не пропонує перерахунок меню
ALTER TABLE meal_plans ADD COLUMN purchased_at TIMESTAMP NULL;
