package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;

/** Конкретний товар (пропозиція магазину) у рядку кошика. offerId = null: резервна упаковка каталогу. */
public record CartOfferLineResponse(
        Long offerId,
        String title,
        int packageSizeG,
        BigDecimal unitPriceUah,
        BigDecimal oldPriceUah,
        boolean isPromo,
        int packagesToBuy,
        BigDecimal totalCostUah,
        boolean isPriceStale,
        boolean isWeighted,
        /** Сторінка товару Сільпо (https://silpo.ua/product/{slug}); null: резерв каталогу або slug невідомий. */
        String productUrl,
        /**
         * Лише в «Оновити ціни» купленого плану: сьогоднішня ціна цієї ж пропозиції (null: пропозиція зникла).
         * {@code unitPriceUah}/{@code totalCostUah} лишаються цінами покупки.
         */
        BigDecimal currentPriceUah,
        /**
         * Орієнтовна ціна каталогу (у магазині не знайдено відповідного товару), а не пропозиція Сільпо:
         * Android показує її сірим з позначкою «Орієнтовна ціна (каталог)», без вигляду посилання.
         * Пропозиції з БД не видаляються (синхронізація лише знімає is_available), тож offer_id = null у
         * збереженому рядку означає саме резерв каталогу.
         */
        boolean isCatalogFallback
) {
    public CartOfferLineResponse withCurrentPrice(BigDecimal currentPrice) {
        return new CartOfferLineResponse(offerId, title, packageSizeG, unitPriceUah, oldPriceUah, isPromo,
                packagesToBuy, totalCostUah, isPriceStale, isWeighted, productUrl, currentPrice, isCatalogFallback);
    }
}
