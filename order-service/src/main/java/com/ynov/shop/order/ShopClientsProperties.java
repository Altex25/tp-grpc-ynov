package com.ynov.shop.order;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param timeout délai maximal d'un appel vers un autre service (2 s par défaut). */
@ConfigurationProperties("shop.clients")
public record ShopClientsProperties(Duration timeout) {
    public ShopClientsProperties {
        if (timeout == null) {
            timeout = Duration.ofSeconds(2);
        }
    }
}
