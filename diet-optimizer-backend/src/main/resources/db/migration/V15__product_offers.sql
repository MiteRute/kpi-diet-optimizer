-- V15__product_offers.sql
-- Реальні пропозиції Сільпо для продукту-інгредієнта та рядки куплених пропозицій у кошику.
-- products.package_size_g / price_uah лишаються резервною пропозицією каталогу.

CREATE TABLE product_offers (
    id                BIGSERIAL PRIMARY KEY,
    product_id        BIGINT        NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    silpo_external_id BIGINT,
    title             VARCHAR(255)  NOT NULL,
    package_size_g    INT           NOT NULL CHECK (package_size_g > 0),
    price_uah         NUMERIC(10, 2) NOT NULL,
    old_price_uah     NUMERIC(10, 2),
    is_weighted       BOOLEAN       NOT NULL DEFAULT FALSE,
    is_available      BOOLEAN       NOT NULL DEFAULT TRUE,
    source            VARCHAR(50)   NOT NULL DEFAULT 'SILPO_MCP',
    price_updated_at  TIMESTAMP     NOT NULL,
    CONSTRAINT uq_product_offer_external UNIQUE (product_id, silpo_external_id)
);

CREATE INDEX idx_product_offers_product_id ON product_offers(product_id);

-- Знімок пропозиції на момент формування кошика: старі плани не змінюються, коли змінюються пропозиції.
CREATE TABLE shopping_cart_offer_lines (
    id              BIGSERIAL PRIMARY KEY,
    cart_item_id    BIGINT        NOT NULL REFERENCES shopping_cart_items(id) ON DELETE CASCADE,
    offer_id        BIGINT        REFERENCES product_offers(id) ON DELETE SET NULL,
    title           VARCHAR(255)  NOT NULL,
    package_size_g  INT           NOT NULL CHECK (package_size_g > 0),
    unit_price_uah  NUMERIC(10, 2) NOT NULL,
    old_price_uah   NUMERIC(10, 2),
    is_weighted     BOOLEAN       NOT NULL DEFAULT FALSE,
    packages_to_buy INT           NOT NULL CHECK (packages_to_buy >= 0),
    total_cost_uah  NUMERIC(10, 2) NOT NULL,
    is_price_stale  BOOLEAN       NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_cart_offer_lines_cart_item_id ON shopping_cart_offer_lines(cart_item_id);
