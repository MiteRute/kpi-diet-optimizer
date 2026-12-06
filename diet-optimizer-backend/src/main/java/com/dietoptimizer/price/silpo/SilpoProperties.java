package com.dietoptimizer.price.silpo;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.silpo")
public class SilpoProperties {

    private boolean enabled = true;

    private String mcpUrl = "https://mcp.silpo.ua/mcp";

    private String tokensFile = ".silpo-tokens.json";

    private int connectTimeoutMs = 5000;

    private int readTimeoutMs = 15000;

    private boolean scheduledSyncEnabled = false;

    private String scheduledSyncCron = "0 0 6 * * *";

    private long storeContextCacheTtlMinutes = 60;

    private int batchSize = 30;

    private int searchLimit = 10;

    /** Скільки реальних пропозицій Сільпо зберігати на продукт. */
    private int offersPerProduct = 5;

    /** Пропозиції старші за цей вік синхронізуються перед генерацією плану. */
    private long offersMaxAgeHours = 24;

    /** Загальний ліміт часу синхронізації перед генерацією плану, с; далі — збережені пропозиції або резерв. */
    private long planSyncBudgetSeconds = 10;
}
