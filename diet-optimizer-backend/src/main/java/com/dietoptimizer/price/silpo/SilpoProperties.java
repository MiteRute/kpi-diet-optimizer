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
}
