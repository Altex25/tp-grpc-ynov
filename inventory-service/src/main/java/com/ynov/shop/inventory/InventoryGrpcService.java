package com.ynov.shop.inventory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.grpc.server.service.GrpcService;

import com.ynov.shop.proto.inventory.v1.GetStockRequest;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationRequest;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationResponse;
import com.ynov.shop.proto.inventory.v1.ReserveRequest;
import com.ynov.shop.proto.inventory.v1.ReserveResponse;
import com.ynov.shop.proto.inventory.v1.RestockLine;
import com.ynov.shop.proto.inventory.v1.RestockSummary;
import com.ynov.shop.proto.inventory.v1.StockLevel;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

@GrpcService
public class InventoryGrpcService extends InventoryServiceGrpc.InventoryServiceImplBase {

    private final StockStore store;

    public InventoryGrpcService(StockStore store) {
        this.store = store;
    }

    @Override
    public void getStock(GetStockRequest request, StreamObserver<StockLevel> responseObserver) {
        String sku = request.getSku().trim();
        if (sku.isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("La référence produit (sku) est obligatoire").asRuntimeException());
            return;
        }
        responseObserver.onNext(StockLevel.newBuilder().setSku(sku).setQuantity(store.quantity(sku)).build());
        responseObserver.onCompleted();
    }

    @Override
    public void reserve(ReserveRequest request, StreamObserver<ReserveResponse> responseObserver) {
        String sku = request.getSku().trim();
        int quantity = request.getQuantity();
        if (sku.isEmpty() || quantity <= 0) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Réservation incohérente : sku obligatoire et quantité > 0 (reçu sku='"
                            + sku + "', quantité=" + quantity + ")")
                    .asRuntimeException());
            return;
        }
        StockStore.Reserved reserved = store.reserve(sku, quantity);
        if (reserved == null) {
            responseObserver.onError(Status.FAILED_PRECONDITION
                    .withDescription("Stock insuffisant pour " + sku + " : demandé " + quantity
                            + ", disponible " + store.quantity(sku))
                    .asRuntimeException());
            return;
        }
        responseObserver.onNext(ReserveResponse.newBuilder()
                .setReservationId(reserved.reservationId())
                .setRemainingQuantity(reserved.remaining())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void releaseReservation(ReleaseReservationRequest request,
            StreamObserver<ReleaseReservationResponse> responseObserver) {
        if (request.getReservationId().isBlank()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("L'identifiant de réservation est obligatoire").asRuntimeException());
            return;
        }
        boolean released = store.release(request.getReservationId());
        responseObserver.onNext(ReleaseReservationResponse.newBuilder().setReleased(released).build());
        responseObserver.onCompleted();
    }

    @Override
    public StreamObserver<RestockLine> restock(StreamObserver<RestockSummary> responseObserver) {
        List<RestockLine> lines = new ArrayList<>();
        return new StreamObserver<>() {
            private boolean failed;

            @Override
            public void onNext(RestockLine line) {
                if (failed) {
                    return;
                }
                if (line.getSku().isBlank() || line.getQuantity() <= 0) {
                    failed = true;
                    responseObserver.onError(Status.INVALID_ARGUMENT
                            .withDescription("Ligne de réapprovisionnement invalide : sku='" + line.getSku()
                                    + "', quantité=" + line.getQuantity())
                            .asRuntimeException());
                    return;
                }
                lines.add(line);
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onCompleted() {
                if (failed) {
                    return;
                }
                int total = 0;
                Set<String> touched = new LinkedHashSet<>();
                for (RestockLine line : lines) {
                    store.add(line.getSku().trim(), line.getQuantity());
                    total += line.getQuantity();
                    touched.add(line.getSku().trim());
                }
                RestockSummary.Builder summary = RestockSummary.newBuilder()
                        .setLineCount(lines.size())
                        .setTotalUnits(total);
                for (String sku : touched) {
                    summary.addLevels(StockLevel.newBuilder().setSku(sku).setQuantity(store.quantity(sku)));
                }
                responseObserver.onNext(summary.build());
                responseObserver.onCompleted();
            }
        };
    }
}
