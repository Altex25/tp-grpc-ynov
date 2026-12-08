package com.ynov.shop.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.client.GrpcChannelFactory;

import com.ynov.shop.proto.inventory.v1.GetStockRequest;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationRequest;
import com.ynov.shop.proto.inventory.v1.ReserveRequest;
import com.ynov.shop.proto.inventory.v1.ReserveResponse;
import com.ynov.shop.proto.inventory.v1.RestockLine;
import com.ynov.shop.proto.inventory.v1.RestockSummary;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;

/** Tests d'intégration en mémoire (aucun port réseau). Chaque test utilise ses propres références. */
@SpringBootTest
@AutoConfigureTestGrpcTransport
class InventoryGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    private InventoryServiceBlockingStub stub() {
        return InventoryServiceGrpc.newBlockingStub(channels.createChannel("inventory"));
    }

    private int stock(String sku) {
        return stub().getStock(GetStockRequest.newBuilder().setSku(sku).build()).getQuantity();
    }

    private static Status.Code codeOf(Throwable t) {
        return ((StatusRuntimeException) t).getStatus().getCode();
    }

    private RestockSummary restock(RestockLine... lines) throws Exception {
        CompletableFuture<RestockSummary> result = new CompletableFuture<>();
        StreamObserver<RestockLine> requests = InventoryServiceGrpc.newStub(channels.createChannel("inventory"))
                .restock(new StreamObserver<>() {
                    @Override
                    public void onNext(RestockSummary value) {
                        result.complete(value);
                    }

                    @Override
                    public void onError(Throwable t) {
                        result.completeExceptionally(t);
                    }

                    @Override
                    public void onCompleted() {
                    }
                });
        for (RestockLine line : lines) {
            requests.onNext(line);
        }
        requests.onCompleted();
        return result.get(5, TimeUnit.SECONDS);
    }

    private static RestockLine line(String sku, int quantity) {
        return RestockLine.newBuilder().setSku(sku).setQuantity(quantity).build();
    }

    @Test
    void getStockReturnsSeededQuantityAndZeroForUnknown() {
        assertThat(stock("CLOT-001")).isEqualTo(20);
        assertThat(stock("UNKNOWN-SKU")).isZero();
    }

    @Test
    void reserveDecrementsStockAndReturnsReservation() {
        restockQuietly(line("RES-A", 10));

        ReserveResponse response = stub().reserve(ReserveRequest.newBuilder().setSku("RES-A").setQuantity(4).build());

        assertThat(response.getReservationId()).isNotBlank();
        assertThat(response.getRemainingQuantity()).isEqualTo(6);
        assertThat(stock("RES-A")).isEqualTo(6);
    }

    @Test
    void reserveMoreThanAvailableIsFailedPrecondition() {
        restockQuietly(line("RES-B", 2));

        assertThatThrownBy(() -> stub().reserve(ReserveRequest.newBuilder().setSku("RES-B").setQuantity(3).build()))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(Status.Code.FAILED_PRECONDITION));
        assertThat(stock("RES-B")).isEqualTo(2);
    }

    @Test
    void reserveInconsistentRequestIsInvalidArgument() {
        assertThatThrownBy(() -> stub().reserve(ReserveRequest.newBuilder().setSku("RES-C").setQuantity(0).build()))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThatThrownBy(() -> stub().reserve(ReserveRequest.newBuilder().setSku("").setQuantity(1).build()))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThatThrownBy(() -> stub().reserve(ReserveRequest.newBuilder().setSku("RES-C").setQuantity(-2).build()))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    void releaseRestoresStockAndIsIdempotent() {
        restockQuietly(line("REL-A", 5));
        ReserveResponse reserved = stub().reserve(ReserveRequest.newBuilder().setSku("REL-A").setQuantity(5).build());
        assertThat(stock("REL-A")).isZero();

        ReleaseReservationRequest release = ReleaseReservationRequest.newBuilder()
                .setReservationId(reserved.getReservationId()).build();
        assertThat(stub().releaseReservation(release).getReleased()).isTrue();
        assertThat(stock("REL-A")).isEqualTo(5);

        assertThat(stub().releaseReservation(release).getReleased()).isFalse();
        assertThat(stock("REL-A")).isEqualTo(5);
    }

    @Test
    void restockReturnsSummaryWithFinalLevels() throws Exception {
        RestockSummary summary = restock(line("RS-1", 5), line("RS-1", 3), line("RS-2", 7));

        assertThat(summary.getLineCount()).isEqualTo(3);
        assertThat(summary.getTotalUnits()).isEqualTo(15);
        assertThat(summary.getLevelsList()).extracting("sku", "quantity")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("RS-1", 8),
                        org.assertj.core.groups.Tuple.tuple("RS-2", 7));
        assertThat(stock("RS-1")).isEqualTo(8);
    }

    @Test
    void restockWithInvalidLineIsRejectedAndAppliesNothing() {
        assertThatThrownBy(() -> restock(line("RS-BAD", 5), line("RS-BAD", 0)))
                .hasRootCauseInstanceOf(StatusRuntimeException.class)
                .rootCause().satisfies(e -> assertThat(codeOf(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
        assertThat(stock("RS-BAD")).isZero();
    }

    @Test
    void concurrentReservationsNeverMakeStockNegative() throws Exception {
        restockQuietly(line("CONC-1", 3));
        int callers = 20;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    try {
                        stub().reserve(ReserveRequest.newBuilder().setSku("CONC-1").setQuantity(1).build());
                        return true;
                    } catch (StatusRuntimeException e) {
                        assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                        return false;
                    }
                }));
            }
            int succeeded = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(10, TimeUnit.SECONDS)) {
                    succeeded++;
                }
            }
            assertThat(succeeded).isEqualTo(3);
            assertThat(stock("CONC-1")).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    private void restockQuietly(RestockLine... lines) {
        try {
            restock(lines);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
