package com.ynov.shop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.GrpcChannelFactory;

import com.ynov.shop.proto.order.v1.CreateOrderRequest;
import com.ynov.shop.proto.order.v1.GetOrderRequest;
import com.ynov.shop.proto.order.v1.Order;
import com.ynov.shop.proto.order.v1.OrderLineRequest;
import com.ynov.shop.proto.order.v1.OrderServiceGrpc;
import com.ynov.shop.proto.order.v1.OrderServiceGrpc.OrderServiceBlockingStub;
import com.ynov.shop.proto.order.v1.OrderStatus;
import com.ynov.shop.proto.order.v1.PlaceOrderResult;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;

/**
 * Tests d'intégration : order-service est appelé en mémoire, et ses dépendances
 * (catalog, inventory) sont remplacées par de faux services en mémoire.
 */
@SpringBootTest(properties = "shop.clients.timeout=300ms")
@AutoConfigureTestGrpcTransport
@Import(FakeBackendsConfig.class)
class OrderGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;
    @Autowired
    FakeBackends backends;

    @BeforeEach
    @AfterEach
    void resetBackends() {
        backends.inventory.reset();
        backends.catalog.delay = Duration.ZERO;
    }

    private OrderServiceBlockingStub stub() {
        return OrderServiceGrpc.newBlockingStub(channels.createChannel("order"));
    }

    private static CreateOrderRequest order(String customer, Object... skuAndQty) {
        CreateOrderRequest.Builder builder = CreateOrderRequest.newBuilder().setCustomer(customer);
        for (int i = 0; i < skuAndQty.length; i += 2) {
            builder.addLines(OrderLineRequest.newBuilder()
                    .setSku((String) skuAndQty[i]).setQuantity((Integer) skuAndQty[i + 1]));
        }
        return builder.build();
    }

    private static StatusRuntimeException failure(Throwable t) {
        return (StatusRuntimeException) t;
    }

    @Test
    void createOrderComputesAmountsAndReservesStock() {
        Order order = stub().createOrder(order("alice", "BOOK-001", 2, "ELEC-001", 1));

        assertThat(order.getId()).isNotBlank();
        assertThat(order.getCustomer()).isEqualTo("alice");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ORDER_STATUS_CONFIRMED);
        assertThat(order.getCreatedAt().getSeconds()).isPositive();
        assertThat(order.getLinesCount()).isEqualTo(2);
        assertThat(order.getLines(0).getProductName()).isEqualTo("Clean Architecture");
        assertThat(order.getLines(0).getUnitPrice().getAmountCents()).isEqualTo(3290);
        assertThat(order.getLines(0).getLineTotal().getAmountCents()).isEqualTo(6580);
        assertThat(order.getLines(0).getReservationId()).isNotBlank();
        assertThat(order.getTotal().getAmountCents()).isEqualTo(15570);
        assertThat(order.getTotal().getCurrency()).isEqualTo("EUR");
        assertThat(backends.inventory.stockOf("BOOK-001")).isEqualTo(8);
        assertThat(backends.inventory.stockOf("ELEC-001")).isEqualTo(4);
    }

    @Test
    void getOrderReturnsTheSameOrder() {
        Order created = stub().createOrder(order("bob", "CLOT-001", 1));

        Order fetched = stub().getOrder(GetOrderRequest.newBuilder().setId(created.getId()).build());

        assertThat(fetched).isEqualTo(created);
    }

    @Test
    void getUnknownOrderIsNotFound() {
        assertThatThrownBy(() -> stub().getOrder(GetOrderRequest.newBuilder().setId("nope").build()))
                .satisfies(e -> assertThat(failure(e).getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void unknownProductPropagatesNotFoundFromCatalog() {
        assertThatThrownBy(() -> stub().createOrder(order("alice", "BOOK-001", 1, "NOPE-1", 1)))
                .satisfies(e -> {
                    StatusRuntimeException ex = failure(e);
                    assertThat(ex.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
                    assertThat(ex.getStatus().getDescription()).contains("catalog-service");
                    assertThat(Status.trailersFromThrowable(ex).get(OrderFailure.SOURCE_KEY))
                            .isEqualTo("catalog-service");
                });
        assertThat(backends.inventory.stockOf("BOOK-001")).isEqualTo(10);
    }

    @Test
    void insufficientStockPropagatesFailedPreconditionAndReleasesEarlierLines() {
        assertThatThrownBy(() -> stub().createOrder(order("alice", "BOOK-001", 1, "BOOK-002", 5)))
                .satisfies(e -> {
                    StatusRuntimeException ex = failure(e);
                    assertThat(ex.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                    assertThat(Status.trailersFromThrowable(ex).get(OrderFailure.SOURCE_KEY))
                            .isEqualTo("inventory-service");
                });
        assertThat(backends.inventory.stockOf("BOOK-001")).isEqualTo(10);
        assertThat(backends.inventory.stockOf("BOOK-002")).isEqualTo(3);
    }

    @Test
    void invalidOrdersAreRejected() {
        assertThatThrownBy(() -> stub().createOrder(order("alice")))
                .satisfies(e -> assertThat(failure(e).getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThatThrownBy(() -> stub().createOrder(order("", "BOOK-001", 1)))
                .satisfies(e -> assertThat(failure(e).getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThatThrownBy(() -> stub().createOrder(order("alice", "BOOK-001", 0)))
                .satisfies(e -> assertThat(failure(e).getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThat(backends.inventory.stockOf("BOOK-001")).isEqualTo(10);
    }

    @Test
    void slowCatalogEndsInDeadlineExceeded() {
        backends.catalog.delay = Duration.ofMillis(1500);

        long start = System.nanoTime();
        assertThatThrownBy(() -> stub().createOrder(order("alice", "BOOK-001", 1)))
                .satisfies(e -> {
                    assertThat(failure(e).getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED);
                    assertThat(Status.trailersFromThrowable(failure(e)).get(OrderFailure.SOURCE_KEY))
                            .isEqualTo("catalog-service");
                });
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1200));
        assertThat(backends.inventory.stockOf("BOOK-001")).isEqualTo(10);
    }

    @Test
    void batchReturnsOneResultPerOrderInOrderAndSurvivesErrors() throws Exception {
        List<PlaceOrderResult> results = new ArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        StreamObserver<CreateOrderRequest> requests = OrderServiceGrpc
                .newStub(channels.createChannel("order"))
                .placeOrders(new StreamObserver<>() {
                    @Override
                    public void onNext(PlaceOrderResult value) {
                        results.add(value);
                    }

                    @Override
                    public void onError(Throwable t) {
                        done.completeExceptionally(t);
                    }

                    @Override
                    public void onCompleted() {
                        done.complete(null);
                    }
                });
        requests.onNext(order("alice", "BOOK-001", 1));
        requests.onNext(order("bob", "NOPE-1", 1));
        requests.onNext(order("carol", "CLOT-001", 2));
        requests.onCompleted();
        done.get(5, TimeUnit.SECONDS);

        assertThat(results).hasSize(3);
        assertThat(results.get(0).hasOrder()).isTrue();
        assertThat(results.get(0).getOrder().getCustomer()).isEqualTo("alice");
        assertThat(results.get(1).hasError()).isTrue();
        assertThat(results.get(1).getError().getStatus()).isEqualTo("NOT_FOUND");
        assertThat(results.get(1).getError().getSourceService()).isEqualTo("catalog-service");
        assertThat(results.get(2).hasOrder()).isTrue();
        assertThat(results.get(2).getOrder().getCustomer()).isEqualTo("carol");
    }
}
