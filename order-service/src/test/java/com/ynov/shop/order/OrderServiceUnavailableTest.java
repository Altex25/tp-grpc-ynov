package com.ynov.shop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.grpc.client.GrpcChannelFactory;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;
import com.ynov.shop.proto.order.v1.CreateOrderRequest;
import com.ynov.shop.proto.order.v1.OrderLineRequest;
import com.ynov.shop.proto.order.v1.OrderServiceGrpc;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;

/** Services arrêtés : aucun serveur n'écoute derrière les canaux du catalogue et de l'inventaire. */
@SpringBootTest
@AutoConfigureTestGrpcTransport
@Import(OrderServiceUnavailableTest.BackendsDown.class)
class OrderServiceUnavailableTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class BackendsDown {
        @Bean
        @Primary
        CatalogServiceBlockingStub downCatalogStub() {
            return CatalogServiceGrpc.newBlockingStub(
                    InProcessChannelBuilder.forName("catalog-that-does-not-exist").build());
        }

        @Bean
        @Primary
        InventoryServiceBlockingStub downInventoryStub() {
            return InventoryServiceGrpc.newBlockingStub(
                    InProcessChannelBuilder.forName("inventory-that-does-not-exist").build());
        }
    }

    @Autowired
    GrpcChannelFactory channels;
    @Test
    void stoppedCatalogEndsInUnavailable() {
        CreateOrderRequest request = CreateOrderRequest.newBuilder().setCustomer("alice")
                .addLines(OrderLineRequest.newBuilder().setSku("BOOK-001").setQuantity(1)).build();

        assertThatThrownBy(() -> OrderServiceGrpc.newBlockingStub(channels.createChannel("order")).createOrder(request))
                .satisfies(e -> {
                    StatusRuntimeException ex = (StatusRuntimeException) e;
                    assertThat(ex.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE);
                    assertThat(ex.getStatus().getDescription()).contains("catalog-service");
                });
    }
}
