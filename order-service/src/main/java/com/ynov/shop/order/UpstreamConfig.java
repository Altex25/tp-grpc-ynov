package com.ynov.shop.order;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;

/**
 * Stubs vers les autres services. Les adresses viennent de
 * {@code spring.grpc.client.channel.catalog.target} et {@code ...inventory.target}.
 */
@Configuration(proxyBeanMethods = false)
public class UpstreamConfig {

    @Bean
    CatalogServiceBlockingStub catalogStub(GrpcChannelFactory channels) {
        return CatalogServiceGrpc.newBlockingStub(channels.createChannel("catalog"));
    }

    @Bean
    InventoryServiceBlockingStub inventoryStub(GrpcChannelFactory channels) {
        return InventoryServiceGrpc.newBlockingStub(channels.createChannel("inventory"));
    }
}
