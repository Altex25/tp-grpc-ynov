package com.ynov.shop.order;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;

/** Remplace les stubs réels par des stubs reliés aux faux services en mémoire. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeBackendsConfig {

    @Bean(destroyMethod = "close")
    FakeBackends fakeBackends() {
        return new FakeBackends();
    }

    @Bean
    @Primary
    CatalogServiceBlockingStub fakeCatalogStub(FakeBackends backends) {
        return CatalogServiceGrpc.newBlockingStub(backends.catalogChannel());
    }

    @Bean
    @Primary
    InventoryServiceBlockingStub fakeInventoryStub(FakeBackends backends) {
        return InventoryServiceGrpc.newBlockingStub(backends.inventoryChannel());
    }
}
