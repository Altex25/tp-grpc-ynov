package com.ynov.shop.catalog;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param simulatedLatency latence artificielle par appel (0 = aucune). */
@ConfigurationProperties("catalog")
public record CatalogProperties(Duration simulatedLatency) {
    public CatalogProperties {
        if (simulatedLatency == null) {
            simulatedLatency = Duration.ZERO;
        }
    }
}
